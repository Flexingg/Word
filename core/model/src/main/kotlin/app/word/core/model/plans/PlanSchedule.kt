package app.word.core.model.plans

import app.word.core.model.ChapterRef
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Date arithmetic and status of a subscribed plan. All pure. */
object PlanSchedule {
    /** 1-based plan day for [today]; 0 or negative before the start date. */
    fun dayNumber(start: LocalDate, today: LocalDate): Int = ChronoUnit.DAYS.between(start, today).toInt() + 1

    fun dateOf(start: LocalDate, day: Int): LocalDate = start.plusDays((day - 1).toLong())

    fun endDate(plan: Plan, start: LocalDate): LocalDate = dateOf(start, plan.totalDays)

    /** Days before [todayDay] that have readings and are not completed. */
    fun missedDays(plan: Plan, completed: Set<Int>, todayDay: Int): List<Int> =
        plan.days.filter { it.day < todayDay && !it.isEmpty && it.day !in completed }.map { it.day }

    /** The banner shows from this many missed days. */
    const val BEHIND_THRESHOLD = 2

    fun isBehind(plan: Plan, completed: Set<Int>, todayDay: Int) = missedDays(plan, completed, todayDay).size >= BEHIND_THRESHOLD

    fun status(plan: Plan, day: Int, completed: Set<Int>, todayDay: Int): DayStatus {
        val d = plan.day(day)
        return when {
            d == null || d.isEmpty -> DayStatus.MOVED
            day in completed -> DayStatus.DONE
            day == todayDay -> DayStatus.TODAY
            day < todayDay -> DayStatus.MISSED
            else -> DayStatus.UPCOMING
        }
    }

    fun isFinished(plan: Plan, completed: Set<Int>): Boolean =
        plan.days.filter { !it.isEmpty }.all { it.day in completed }

    /** Fraction of non-empty days completed. */
    fun progress(plan: Plan, completed: Set<Int>): Float {
        val real = plan.days.filter { !it.isEmpty }
        return if (real.isEmpty()) 0f else real.count { it.day in completed }.toFloat() / real.size
    }
}

/** Chapter times from chapter_progress used to complete plan days automatically. */
data class ChapterTimes(val readAt: Long?, val listenedAt: Long?)

object PlanCompletion {
    const val VIA_READ = "read"
    const val VIA_LISTEN = "listen"
    const val VIA_MANUAL = "manual"

    /**
     * Plan days that have just been completed by reading or listening: every chapter of the day was read or
     * listened at or after that day's local midnight. [alreadyDone] days are skipped. Returns day -> via
     * ("read" when every chapter was read, "listen" when every chapter was listened to, otherwise "read").
     */
    fun autoCompleted(
        plan: Plan,
        start: LocalDate,
        today: LocalDate,
        zone: ZoneId,
        times: (ChapterRef) -> ChapterTimes?,
        alreadyDone: Set<Int>,
    ): Map<Int, String> {
        val todayDay = PlanSchedule.dayNumber(start, today)
        val out = LinkedHashMap<Int, String>()
        for (d in plan.days) {
            if (d.day > todayDay || d.day < 1 || d.isEmpty || d.day in alreadyDone) continue
            val since = PlanSchedule.dateOf(start, d.day).atStartOfDay(zone).toInstant().toEpochMilli()
            var allRead = true
            var allListen = true
            var ok = true
            for (c in d.chapters) {
                val t = times(c)
                val r = t?.readAt != null && t.readAt >= since
                val l = t?.listenedAt != null && t.listenedAt >= since
                if (!r && !l) { ok = false; break }
                if (!r) allRead = false
                if (!l) allListen = false
            }
            if (ok) out[d.day] = if (allListen && !allRead) VIA_LISTEN else VIA_READ
        }
        return out
    }

    fun epochToDate(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
}
