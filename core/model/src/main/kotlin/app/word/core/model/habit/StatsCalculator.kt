package app.word.core.model.habit

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * All the habit math, as pure functions of the recorded sessions (see PLAN.md 3.4). Day boundaries are local
 * midnights in the supplied [ZoneId], computed from the zone rules so DST days (23 or 25 hours) work.
 */
object StatsCalculator {
    /** One grace day is earned per completed block of this many streak days. */
    const val GRACE_EVERY = 7
    const val MAX_GRACE = 2

    /** Under "any activity", a day counts with at least this much time (or one finished chapter). */
    const val MIN_ACTIVE_SECONDS = 60

    // ------------------------------------------------------------------ per-day totals

    /** Splits a session's [SessionRecord.seconds] over the local days it touches, in proportion to wall time. */
    fun splitByDay(s: SessionRecord, zone: ZoneId): List<Pair<LocalDate, Double>> {
        val start = Instant.ofEpochMilli(s.startMs)
        val end = Instant.ofEpochMilli(maxOf(s.endMs, s.startMs))
        val first = start.atZone(zone).toLocalDate()
        val last = end.atZone(zone).toLocalDate()
        if (first == last || s.endMs <= s.startMs) return listOf(first to s.seconds.toDouble())
        val total = (end.toEpochMilli() - start.toEpochMilli()).toDouble()
        val out = ArrayList<Pair<LocalDate, Double>>()
        var d = first
        while (!d.isAfter(last)) {
            val dayStart = d.atStartOfDay(zone).toInstant()
            val dayEnd = d.plusDays(1).atStartOfDay(zone).toInstant()
            val from = maxOf(start.toEpochMilli(), dayStart.toEpochMilli())
            val to = minOf(end.toEpochMilli(), dayEnd.toEpochMilli())
            if (to > from) out += d to s.seconds * (to - from) / total
            d = d.plusDays(1)
        }
        return out
    }

    /**
     * Per-day activity. [chapterEvents] give chapters per day (distinct per day); [planCompletions] are the
     * completion times (epoch ms) of plan days.
     */
    fun dailyActivity(
        sessions: List<SessionRecord>,
        chapterEvents: List<ChapterEvent>,
        planCompletions: List<Long>,
        zone: ZoneId,
    ): Map<LocalDate, DayActivity> {
        val read = HashMap<LocalDate, Double>()
        val listen = HashMap<LocalDate, Double>()
        for (s in sessions) {
            val target = if (s.kind == SessionKind.READ) read else listen
            for ((d, sec) in splitByDay(s, zone)) target.merge(d, sec, Double::plus)
        }
        val chapters = HashMap<LocalDate, MutableSet<Int>>()
        for (e in chapterEvents) {
            chapters.getOrPut(Instant.ofEpochMilli(e.atMs).atZone(zone).toLocalDate()) { HashSet() }.add(e.chapterId)
        }
        val plans = HashMap<LocalDate, Int>()
        for (t in planCompletions) plans.merge(Instant.ofEpochMilli(t).atZone(zone).toLocalDate(), 1, Int::plus)
        val dates = read.keys + listen.keys + chapters.keys + plans.keys
        return dates.associateWith { d ->
            DayActivity(
                date = d,
                readSeconds = (read[d] ?: 0.0).roundToInt(),
                listenSeconds = (listen[d] ?: 0.0).roundToInt(),
                chapters = chapters[d]?.size ?: 0,
                planDays = plans[d] ?: 0,
            )
        }
    }

    // ------------------------------------------------------------------ goals

    fun goalProgress(day: DayActivity?, goal: DailyGoal, plan: PlanDayProgress? = null): GoalProgress {
        val d = day ?: DayActivity(LocalDate.MIN)
        return when (goal.type) {
            GoalType.MINUTES -> {
                val target = goal.value.coerceAtLeast(1)
                GoalProgress(d.minutes, target, d.totalSeconds >= target * 60, goal.type, (d.totalSeconds / (target * 60f)).coerceIn(0f, 1f))
            }
            GoalType.CHAPTERS -> {
                val target = goal.value.coerceAtLeast(1)
                GoalProgress(d.chapters, target, d.chapters >= target, goal.type)
            }
            GoalType.PLAN ->
                if (plan != null && plan.total > 0) GoalProgress(plan.done, plan.total, plan.done >= plan.total, goal.type)
                // No plan today: fall back to "a little time in the Word" so the goal is never impossible.
                else GoalProgress(d.minutes, 1, isActive(day), goal.type)
        }
    }

