package app.word.core.model.habit

import app.word.core.model.ChapterRef
import app.word.core.model.VerseId

/**
 * Turns "which verses are on screen, once a second while the reader is active" into reading sessions and
 * "chapter read" decisions. Pure: the caller decides when the user is active (screen on, app in the foreground,
 * touched or scrolled within the last 90 s) and only calls [tick] then.
 *
 * Read-detection heuristic (see [isRead]):
 *  - the chapter's estimated reading time is words / 230 wpm;
 *  - the user must have had at least 80% of its verses on screen at some point (so skimming past does not count);
 *  - and either dwelt at least 50% of the estimated time (min 10 s),
 *  - or reached the last verse and dwelt at least 20 s (and 25% of the estimate).
 */
class ReadingTracker(private val config: Config = Config()) {
    data class Config(
        val wordsPerMinute: Int = 230,
        /** A gap longer than this between ticks ends the session. */
        val sessionGapMs: Long = 5 * 60_000L,
        val dwellFraction: Double = 0.5,
        val minDwellSeconds: Int = 10,
        val endDwellSeconds: Int = 20,
        val endDwellFraction: Double = 0.25,
        val minVersesSeenFraction: Double = 0.8,
    )

    data class ChapterMeta(val verseCount: Int, val wordCount: Int)

    /** Verses [firstVerse]..[lastVerse] of a chapter that are on screen. */
    data class Visible(val book: Int, val chapter: Int, val firstVerse: Int, val lastVerse: Int) {
        val ref get() = ChapterRef(book, chapter)
    }

    data class Snapshot(val startMs: Long, val endMs: Long, val seconds: Int, val verseStart: Int, val verseEnd: Int)

    data class Update(
        /** The session in progress (persist it), or null before the first tick. */
        val session: Snapshot?,
        val newlyRead: List<ChapterRef>,
        /** A session that just ended because of a long gap (already persisted by the earlier snapshot). */
        val closed: Snapshot? = null,
    )

    private class ChapterState {
        var dwellMs = 0L
        val seen = HashSet<Int>()
        var sawLast = false
        var read = false
    }

    private val chapters = HashMap<ChapterRef, ChapterState>()
    private var lastTickMs = -1L
    private var startMs = 0L
    private var activeMs = 0L
    private var minVerse = Int.MAX_VALUE
    private var maxVerse = Int.MIN_VALUE
    private var open = false

    private fun snapshot(endMs: Long) =
        Snapshot(startMs, endMs, (activeMs / 1000).toInt(), if (minVerse == Int.MAX_VALUE) 0 else minVerse, if (maxVerse == Int.MIN_VALUE) 0 else maxVerse)

    /** The current session without ticking (for flushing on pause), or null. */
    fun current(): Snapshot? = if (open) snapshot(lastTickMs) else null

    /** Call once per second while the user is actively reading. */
    fun tick(nowMs: Long, visible: List<Visible>, meta: (ChapterRef) -> ChapterMeta?): Update {
        var closed: Snapshot? = null
        if (open && nowMs - lastTickMs > config.sessionGapMs) {
            closed = snapshot(lastTickMs)
            open = false
        }
        if (!open) {
            open = true
            startMs = nowMs
            activeMs = 0
            minVerse = Int.MAX_VALUE
            maxVerse = Int.MIN_VALUE
        }
        val dt = if (lastTickMs < 0 || nowMs - lastTickMs > MAX_TICK_MS) NOMINAL_TICK_MS else nowMs - lastTickMs
        lastTickMs = nowMs
        activeMs += dt

        val newly = ArrayList<ChapterRef>()
        for (v in visible) {
            if (v.lastVerse < v.firstVerse) continue
            minVerse = minOf(minVerse, VerseId.of(v.book, v.chapter, v.firstVerse).value)
            maxVerse = maxOf(maxVerse, VerseId.of(v.book, v.chapter, v.lastVerse).value)
            val m = meta(v.ref) ?: continue
            val st = chapters.getOrPut(v.ref) { ChapterState() }
            if (st.read) continue
            st.dwellMs += dt
            for (n in v.firstVerse..v.lastVerse) st.seen.add(n)
            if (v.lastVerse >= m.verseCount) st.sawLast = true
            if (isRead(m, st.dwellMs / 1000.0, st.seen.count { it in 1..m.verseCount }, st.sawLast)) {
                st.read = true
                newly += v.ref
            }
        }
        return Update(snapshot(nowMs), newly, closed)
    }

    /** Forgets the open session so the next tick starts a new one (e.g. after the app was backgrounded). */
    fun endSession(): Snapshot? {
        val s = current()
        open = false
        return s
    }

    fun isRead(m: ChapterMeta, dwellSeconds: Double, versesSeen: Int, reachedEnd: Boolean): Boolean {
        if (m.verseCount <= 0) return false
        if (versesSeen < m.verseCount * config.minVersesSeenFraction) return false
        val est = estimatedSeconds(m.wordCount)
        val enough = dwellSeconds >= maxOf(config.minDwellSeconds.toDouble(), est * config.dwellFraction)
        val endRule = reachedEnd && dwellSeconds >= maxOf(config.endDwellSeconds.toDouble(), est * config.endDwellFraction)
        return enough || endRule
    }

    fun estimatedSeconds(words: Int): Double = words * 60.0 / config.wordsPerMinute

    private companion object {
        const val NOMINAL_TICK_MS = 1000L
        const val MAX_TICK_MS = 2500L
    }
}
