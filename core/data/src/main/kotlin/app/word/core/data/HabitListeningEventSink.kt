package app.word.core.data

import app.word.core.database.user.SessionEntity
import app.word.core.model.ChapterRef
import app.word.core.model.VerseId
import app.word.core.model.habit.ListeningTracker
import app.word.core.model.habit.SessionKind
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The listening half of the habit engine. On top of the resume position it records LISTEN sessions (wall-clock time
 * that audio was actually playing, pauses excluded) and marks chapters listened at 90% (see
 * [ListeningEventSink.LISTENED_FRACTION]); the accounting lives in the pure [ListeningTracker].
 */
@Singleton
class HabitListeningEventSink @Inject constructor(
    private val progress: ProgressListeningEventSink,
    private val habit: HabitRepository,
    private val bible: BibleRepository,
    private val clock: HabitClock,
) : ListeningEventSink {
    private val lock = Mutex()
    private val tracker = ListeningTracker()

    override suspend fun onChapterStart(chapter: ChapterRef, positionMs: Long) {
        progress.onChapterStart(chapter, positionMs)
        lock.withLock { tracker.onChapterStart(chapter, positionMs) }
    }

    override suspend fun onPosition(chapter: ChapterRef, positionMs: Long, durationMs: Long) {
        progress.onPosition(chapter, positionMs, durationMs)
        lock.withLock {
            tracker.onPosition(clock.nowMs(), chapter, positionMs, durationMs)
            flush()
        }
    }

    override suspend fun onChapterStop(chapter: ChapterRef, positionMs: Long, durationMs: Long) {
        progress.onChapterStop(chapter, positionMs, durationMs)
        lock.withLock { tracker.onChapterStop(chapter, positionMs, durationMs) }
    }

    override suspend fun onPlayingChanged(chapter: ChapterRef, isPlaying: Boolean, positionMs: Long, durationMs: Long) {
        lock.withLock {
            if (tracker.onPlayingChanged(clock.nowMs(), chapter, isPlaying, positionMs, durationMs)) flush()
        }
    }

    override suspend fun onChapterListened(chapter: ChapterRef) {
        progress.onChapterListened(chapter)
        if (lock.withLock { tracker.shouldMarkListened(chapter) }) habit.chapterListened(chapter)
    }

    private suspend fun flush() {
        val s = tracker.snapshot() ?: return
        val counts = bible.verseCounts()
        habit.saveSession(
            SessionEntity(
                start = s.startMs,
                end = s.endMs,
                kind = SessionKind.LISTEN.name,
                verseStart = VerseId.of(s.firstChapter.book, s.firstChapter.chapter, 1).value,
                verseEnd = VerseId.of(
                    s.lastChapter.book, s.lastChapter.chapter,
                    counts[s.lastChapter.book * 1000 + s.lastChapter.chapter] ?: 1,
                ).value,
                seconds = s.seconds,
            ),
        )
    }
}
