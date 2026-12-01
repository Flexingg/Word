package app.word.core.model.prayer

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * When a prayer reminder fires: at [minuteOfDay] (0..1439, local time) on the weekdays set in [days] (bit 0 is Monday
 * through bit 6 Sunday), or, when [days] is 0, once on [date].
 */
data class ReminderRule(val minuteOfDay: Int, val days: Int, val date: LocalDate? = null) {
    val once: Boolean get() = days == 0
    val time: LocalTime get() = LocalTime.of(minuteOfDay.coerceIn(0, 1439) / 60, minuteOfDay.coerceIn(0, 1439) % 60)

    fun on(day: DayOfWeek): Boolean = days and bit(day) != 0

    companion object {
        const val EVERY_DAY = 0b1111111
        const val WEEKDAYS = 0b0011111
        const val WEEKENDS = 0b1100000

        fun bit(day: DayOfWeek): Int = 1 shl (day.value - 1)

        fun daily(time: LocalTime) = ReminderRule(time.hour * 60 + time.minute, EVERY_DAY)
        fun once(date: LocalDate, time: LocalTime) = ReminderRule(time.hour * 60 + time.minute, 0, date)
    }
}

object PrayerSchedule {
    /**
     * The next moment strictly after [nowMs] at which [rule] fires in [zone], or null when it never will (a one-time
     * reminder already past, or a repeating one with no days chosen). A time skipped by a daylight-saving jump fires
     * just after the jump.
     */
    fun next(rule: ReminderRule, nowMs: Long, zone: ZoneId): Long? {
        val time = rule.time
        if (rule.once) {
            val date = rule.date ?: return null
            val at = ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli()
            return at.takeIf { it > nowMs }
        }
        if (rule.days and ReminderRule.EVERY_DAY == 0) return null
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        for (i in 0..7L) {
            val day = today.plusDays(i)
            if (!rule.on(day.dayOfWeek)) continue
            val at = ZonedDateTime.of(day, time, zone).toInstant().toEpochMilli()
            if (at > nowMs) return at
        }
        return null
    }

    /**
     * "Every day at 7:00 AM", "Weekdays at 6:30 AM", "Mon, Wed, Fri at 9:00 PM" or "Once, Tue Dec 3 at 8:00 AM".
     * [formatTime] renders the clock time (12- or 24-hour, as the device prefers).
     */
    fun describe(rule: ReminderRule, formatTime: (LocalTime) -> String, locale: Locale = Locale.getDefault()): String {
        val at = formatTime(rule.time)
        if (rule.once) {
            val d = rule.date ?: return "Once at $at"
            val dow = d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            val month = d.month.getDisplayName(TextStyle.SHORT, locale)
            return "Once, $dow $month ${d.dayOfMonth} at $at"
        }
        val days = when (rule.days and ReminderRule.EVERY_DAY) {
            ReminderRule.EVERY_DAY -> "Every day"
            ReminderRule.WEEKDAYS -> "Weekdays"
            ReminderRule.WEEKENDS -> "Weekends"
            else -> DayOfWeek.entries.filter { rule.on(it) }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
        }
        return "$days at $at"
    }
}
