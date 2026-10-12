package app.word.core.model.habit

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class LearnedTime(val time: LocalTime, val learned: Boolean)

/** Picks a reminder time from when the user typically starts reading or listening. */
object ReminderTimeLearner {
    val FALLBACK: LocalTime = LocalTime.of(7, 30)
    const val WINDOW_DAYS = 14
    const val MIN_DAYS = 3
    private val EARLIEST = LocalTime.of(5, 30)
    private val LATEST = LocalTime.of(21, 30)

    /**
     * The median of the first session start of each day over the last [windowDays] days (at least [minDays] distinct
     * days needed), rounded down to 5 minutes and kept between 05:30 and 21:30 so a night owl is never pinged
     * after 21:30 or before dawn. Falls back to 07:30.
     */
    fun learn(
        sessionStartsMs: List<Long>,
        zone: ZoneId,
        nowMs: Long,
        windowDays: Int = WINDOW_DAYS,
        minDays: Int = MIN_DAYS,
        fallback: LocalTime = FALLBACK,
    ): LearnedTime {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val firstDay: LocalDate = today.minusDays((windowDays - 1).toLong())
        val firstPerDay = HashMap<LocalDate, LocalTime>()
        for (ms in sessionStartsMs) {
            val z = Instant.ofEpochMilli(ms).atZone(zone)
            val d = z.toLocalDate()
            if (d.isBefore(firstDay) || d.isAfter(today)) continue
            val t = z.toLocalTime()
            val old = firstPerDay[d]
            if (old == null || t.isBefore(old)) firstPerDay[d] = t
        }
        if (firstPerDay.size < minDays) return LearnedTime(fallback, false)
        val minutes = firstPerDay.values.map { it.hour * 60 + it.minute }.sorted()
        val n = minutes.size
        val median = if (n % 2 == 1) minutes[n / 2] else (minutes[n / 2 - 1] + minutes[n / 2]) / 2
        val rounded = median / 5 * 5
        val t = LocalTime.of(rounded / 60, rounded % 60)
        return LearnedTime(t.coerceIn(EARLIEST, LATEST), true)
    }

    private fun LocalTime.coerceIn(lo: LocalTime, hi: LocalTime) = if (isBefore(lo)) lo else if (isAfter(hi)) hi else this
}

/** Gentle reminder wording. Never guilt-based. */
object ReminderCopy {
    data class Message(val title: String, val body: String)

    /** [target] is e.g. "John 11" (next plan reading or the place the user left off), or null. */
    fun message(date: LocalDate, target: String?, streak: Int): Message {
        val v = Math.floorMod(date.toEpochDay(), 4L).toInt()
        val t = target
        return if (t != null) when (v) {
            0 -> Message("A quiet moment?", "5 minutes in $t?")
            1 -> Message("Ready when you are", "$t is waiting. Read it or listen to it, whichever suits today.")
            2 -> Message("A little time in the Word", "Pick up at $t. Even a few verses count.")
            else -> Message("Good to see you", "How about $t today?")
        } else when (v) {
            0 -> Message("A quiet moment?", "A few minutes in the Word today?")
            1 -> Message("Ready when you are", "Read or listen, whichever suits today.")
            2 -> Message("A little time in the Word", "Even a few verses count.")
            else -> Message("Good to see you", "Your Bible is right here when you want it.")
        }.let { if (streak >= 3 && v == 3) Message(it.title, "You have been in the Word $streak days running. " + it.body) else it }
    }

    fun weekly(summary: WeeklySummary, topBookName: String?): Message? {
        if (summary.totalMinutes <= 0 && summary.chaptersCompleted == 0) return null
        val parts = ArrayList<String>()
        if (summary.totalMinutes > 0) parts += "You spent ${summary.totalMinutes} min in the Word this week"
        else parts += "You made progress in the Word this week"
        val tail = if (topBookName != null && summary.topBookChapters > 0) {
            val n = summary.topBookChapters
            ", $n chapter${if (n == 1) "" else "s"} in $topBookName"
        } else ""
        return Message("Your week in the Word", parts.single() + tail + ".")
    }
}
