package app.word.core.habit

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Pure scheduling maths for reminders; no Android dependencies. */
object ReminderPlanner {
    val WEEKLY_TIME: LocalTime = LocalTime.of(18, 30)
    const val MAX_LATE_MS: Long = 3 * 3_600_000L

    /** The next occurrence of the local [time] strictly after [now]. Nonexistent (DST gap) times shift forward. */
    fun nextTrigger(now: ZonedDateTime, time: LocalTime): ZonedDateTime {
        val zone = now.zone
        val date = now.toLocalDate()
        for (i in 0L..3L) {
            val candidate = ZonedDateTime.of(date.plusDays(i), time, zone)
            if (candidate.isAfter(now)) return candidate
        }
        return ZonedDateTime.of(date.plusDays(4), time, zone)
    }

    fun nextTriggerMs(nowMs: Long, zone: ZoneId, time: LocalTime): Long =
        nextTrigger(Instant.ofEpochMilli(nowMs).atZone(zone), time).toInstant().toEpochMilli()

    /** Milliseconds from [nowMs] to the next occurrence of [time] (never negative). */
    fun delayMs(nowMs: Long, zone: ZoneId, time: LocalTime): Long =
        (nextTriggerMs(nowMs, zone, time) - nowMs).coerceAtLeast(0L)

    /** The next Sunday at [time] (default 18:30) strictly after now; today when it is Sunday before [time]. */
    fun nextSunday(nowMs: Long, zone: ZoneId, time: LocalTime = WEEKLY_TIME): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val ahead = (DayOfWeek.SUNDAY.value - now.dayOfWeek.value + 7) % 7
        var candidate = ZonedDateTime.of(now.toLocalDate().plusDays(ahead.toLong()), time, zone)
        if (!candidate.isAfter(now)) candidate = ZonedDateTime.of(candidate.toLocalDate().plusDays(7), time, zone)
        return candidate.toInstant().toEpochMilli()
    }

    /** True when it is still fine to post a reminder that was due at [targetMs] (false when it fired far too late). */
    fun shouldPostLate(nowMs: Long, targetMs: Long, maxLateMs: Long = MAX_LATE_MS): Boolean = nowMs - targetMs <= maxLateMs

    /** Remind only when switched on, the goal is not yet met and nothing was sent today. */
    fun shouldRemind(enabled: Boolean, goalMet: Boolean, alreadySentToday: Boolean): Boolean =
        enabled && !goalMet && !alreadySentToday
}
