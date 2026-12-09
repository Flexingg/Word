package app.word.core.tts

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.word.core.media.PlaybackController
import app.word.core.modules.ModuleRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class BookAudioState(
    val bookId: String? = null,
    val sectionIdx: Int = 0,
    /** 1-based paragraph index currently being spoken, or 0 when idle. */
    val activeBlockIdx: Int = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isCachedChapter: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val error: String? = null,
) {
    val isActive: Boolean get() = bookId != null && (isPlaying || isLoading || activeBlockIdx > 0)
}

/**
 * Plays imported books aloud in two seamless modes:
 * 1. Cached chapter mode: plays the saved `.m4a`/`.mp3` file directly via ExoPlayer with exact paragraph highlighting & seek.
 * 2. Live streaming mode: synthesizes paragraphs on the fly with 1-paragraph look-ahead buffering.
 */
@Singleton
class BookAudioPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modules: ModuleRepository,
    private val engine: TtsEngine,
    private val store: BookAudioStore,
    private val settingsStore: TtsSettingsStore,
    private val biblePlayer: PlaybackController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(BookAudioState())
    val state: StateFlow<BookAudioState> = _state.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var playJob: Job? = null
    private var pollJob: Job? = null
    private var cachedEntry: ChapterAudioEntry? = null
    private val liveCacheDir: File get() = File(context.cacheDir, "tts_live").apply { mkdirs() }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        return ExoPlayer.Builder(context)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { exoPlayer = it }
    }

    fun play(bookId: String, sectionIdx: Int, startBlockIdx: Int = 1) {
        biblePlayer.pause()
        stopInternal(resetState = false)
        playJob = scope.launch {
            val speed = settingsStore.current().speechRate
            _state.value = BookAudioState(
                bookId = bookId,
                sectionIdx = sectionIdx,
                activeBlockIdx = startBlockIdx.coerceAtLeast(1),
                isPlaying = false,
                isLoading = true,
                speed = speed,
            )
            val cached = store.chapterAudio(bookId, sectionIdx)
            if (cached != null) {
                playCachedChapter(bookId, sectionIdx, cached.first, cached.second, startBlockIdx, speed)
            } else {
                playLiveSection(bookId, sectionIdx, startBlockIdx, speed)
            }
        }
    }

    fun togglePlayPause(bookId: String, sectionIdx: Int, fallbackBlockIdx: Int = 1) {
        val cur = _state.value
        if (cur.bookId == bookId && cur.sectionIdx == sectionIdx) {
            val p = exoPlayer
            if (p != null && (cur.isPlaying || p.playbackState == Player.STATE_READY)) {
                if (cur.isPlaying) {
                    p.pause()
                    _state.update { it.copy(isPlaying = false) }
                } else {
                    biblePlayer.pause()
                    p.play()
                    _state.update { it.copy(isPlaying = true) }
                }
                return
            }
        }
        play(bookId, sectionIdx, fallbackBlockIdx)
    }

    fun skipParagraph(delta: Int) {
        val cur = _state.value
        val bid = cur.bookId ?: return
        val nextBlock = (cur.activeBlockIdx + delta).coerceAtLeast(1)
        val entry = cachedEntry
        if (cur.isCachedChapter && entry != null) {
            val clamped = nextBlock.coerceAtMost(entry.paragraphs.lastOrNull()?.blockIdx ?: 1)
            val seekMs = entry.startMsForBlock(clamped)
            exoPlayer?.seekTo(seekMs)
            _state.update { it.copy(activeBlockIdx = clamped, positionMs = seekMs) }
        } else {
            play(bid, cur.sectionIdx, nextBlock)
        }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(TtsSettings.SPEED_RANGE.start, TtsSettings.SPEED_RANGE.endInclusive)
        exoPlayer?.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(speed = clamped) }
        scope.launch { settingsStore.setSpeechRate(clamped) }
    }

    fun playTestSample(sampleText: String = "In the beginning was the Word, and the Word was with God.") {
        biblePlayer.pause()
        stopInternal(resetState = false)
        playJob = scope.launch {
            _state.value = BookAudioState(isLoading = true)
            try {
                val clip = engine.synthesizeToFile(sampleText, liveCacheDir, "test_sample")
                playClipAndAwait(clip.file, speed = 1.0f)
                _state.value = BookAudioState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = BookAudioState(error = e.message ?: "Voice test failed")
            }
        }
    }

    fun stop() {
        stopInternal(resetState = true)
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun stopInternal(resetState: Boolean) {
        playJob?.cancel()
        playJob = null
        pollJob?.cancel()
        pollJob = null
        cachedEntry = null
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        if (resetState) _state.value = BookAudioState()
    }

    private suspend fun playCachedChapter(
        bookId: String,
        sectionIdx: Int,
        file: File,
        entry: ChapterAudioEntry,
        startBlockIdx: Int,
        speed: Float,
    ) {
        cachedEntry = entry
        val startMs = entry.startMsForBlock(startBlockIdx)
        val player = ensurePlayer()
        player.stop()
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.playbackParameters = PlaybackParameters(speed)
        player.prepare()
        if (startMs > 0L) player.seekTo(startMs)
        player.play()

        _state.value = BookAudioState(
            bookId = bookId,
            sectionIdx = sectionIdx,
            activeBlockIdx = startBlockIdx.coerceAtLeast(1),
            isPlaying = true,
            isLoading = false,
            isCachedChapter = true,
            positionMs = startMs,
            durationMs = entry.durationMs,
            speed = speed,
        )

        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.takeIf { it > 0L } ?: entry.durationMs
                val blk = entry.blockAt(pos)
                val playing = player.isPlaying
                _state.update {
                    it.copy(
                        activeBlockIdx = blk,
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = playing,
                    )
                }
                if (player.playbackState == Player.STATE_ENDED) {
                    advanceToNextSection(bookId, sectionIdx)
                    break
                }
                delay(250L)
            }
        }
    }

    private suspend fun playLiveSection(bookId: String, sectionIdx: Int, startBlockIdx: Int, speed: Float) {
        val blocks = withContext(Dispatchers.IO) { modules.blocks(bookId, sectionIdx) }
        if (blocks.isEmpty()) {
            _state.value = BookAudioState()
            return
        }
        val startIdx = blocks.indexOfFirst { it.blockIdx >= startBlockIdx }.takeIf { it >= 0 } ?: 0
        var prefetched: Pair<Int, Deferred<ClipResult>>? = null

        try {
            for (i in startIdx..blocks.lastIndex) {
                val blockText = blocks[i].text.trim()
                if (blockText.isEmpty()) continue
                val blockNum = blocks[i].blockIdx
                _state.update {
                    it.copy(
                        bookId = bookId,
                        sectionIdx = sectionIdx,
                        activeBlockIdx = blockNum,
                        isLoading = true,
                        isCachedChapter = false,
                        error = null,
                    )
                }

                val clip = if (prefetched != null && prefetched.first == i) {
                    prefetched.second.await()
                } else {
                    prefetched?.second?.cancel()
                    engine.synthesizeToFile(blockText, liveCacheDir, "live_${bookId}_${sectionIdx}_$blockNum")
                }

                // Kick off 1-paragraph look-ahead synthesis while current paragraph plays
                val nextIdx = ((i + 1)..blocks.lastIndex).firstOrNull { blocks[it].text.isNotBlank() }
                prefetched = if (nextIdx != null) {
                    nextIdx to scope.async(Dispatchers.IO) {
                        engine.synthesizeToFile(blocks[nextIdx].text.trim(), liveCacheDir, "live_${bookId}_${sectionIdx}_${blocks[nextIdx].blockIdx}")
                    }
                } else null

                _state.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = true,
                        durationMs = clip.durationMs,
                        positionMs = 0L,
                    )
                }
                val liveSpeed = if (settingsStore.current().engine == TtsEngineKind.GOOGLE_CLOUD) _state.value.speed else 1.0f
                playClipAndAwait(clip.file, speed = liveSpeed)
                clip.file.delete()
            }
            advanceToNextSection(bookId, sectionIdx)
        } catch (e: CancellationException) {
            prefetched?.second?.cancel()
            throw e
        } catch (e: Exception) {
            prefetched?.second?.cancel()
            _state.update { it.copy(isPlaying = false, isLoading = false, error = e.message ?: "Playback failed") }
        }
    }

    private suspend fun advanceToNextSection(bookId: String, currentSectionIdx: Int) {
        val toc = withContext(Dispatchers.IO) { modules.tableOfContents(bookId) }
        val nextIdx = currentSectionIdx + 1
        if (nextIdx < toc.size) {
            play(bookId, nextIdx, startBlockIdx = 1)
        } else {
            _state.update { it.copy(isPlaying = false, isLoading = false) }
        }
    }

    private suspend fun playClipAndAwait(file: File, speed: Float) {
        if (!file.isFile || file.length() == 0L || (file.extension.equals("wav", true) && file.length() <= 44L)) {
            throw IllegalStateException("Synthesized audio clip was empty.")
        }
        suspendCancellableCoroutine<Unit> { cont ->
            val player = ensurePlayer()
            player.stop()
            player.clearMediaItems()
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED && cont.isActive) {
                        player.removeListener(this)
                        cont.resume(Unit)
                    }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    if (cont.isActive) {
                        player.removeListener(this)
                        cont.resumeWith(Result.failure(IllegalStateException("Audio playback error: ${error.errorCodeName}")))
                    }
                }
            }
            player.addListener(listener)
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.playbackParameters = PlaybackParameters(speed)
            player.prepare()
            player.play()
            cont.invokeOnCancellation {
                player.removeListener(listener)
                player.stop()
            }
        }
    }
}