    fun isActive(day: DayActivity?): Boolean =
        day != null && (day.totalSeconds >= MIN_ACTIVE_SECONDS || day.chapters >= 1)

    /** Whether [day] counts toward the streak under [rule]. [plan] only matters for today. */
    fun qualifies(day: DayActivity?, rule: StreakRule, goal: DailyGoal, plan: PlanDayProgress? = null): Boolean = when (rule) {
        StreakRule.ANY_ACTIVITY -> isActive(day)
        StreakRule.GOAL_MET -> when (goal.type) {
            GoalType.PLAN -> when {
                // Today: all of today's plan readings, or any activity when no plan is scheduled.
                plan != null -> if (plan.total > 0) plan.done >= plan.total else isActive(day)
                // History: at least one plan day was completed that day.
                else -> (day?.planDays ?: 0) > 0
            }
            else -> goalProgress(day, goal, plan).met
        }
    }

    // ------------------------------------------------------------------ streaks and grace days

    /**
     * Current / longest streak with grace days.
     *
     * Walk forward day by day from the first qualifying day to yesterday: a qualifying day extends the streak (every
     * [GRACE_EVERY]th day earns a grace day, at most [MAX_GRACE] held); a missed day spends a grace day if one is held
     * (the streak survives but does not grow), otherwise the streak resets. Today never breaks anything: it
     * extends the streak once it qualifies, and is left open until then.
     */
    fun streaks(
        daily: Map<LocalDate, DayActivity>,
        today: LocalDate,
        rule: StreakRule = StreakRule.ANY_ACTIVITY,
        goal: DailyGoal = DailyGoal.DEFAULT,
        todayPlan: PlanDayProgress? = null,
    ): StreakState {
        fun ok(d: LocalDate) = qualifies(daily[d], rule, goal, if (d == today) (todayPlan ?: PlanDayProgress(0, 0)) else null)
        val first = daily.keys.filter { !it.isAfter(today) && ok(it) }.minOrNull() ?: return StreakState.EMPTY

        var streak = 0
        var longest = 0
        var grace = 0
        val protectedDates = sortedSetOf<LocalDate>()
        val runs = ArrayList<StreakRun>()
        var runStart: LocalDate? = null
        var runEnd: LocalDate? = null
        var graceEarnedToday = false
        var streakInRun = 0

        fun closeRun() {
            val s = runStart
            val e = runEnd
            if (s != null && e != null) runs += StreakRun(s, e, streakInRun)
            runStart = null; runEnd = null; streakInRun = 0
        }

        fun count(d: LocalDate) {
            if (streak == 0) { runStart = d; streakInRun = 0 }
            streak++
            streakInRun++
            runEnd = d
            longest = maxOf(longest, streak)
            if (streak % GRACE_EVERY == 0) {
                if (grace < MAX_GRACE) grace++
                if (d == today) graceEarnedToday = true
            }
        }

        var d = first
        while (d.isBefore(today)) {
            if (ok(d)) count(d)
            else if (streak > 0 && grace > 0) { grace--; protectedDates += d; runEnd = d }
            else if (streak > 0) { closeRun(); streak = 0 }
            d = d.plusDays(1)
        }
        val todayDone = ok(today)
        if (todayDone) count(today)
        closeRun()
        // The ongoing run (if any) is the last one; closeRun above recorded it with its final length.
        return StreakState(
            current = streak,
            longest = longest,
            graceHeld = grace,
            protectedDates = protectedDates,
            todayDone = todayDone,
            protectedYesterday = today.minusDays(1) in protectedDates && streak > 0,
            graceEarnedToday = graceEarnedToday,
            daysToNextGrace = GRACE_EVERY - streak % GRACE_EVERY,
            runs = runs,
        )
    }

    // ------------------------------------------------------------------ heatmap and week dots

    fun heatLevel(minutes: Int, seconds: Int = minutes * 60): Int = when {
        seconds <= 0 -> 0
        minutes < 5 -> 1
        minutes < 15 -> 2
        minutes < 30 -> 3
        else -> 4
    }

