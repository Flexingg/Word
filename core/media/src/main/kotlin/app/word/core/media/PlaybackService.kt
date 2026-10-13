package app.word.core.media

import android.app.PendingIntent
import android.content.Intent
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import app.word.core.data.AudioSettings
import app.word.core.model.ChapterRef
import app.word.core.model.Testament
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Media3 library service: ExoPlayer with audio focus, becoming-noisy handling and network wake mode,
 * a media notification (default provider), lock-screen / Bluetooth controls and an Android Auto browse tree.
 */
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var deps: MediaEntryPoint
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null

    private var settings = AudioSettings()
    /** True while the playlist is a sliding window around the current chapter (single-chapter play). */
    private var windowMode = false
    private var sleepEndOfChapter = false

    // listening tracking
    private var trackedRef: ChapterRef? = null
    private var trackedPos = 0L
    private var trackedDur = 0L
    private var listenedFired = false
    private var lastIndex = -1

    private val catalog get() = deps.catalog()

    override fun onCreate() {
        super.onCreate()
        deps = EntryPointAccessors.fromApplication(applicationContext, MediaEntryPoint::class.java)
        settings = runBlocking { deps.settings().current() }

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(deps.storage().playbackFactory).setLoadErrorHandlingPolicy(NoRetryForMissingAudio()))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SKIP_MS)
            .setSeekForwardIncrementMs(SKIP_MS)
            .build()
        player.setPlaybackSpeed(settings.speed)
        player.addListener(PlayerListener())

        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val sessionBuilder = MediaLibrarySession.Builder(this, player, LibraryCallback())
        if (launch != null) {
            sessionBuilder.setSessionActivity(
                PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        session = sessionBuilder.build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("audio_playback")
                .setChannelName(R.string.playback_channel_name)
                .build()
                .also { it.setSmallIcon(R.drawable.ic_notification) },
        )

        deps.sleepTimer().attach(player)
        scope.launch {
            deps.settings().settings.collect {
                settings = it
                updatePauseAtEnd()
            }
        }
        scope.launch {
            deps.sleepTimer().state.collect {
                sleepEndOfChapter = it is SleepTimerState.EndOfChapter
                updatePauseAtEnd()
            }
        }
        scope.launch { trackLoop() }
        scope.launch {
            deps.loops().state.distinctUntilChanged { a, b -> a == null && b == null || a != null && a.sameRange(b) }
                .collect { armLoop(it) }
        }
    }

    // ---------------------------------------------------------------- verse loop

    private var loopMessage: PlayerMessage? = null

    private fun indexOfChapter(ref: ChapterRef): Int? =
        (0 until player.mediaItemCount).firstOrNull { refOf(player.getMediaItemAt(it)) == ref }

    /** (Re)creates the player message that fires exactly when playback reaches the end of the looped range. */
    private fun armLoop(loop: VerseLoopState?) {
        loopMessage?.cancel()
        loopMessage = null
        if (loop == null) return
        val index = indexOfChapter(loop.chapter) ?: return
        loopMessage = player.createMessage { _, _ -> onLoopEnd() }
            .setLooper(Looper.getMainLooper())
            .setPosition(index, if (loop.endMs == VerseLoopState.END_OF_CHAPTER) C.TIME_END_OF_SOURCE else loop.endMs)
            .setDeleteAfterDelivery(false)
            .send()
    }

    private fun onLoopEnd() {
        val loops = deps.loops()
        val loop = loops.state.value ?: return
        val index = indexOfChapter(loop.chapter) ?: return
        val next = loop.afterPass()
        loops.set(next)
        if (next != null) {
            player.seekTo(index, loop.startMs)
            player.play()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        runBlocking { flushPosition() }
        deps.sleepTimer().detach()
        session?.run {
            release()
            session = null
        }
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun updatePauseAtEnd() {
        player.pauseAtEndOfMediaItems = (windowMode && !settings.continuousPlay) || sleepEndOfChapter
    }

    private fun refOf(item: MediaItem?): ChapterRef? = ChapterRef.fromMediaId(item?.mediaId)

    // ---------------------------------------------------------------- listening tracking

    private suspend fun trackLoop() {
        var sinceSave = 0
        while (true) {
            delay(1_000)
            if (!player.isPlaying) continue
            snapshotPosition()
            val ref = trackedRef ?: continue
            if (!listenedFired && app.word.core.data.ListeningEventSink.isListened(trackedPos, trackedDur)) {
                listenedFired = true
                deps.sink().onChapterListened(ref)
            }
            if (++sinceSave >= 5) {
                sinceSave = 0
                deps.sink().onPosition(ref, trackedPos, trackedDur)
            }
        }
    }

    private fun snapshotPosition() {
        trackedPos = player.currentPosition.coerceAtLeast(0)
        trackedDur = player.duration.takeIf { it != C.TIME_UNSET }
            ?: trackedRef?.let { catalog.entry(it)?.durationMs } ?: 0L
    }

    private suspend fun flushPosition() = withContext(NonCancellable) {
        if (player.mediaItemCount == 0) return@withContext
        snapshotPosition()
        trackedRef?.let { deps.sink().onPosition(it, trackedPos, trackedDur) }
    }

    // ---------------------------------------------------------------- player callbacks

    private inner class PlayerListener : Player.Listener {
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            deps.loops().state.value?.let(::armLoop)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            deps.loops().state.value?.let { if (refOf(mediaItem) != it.chapter) deps.loops().set(null) }
            val prev = trackedRef
            val next = refOf(mediaItem)
            val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            if (prev != null && prev != next) {
                val pos = if (auto) trackedDur else trackedPos
                val dur = trackedDur
                scope.launch {
                    if (auto && !listenedFired) deps.sink().onChapterListened(prev)
                    deps.sink().onChapterStop(prev, pos, dur)
                }
            }
            if (next != null && next != prev) {
                trackedRef = next
                listenedFired = false
                trackedPos = player.currentPosition.coerceAtLeast(0)
                trackedDur = catalog.entry(next)?.durationMs ?: 0L
                scope.launch { deps.sink().onChapterStart(next, trackedPos) }
            }

            val index = player.currentMediaItemIndex
            val forward = auto || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
            if (forward && index > lastIndex) {
                mediaItem?.mediaMetadata?.extras?.getString(EXTRA_SKIPPED)?.takeIf { it.isNotBlank() }?.let {
                    deps.events().emit(PlaybackEvent.Message("Skipped $it (no audio yet)"))
                }
            }
            lastIndex = index
            if (windowMode) scope.launch { extendWindow() }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Tell the habit engine when audio really starts or stops, so listening time excludes pauses.
            trackedRef?.let { ref ->
                snapshotPosition()
                val pos = trackedPos
                val dur = trackedDur
                scope.launch { deps.sink().onPlayingChanged(ref, isPlaying, pos, dur) }
            }
            if (!isPlaying) scope.launch { flushPosition() }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                deps.sleepTimer().onPausedAtEndOfChapter()
                // Finished chapters resume from the start of the next one; make sure the next item is a window head.
                if (windowMode) scope.launch { extendWindow() }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val noAudio = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<NoAudioException>().firstOrNull()
            val ref = noAudio?.chapter ?: refOf(player.currentMediaItem)
            if (noAudio != null && ref != null) {
                catalog.markMissing(ref)
                deps.events().emit(PlaybackEvent.NoAudio(ref, "No audio yet for ${catalog.title(ref)}"))
                val idx = player.currentMediaItemIndex
                player.removeMediaItem(idx)
                if (player.mediaItemCount > 0) {
                    player.prepare()
                    player.play()
                }
            } else {
                deps.events().emit(PlaybackEvent.Message("Playback problem: ${error.errorCodeName}"))
            }
        }
    }

    /** Keeps a few chapters queued after (and one before) the current one. */
    private suspend fun extendWindow() {
        val count = player.mediaItemCount
        if (count == 0) return
        val idx = player.currentMediaItemIndex
        val q = catalog.queue()
        if (count - idx <= 3) {
            val last = refOf(player.getMediaItemAt(count - 1))
            if (last != null) {
                val more = q.following(last, 20).map { MediaItems.chapter(catalog, it) }
                if (more.isNotEmpty()) player.addMediaItems(more)
            }
        }
        if (idx == 0) {
            val first = refOf(player.getMediaItemAt(0))
            if (first != null) {
                val before = q.preceding(first, 5).map { MediaItems.chapter(catalog, it) }
                if (before.isNotEmpty()) {
                    player.addMediaItems(0, before)
                    lastIndex += before.size
                }
            }
        }
    }

    // ---------------------------------------------------------------- session / browse tree

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(MediaItems.folder(ROOT, "Word"), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            catalog.ensureLoaded()
            val all = children(parentId)
            val from = (page * pageSize).coerceAtMost(all.size)
            val to = if (pageSize <= 0) all.size else (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            catalog.ensureLoaded()
            val ref = ChapterRef.fromMediaId(mediaId)
            val item = when {
                ref != null -> MediaItems.browsable(catalog, ref)
                mediaId == ROOT -> MediaItems.folder(ROOT, "Word")
                else -> folderFor(mediaId)
            }
            if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            expand(mediaItems, startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val last = deps.progress().lastOrNull()
                ?: throw UnsupportedOperationException("Nothing to resume")
            expand(listOf(MediaItems.stub(last.chapter, explicit = false)), 0, last.positionMs)
        }
    }

    private suspend fun expand(items: List<MediaItem>, startIndex: Int, startPositionMs: Long): MediaSession.MediaItemsWithStartPosition {
        catalog.ensureLoaded()
        val refs = items.map { ChapterRef.fromMediaId(it.mediaId) }
        if (items.isEmpty() || refs.any { it == null }) {
            windowMode = false
            updatePauseAtEnd()
            return MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
        }
        val explicit = items.any { it.mediaMetadata.extras?.getBoolean(EXTRA_EXPLICIT, false) == true }
        val result = if (items.size == 1 && !explicit) {
            windowMode = true
            val w = catalog.queue().window(refs[0]!!)
            MediaSession.MediaItemsWithStartPosition(w.entries.map { MediaItems.chapter(catalog, it) }, w.startIndex, startPositionMs)
        } else {
            windowMode = false
            MediaSession.MediaItemsWithStartPosition(
                refs.map { MediaItems.chapter(catalog, QueueEntry(it!!)) }, startIndex, startPositionMs,
            )
        }
        lastIndex = result.startIndex
        updatePauseAtEnd()
        return result
    }

    private suspend fun children(parentId: String): List<MediaItem> = when {
        parentId == ROOT -> listOf(
            MediaItems.folder(CONTINUE, "Continue listening"),
            MediaItems.folder(BOOKS, "Books"),
            MediaItems.folder(DOWNLOADS, "Downloads"),
        )
        parentId == CONTINUE -> listOfNotNull(deps.progress().lastOrNull()?.let { MediaItems.browsable(catalog, it.chapter) })
        parentId == BOOKS -> listOf(
            MediaItems.folder("$TESTAMENT/OT", "Old Testament"),
            MediaItems.folder("$TESTAMENT/NT", "New Testament"),
        )
        parentId.startsWith("$TESTAMENT/") -> {
            val t = if (parentId.endsWith("NT")) Testament.NT else Testament.OT
            catalog.ensureLoaded().filter { it.testament == t }.map { MediaItems.folder("$BOOK/${it.id}", it.name) }
        }
        parentId.startsWith("$BOOK/") -> {
            val id = parentId.removePrefix("$BOOK/").toIntOrNull()
            val book = id?.let { catalog.book(it) }
            if (book == null) emptyList()
            else (1..book.chapterCount).map { ChapterRef(book.id, it) }.filter(catalog::hasAudio)
                .map { MediaItems.browsable(catalog, it) }
        }
        parentId == DOWNLOADS -> deps.downloads().completed().map { MediaItems.browsable(catalog, it) }
        else -> emptyList()
    }

    private fun folderFor(id: String): MediaItem? = when {
        id == CONTINUE -> MediaItems.folder(CONTINUE, "Continue listening")
        id == BOOKS -> MediaItems.folder(BOOKS, "Books")
        id == DOWNLOADS -> MediaItems.folder(DOWNLOADS, "Downloads")
        id.startsWith("$TESTAMENT/") -> MediaItems.folder(id, if (id.endsWith("NT")) "New Testament" else "Old Testament")
        id.startsWith("$BOOK/") -> id.removePrefix("$BOOK/").toIntOrNull()?.let { MediaItems.folder(id, catalog.bookName(it)) }
        else -> null
    }

    companion object {
        const val SKIP_MS = 15_000L
        private const val ROOT = "root"
        private const val CONTINUE = "folder/continue"
        private const val BOOKS = "folder/books"
        private const val DOWNLOADS = "folder/downloads"
        private const val TESTAMENT = "folder/testament"
        private const val BOOK = "folder/book"
    }
}

/** A chapter that has no audio will not appear later, so do not retry it (default policy retries 3 times). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class NoRetryForMissingAudio : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val missing = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }.any { it is NoAudioException }
        return if (missing) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
    }
}
