package app.word.core.media

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.word.core.data.AudioSettingsRepository
import app.word.core.data.ListeningProgressRepository
import app.word.core.model.ChapterRef
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Snapshot of the player for the UI. */
data class PlayerState(
    val connected: Boolean = false,
    val chapter: ChapterRef? = null,
    val title: String = "",
    val album: String = ALBUM_TITLE,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val speed: Float = 1f,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val hasMedia: Boolean = false,
)

/** Position data, updated about 4 times a second while playing. */
data class PlayerProgress(val positionMs: Long = 0, val durationMs: Long = 0, val bufferedMs: Long = 0) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * App-side handle to the playback service (via a Media3 MediaController). Plans (Phase 7) enqueue with
 * [playQueue]; the UI observes [state] and [progress].
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AudioCatalog,
    private val settings: AudioSettingsRepository,
    private val progressRepo: ListeningProgressRepository,
    private val events: PlaybackEvents,
    val sleepTimer: SleepTimerController,
    private val loops: VerseLoopStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _progress = MutableStateFlow(PlayerProgress())
    val progress: StateFlow<PlayerProgress> = _progress.asStateFlow()

    /** The verse loop being repeated (enforced by the playback service), or null. */
    val loop: StateFlow<VerseLoopState?> = loops.state

    private var controller: MediaController? = null
    private var connecting = false
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var permissionAsked = false

    /** Idempotent; call when the UI starts. */
    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            val c = try { future.get() } catch (_: Exception) { return@addListener }
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) { refresh() }
            })
            refresh()
            pending.toList().also { pending.clear() }.forEach { it(c) }
        }, MoreExecutors.directExecutor())
        // Poll the position (~4 Hz) only while something is playing AND the UI is observing [progress].
        scope.launch {
            combine(
                _progress.subscriptionCount.map { it > 0 },
                _state.map { it.isPlaying || it.isBuffering },
            ) { observed, playing -> observed && playing }
                .distinctUntilChanged()
                .collectLatest { active ->
                    while (active) {
                        controller?.let(::updateProgress)
                        delay(250)
                    }
                }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        connect()
        val c = controller
        if (c != null) block(c) else pending += block
    }

    private fun refresh() {
        val c = controller ?: return
        val item: MediaItem? = c.currentMediaItem
        val ref = ChapterRef.fromMediaId(item?.mediaId)
        _state.value = PlayerState(
            connected = true,
            chapter = ref,
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            speed = c.playbackParameters.speed,
            canPrevious = c.hasPreviousMediaItem(),
            canNext = c.hasNextMediaItem(),
            hasMedia = item != null,
        )
        updateProgress(c)
    }

    private fun updateProgress(c: MediaController) {
        val ref = ChapterRef.fromMediaId(c.currentMediaItem?.mediaId)
        val dur = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: ref?.let { catalog.entry(it)?.durationMs } ?: 0L
        _progress.value = PlayerProgress(c.currentPosition.coerceAtLeast(0), dur, c.bufferedPosition.coerceAtLeast(0))
    }

    private fun maybeRequestNotificationPermission() {
        if (permissionAsked || Build.VERSION.SDK_INT < 33) return
        permissionAsked = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            events.emit(PlaybackEvent.RequestNotificationPermission)
        }
    }

    // ------------------------------------------------------------------ commands

    /** Plays one chapter; the service queues the following chapters (continuous play) automatically. */
    fun playChapter(chapter: ChapterRef, positionMs: Long = 0) {
        scope.launch {
            catalog.ensureLoaded()
            if (!catalog.hasAudio(chapter)) {
                events.emit(PlaybackEvent.NoAudio(chapter, "No audio yet for ${catalog.title(chapter)}"))
                return@launch
            }
            maybeRequestNotificationPermission()
            withController { c ->
                if (ChapterRef.fromMediaId(c.currentMediaItem?.mediaId) == chapter) {
                    // Already loaded: just seek, no reload.
                    if (c.playbackState == Player.STATE_IDLE) c.prepare()
                    c.seekTo(positionMs)
                    c.play()
                    updateProgress(c)
                } else {
                    c.setMediaItems(listOf(MediaItems.stub(chapter, explicit = false)), 0, positionMs)
                    c.prepare()
                    c.play()
                }
            }
        }
    }

    /**
     * Repeats a verse range of [chapter] (from [startMs] to [endMs], or to the chapter end when
     * [VerseLoopState.END_OF_CHAPTER]) [repeats] times, or until cancelled when 0.
     */
    fun loopVerses(chapter: ChapterRef, firstVerse: Int, lastVerse: Int, startMs: Long, endMs: Long, repeats: Int) {
        loops.set(VerseLoopState(chapter, firstVerse, lastVerse, startMs, endMs, repeats))
        playChapter(chapter, startMs)
    }

    fun cancelLoop() { loops.set(null) }

    /**
     * Plays exactly [chapters] in order starting at [startIndex] (e.g. a plan day in Phase 7). Chapters without
     * audio are dropped; the start index follows the originally chosen chapter.
     */
    fun playQueue(chapters: List<ChapterRef>, startIndex: Int = 0) {
        scope.launch {
            catalog.ensureLoaded()
            val q = QueueBuilder.build(chapters, startIndex, catalog::hasAudio)
            if (q.chapters.isEmpty()) {
                chapters.getOrNull(startIndex)?.let {
                    events.emit(PlaybackEvent.NoAudio(it, "No audio yet for ${catalog.title(it)}"))
                }
                return@launch
            }
            maybeRequestNotificationPermission()
            withController { c ->
                c.setMediaItems(q.chapters.map { MediaItems.stub(it, explicit = true) }, q.startIndex, 0L)
                c.prepare()
                c.play()
            }
        }
    }

    /** Resumes the last listened chapter and position (or just unpauses if something is loaded). */
    fun resumeOrPlay() {
        scope.launch {
            val c = controller
            if (c != null && c.mediaItemCount > 0) {
                maybeRequestNotificationPermission()
                c.play()
            } else {
                progressRepo.lastOrNull()?.let { playChapter(it.chapter, it.positionMs) }
            }
        }
    }

    fun togglePlayPause() {
        val c = controller
        if (c != null && c.isPlaying) c.pause() else resumeOrPlay()
    }

    fun pause() { controller?.pause() }
    fun seekTo(positionMs: Long) { controller?.seekTo(positionMs); controller?.let(::updateProgress) }
    fun skipBack() { controller?.seekBack() }
    fun skipForward() { controller?.seekForward() }

    fun nextChapter() {
        val c = controller ?: return
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
        else _state.value.chapter?.let { cur -> catalog.queue().following(cur, 1).firstOrNull()?.let { playChapter(it.chapter) } }
    }

    fun previousChapter() {
        val c = controller ?: return
        if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem()
        else _state.value.chapter?.let { cur -> catalog.queue().preceding(cur, 1).firstOrNull()?.let { playChapter(it.chapter) } }
    }

    /** Speed 0.5x-2.5x; pitch stays unchanged. Persisted. */
    fun setSpeed(speed: Float) {
        val s = speed.coerceIn(0.5f, 2.5f)
        controller?.setPlaybackSpeed(s)
        scope.launch { settings.setSpeed(s) }
    }

    fun stop() {
        loops.set(null)
        controller?.run { pause(); clearMediaItems() }
    }
}

/** Pure queue construction for [PlaybackController.playQueue]. */
object QueueBuilder {
    data class Result(val chapters: List<ChapterRef>, val startIndex: Int)

    fun build(chapters: List<ChapterRef>, startIndex: Int, hasAudio: (ChapterRef) -> Boolean): Result {
        val start = startIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val kept = ArrayList<ChapterRef>()
        var newStart = -1
        chapters.forEachIndexed { i, c ->
            if (hasAudio(c)) {
                // First kept chapter at or after the requested start becomes the start.
                if (newStart < 0 && i >= start) newStart = kept.size
                kept += c
            }
        }
        // If everything from the start onward was dropped, begin at the last kept chapter.
        if (newStart < 0) newStart = (kept.size - 1).coerceAtLeast(0)
        return Result(kept, newStart)
    }
}
