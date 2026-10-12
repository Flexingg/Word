package app.word.core.model.habit

import app.word.core.model.ChapterRef

/**
 * Accounting for listening sessions, pure and clock-free: the caller passes timestamps.
 *
 *  - Session seconds are wall-clock time during which audio was actually playing; pauses do not count. A session
 *    continues across chapters and short pauses and ends after a pause of more than [sessionGapMs].
 *  - A chapter may be marked listened (at 90%, decided by the caller) only if at least [minCoveredFraction] of it was
 *    played through, so seeking straight to the end does not count.
 */
class ListeningTracker(
    private val sessionGapMs: Long = 5 * 60_000L,
    private val minCoveredFraction: Double = 0.10,
) {
    data class Snapshot(
        val startMs: Long,
        val endMs: Long,
        val seconds: Int,
        val firstChapter: ChapterRef,
        val lastChapter: ChapterRef,
    )

    private var hasSession = false
    private var sessionStart = 0L
    private var sessionMs = 0L
    private var first: ChapterRef? = null
    private var last: ChapterRef? = null
    private var lastActivity = 0L

    private var playing = false
    private var lastWall = 0L

    private var current: ChapterRef? = null
    private var coveredMs = 0L
    private var lastPos = 0L
    private var lastDur = 0L

    fun onChapterStart(chapter: ChapterRef, positionMs: Long) {
        current = chapter
        coveredMs = 0
        lastPos = positionMs
        lastDur = 0
        if (hasSession) last = chapter
    }

    /** Playback started or stopped. Returns true if the session changed and should be saved. */
    fun onPlayingChanged(nowMs: Long, chapter: ChapterRef, isPlaying: Boolean, positionMs: Long, durationMs: Long): Boolean {
        trackPosition(chapter, positionMs, durationMs)
        if (isPlaying == playing) return false
        if (playing) accrue(nowMs, chapter)
        playing = isPlaying
        lastWall = nowMs
        if (isPlaying) {
            if (!hasSession || nowMs - lastActivity > sessionGapMs) startSession(nowMs, chapter)
            lastActivity = nowMs
        }
        return true
    }

    /** Periodic report while playing. */
    fun onPosition(nowMs: Long, chapter: ChapterRef, positionMs: Long, durationMs: Long) {
        trackPosition(chapter, positionMs, durationMs)
        if (playing) accrue(nowMs, chapter)
    }

    fun onChapterStop(chapter: ChapterRef, positionMs: Long, durationMs: Long) = trackPosition(chapter, positionMs, durationMs)

    /** Whether [chapter], reported listened by the player, was really played through. */
    fun shouldMarkListened(chapter: ChapterRef): Boolean =
        current != chapter || lastDur <= 0 || coveredMs >= lastDur * minCoveredFraction

    /** The session to persist, or null if less than a second was played. */
    fun snapshot(): Snapshot? {
        val f = first ?: return null
        if (!hasSession || sessionMs < 1000) return null
        return Snapshot(sessionStart, maxOf(lastActivity, sessionStart), (sessionMs / 1000).toInt(), f, last ?: f)
    }

    private fun trackPosition(chapter: ChapterRef, positionMs: Long, durationMs: Long) {
        if (current != chapter) {
            current = chapter; coveredMs = 0; lastPos = positionMs
        }
        if (durationMs > 0) lastDur = durationMs
        val d = positionMs - lastPos
        // Normal playback moves forward a few seconds between reports; seeks are larger jumps (or backwards).
        if (d in 1..MAX_NORMAL_ADVANCE_MS) coveredMs += d
        lastPos = positionMs
        last = chapter
    }

    private fun startSession(nowMs: Long, chapter: ChapterRef) {
        hasSession = true
        sessionStart = nowMs
        sessionMs = 0
        first = chapter
        last = chapter
    }

    private fun accrue(nowMs: Long, chapter: ChapterRef) {
        val dt = nowMs - lastWall
        // A huge gap means the process was frozen or the clock jumped; do not credit it.
        if (dt in 1..MAX_ACCRUE_MS) sessionMs += dt
        lastWall = nowMs
        lastActivity = nowMs
        last = chapter
    }

    private companion object {
        const val MAX_NORMAL_ADVANCE_MS = 30_000L
        const val MAX_ACCRUE_MS = 15_000L
    }
}