    /** Calendar heatmap of the last [weeks] weeks ending with the week of [today]. */
    fun heatmap(
        daily: Map<LocalDate, DayActivity>,
        today: LocalDate,
        weeks: Int = 26,
        firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    ): Heatmap {
        val weekStartToday = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val firstDay = weekStartToday.minusWeeks((weeks - 1).toLong())
        var total = 0
        var active = 0
        val cols = (0 until weeks).map { w ->
            (0 until 7).map { i ->
                val d = firstDay.plusDays((w * 7 + i).toLong())
                if (d.isAfter(today)) null
                else {
                    val a = daily[d]
                    val mins = a?.minutes ?: 0
                    if (a != null && a.totalSeconds > 0) { total += mins; active++ }
                    HeatCell(d, mins, heatLevel(mins, a?.totalSeconds ?: 0))
                }
            }
        }
        return Heatmap(cols, firstDay, total, active)
    }

    /** Dots for the calendar week containing [today]. */
    fun weekDots(
        daily: Map<LocalDate, DayActivity>,
        today: LocalDate,
        streak: StreakState,
        rule: StreakRule = StreakRule.ANY_ACTIVITY,
        goal: DailyGoal = DailyGoal.DEFAULT,
        firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
        todayPlan: PlanDayProgress? = null,
    ): List<WeekDot> {
        val start = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        return (0 until 7).map { i ->
            val d = start.plusDays(i.toLong())
            WeekDot(
                date = d,
                active = !d.isAfter(today) && qualifies(daily[d], rule, goal, if (d == today) todayPlan else null),
                isToday = d == today,
                isFuture = d.isAfter(today),
                protected = d in streak.protectedDates,
            )
        }
    }

    // ------------------------------------------------------------------ coverage

    fun chapterId(book: Int, chapter: Int) = book * 1000 + chapter

    fun coverage(progress: Collection<ChapterProgressRow>, books: List<BookInfo>): Coverage {
        val byId = progress.associateBy { it.chapterId }
        val rows = books.sortedBy { it.id }.map { b ->
            val cells = (1..b.chapterCount).map { c ->
                val p = byId[chapterId(b.id, c)]
                val r = p?.readAt != null
                val l = p?.listenedAt != null
                when {
                    r && l -> CellState.BOTH
                    r -> CellState.READ
                    l -> CellState.LISTENED
                    else -> CellState.NONE
                }
            }
            BookCoverage(b, totalsOf(cells), cells)
        }
        fun sum(list: List<BookCoverage>) = CoverageTotals(
            list.sumOf { it.totals.chapters }, list.sumOf { it.totals.read },
            list.sumOf { it.totals.listened }, list.sumOf { it.totals.both },
        )
        return Coverage(rows, sum(rows.filter { !it.book.isNewTestament }), sum(rows.filter { it.book.isNewTestament }), sum(rows))
    }

    private fun totalsOf(cells: List<CellState>): CoverageTotals {
        val both = cells.count { it == CellState.BOTH }
        return CoverageTotals(
            chapters = cells.size,
            read = cells.count { it == CellState.READ } + both,
            listened = cells.count { it == CellState.LISTENED } + both,
            both = both,
        )
    }

    // ------------------------------------------------------------------ weekly summary

    /** Summary of the 7 days ending on [endDate] (inclusive). */
    fun weeklySummary(
        daily: Map<LocalDate, DayActivity>,
        chapterEvents: List<ChapterEvent>,
        endDate: LocalDate,
        zone: ZoneId,
    ): WeeklySummary {
        val start = endDate.minusDays(6)
        val days = (0 until 7).mapNotNull { daily[start.plusDays(it.toLong())] }
        val chapters = chapterEvents
            .filter { Instant.ofEpochMilli(it.atMs).atZone(zone).toLocalDate() in start..endDate }
            .map { it.chapterId }.toSet()
        val perBook = chapters.groupingBy { it / 1000 }.eachCount()
        val top = perBook.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()
        return WeeklySummary(
            readMinutes = days.sumOf { it.readSeconds } / 60,
            listenMinutes = days.sumOf { it.listenSeconds } / 60,
            activeDays = days.count { isActive(it) },
            chaptersCompleted = chapters.size,
            topBook = top?.key,
            topBookChapters = top?.value ?: 0,
        )
    }
}
