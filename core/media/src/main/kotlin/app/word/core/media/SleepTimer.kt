package app.word.core.media

sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data class Countdown(val totalMs: Long, val remainingMs: Long) : SleepTimerState
    data object EndOfChapter : SleepTimerState
}

/**
 * Pure sleep-timer logic; the caller supplies a monotonic clock value in milliseconds. Playback is faded
 * out linearly over the last [fadeMs] of a countdown.
 */
class SleepTimerLogic(private val fadeMs: Long = DEFAULT_FADE_MS) {
    private var totalMs = 0L
    private var deadlineMs: Long? = null
    private var endOfChapter = false

    fun startMinutes(minutes: Int, nowMs: Long) {
        val m = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)
        totalMs = m * 60_000L
        deadlineMs = nowMs + totalMs
        endOfChapter = false
    }

    fun startEndOfChapter() {
        deadlineMs = null
        endOfChapter = true
    }

    fun cancel() {
        deadlineMs = null
        endOfChapter = false
    }

    fun state(nowMs: Long): SleepTimerState {
        val d = deadlineMs
        return when {
            d != null -> SleepTimerState.Countdown(totalMs, (d - nowMs).coerceAtLeast(0))
            endOfChapter -> SleepTimerState.EndOfChapter
            else -> SleepTimerState.Off
        }
    }

    fun isExpired(nowMs: Long): Boolean = deadlineMs?.let { nowMs >= it } == true

    /** Volume multiplier in 0..1: 1 until the last [fadeMs], then linear down to 0. */
    fun volume(nowMs: Long): Float {
        val d = deadlineMs ?: return 1f
        val remaining = (d - nowMs).coerceAtLeast(0)
        return if (remaining >= fadeMs) 1f else (remaining.toFloat() / fadeMs).coerceIn(0f, 1f)
    }

    /** Called when a chapter finished; returns true if playback should stay stopped. */
    fun onChapterEnded(): Boolean {
        val stop = endOfChapter
        if (stop) cancel()
        return stop
    }

    companion object {
        const val DEFAULT_FADE_MS = 10_000L
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 600
        val PRESET_MINUTES = listOf(15, 30, 45, 60)
    }
}
