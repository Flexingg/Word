package app.word.core.model.habit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StatsCalculatorTest {
    private val utc = ZoneId.of("UTC")
    private val ny = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 10, 12)

    private fun ms(date: LocalDate, h: Int = 9, m: Int = 0, zone: ZoneId = utc) =
        LocalDateTime.of(date, java.time.LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private fun session(date: LocalDate, seconds: Int, kind: SessionKind = SessionKind.READ, zone: ZoneId = utc, h: Int = 9) =
        SessionRecord(ms(date, h, 0, zone), ms(date, h, 0, zone) + seconds * 1000L, kind, seconds)

    private fun daily(vararg days: Pair<LocalDate, Int>, zone: ZoneId = utc) =
        StatsCalculator.dailyActivity(days.map { session(it.first, it.second, zone = zone) }, emptyList(), emptyList(), zone)

    private fun daysBack(vararg offsets: Int) = daily(*offsets.map { today.minusDays(it.toLong()) to 600 }.toTypedArray())

    // ----- per-day totals

    @Test fun readingAndListeningBothCountTowardTheDay() {
        val d = StatsCalculator.dailyActivity(
            listOf(session(today, 300), session(today, 180, SessionKind.LISTEN, h = 20)), emptyList(), emptyList(), utc,
        )
        val a = d.getValue(today)
        assertEquals(300, a.readSeconds)
        assertEquals(180, a.listenSeconds)
        assertEquals(8, a.minutes)
    }

    @Test fun multipleSessionsInADayAdd() {
        val d = StatsCalculator.dailyActivity(
            listOf(session(today, 120), session(today, 120, h = 12), session(today, 120, h = 18)), emptyList(), emptyList(), utc,
        )
        assertEquals(360, d.getValue(today).totalSeconds)
        assertEquals(1, d.size)
    }

    @Test fun sessionAcrossLocalMidnightIsSplitByWallTime() {
        val start = ms(today.minusDays(1), 23, 50)
        val s = SessionRecord(start, start + 20 * 60_000L, SessionKind.LISTEN, 1200) // 23:50 -> 00:10
        val d = StatsCalculator.dailyActivity(listOf(s), emptyList(), emptyList(), utc)
        assertEquals(600, d.getValue(today.minusDays(1)).listenSeconds)
        assertEquals(600, d.getValue(today).listenSeconds)
    }

    @Test fun midnightBoundaryIsLocalNotUtc() {
        // 23:30 in New York is 03:30 UTC the next day: still the same local day.
        val s = session(today, 600, zone = ny, h = 23)
        val d = StatsCalculator.dailyActivity(listOf(s), emptyList(), emptyList(), ny)
        assertEquals(setOf(today), d.keys)
        // The same instant seen from UTC lands on the next day.
        val u = StatsCalculator.dailyActivity(listOf(s), emptyList(), emptyList(), utc)
        assertEquals(setOf(today.plusDays(1)), u.keys)
    }

    @Test fun dstSpringForwardDayIs23HoursAndSplitStillSumsUp() {
        val day = LocalDate.of(2026, 3, 8) // 02:00 -> 03:00 skipped in New York
        val start = ms(day.minusDays(1), 23, 0, ny)
        val s = SessionRecord(start, start + 3 * 3_600_000L, SessionKind.READ, 3600) // 23:00 -> 03:00 EDT
        val d = StatsCalculator.dailyActivity(listOf(s), emptyList(), emptyList(), ny)
        assertEquals(3600, d.values.sumOf { it.readSeconds })
        assertEquals(1200, d.getValue(day.minusDays(1)).readSeconds) // 1 of 3 hours before midnight
    }

    @Test fun dstFallBackDayHas25Hours() {
        val day = LocalDate.of(2026, 11, 1)
        val d = StatsCalculator.dailyActivity(listOf(session(day, 300, zone = ny)), emptyList(), emptyList(), ny)
        assertEquals(300, d.getValue(day).readSeconds)
        assertEquals(1, StatsCalculator.streaks(d, day).current)
    }

    @Test fun streakAcrossDstChange() {
        val days = (0..4).map { LocalDate.of(2026, 3, 6).plusDays(it.toLong()) } // Fri..Tue over the change
        val d = StatsCalculator.dailyActivity(days.map { session(it, 300, zone = ny, h = 23) }, emptyList(), emptyList(), ny)
        assertEquals(5, StatsCalculator.streaks(d, days.last()).current)
    }

    @Test fun chaptersAndPlanDaysPerDay() {
        val e = listOf(
            ChapterEvent(43003, ms(today), false), ChapterEvent(43003, ms(today, 20), true), ChapterEvent(43004, ms(today, 21), true),
        )
        val d = StatsCalculator.dailyActivity(emptyList(), e, listOf(ms(today), ms(today, 10)), utc)
        assertEquals(2, d.getValue(today).chapters)
        assertEquals(2, d.getValue(today).planDays)
    }

    // ----- goals

    @Test fun minutesGoal() {
        val d = daily(today to 299)
        assertFalse(StatsCalculator.goalProgress(d[today], DailyGoal(GoalType.MINUTES, 5)).met)
        val m = daily(today to 300)
        val p = StatsCalculator.goalProgress(m[today], DailyGoal(GoalType.MINUTES, 5))
        assertTrue(p.met); assertEquals(1f, p.fraction, 0f)
        assertEquals(0.5f, StatsCalculator.goalProgress(daily(today to 150)[today], DailyGoal(GoalType.MINUTES, 5)).fraction, 0.001f)
    }

    @Test fun chaptersGoalCountsReadAndListened() {
        val d = StatsCalculator.dailyActivity(
            emptyList(), listOf(ChapterEvent(1001, ms(today), false), ChapterEvent(1002, ms(today), true)), emptyList(), utc,
        )
        assertTrue(StatsCalculator.goalProgress(d[today], DailyGoal(GoalType.CHAPTERS, 2)).met)
        assertFalse(StatsCalculator.goalProgress(d[today], DailyGoal(GoalType.CHAPTERS, 3)).met)
    }

    @Test fun planGoalAndItsFallback() {
        val g = DailyGoal(GoalType.PLAN, 0)
        assertEquals(0.5f, StatsCalculator.goalProgress(null, g, PlanDayProgress(1, 2)).fraction, 0f)
        assertTrue(StatsCalculator.goalProgress(null, g, PlanDayProgress(2, 2)).met)
        // No plan today: any minute in the Word meets it.
        assertFalse(StatsCalculator.goalProgress(null, g, PlanDayProgress(0, 0)).met)
        assertTrue(StatsCalculator.goalProgress(daily(today to 90)[today], g, PlanDayProgress(0, 0)).met)
    }

    @Test fun goalMetRuleNeedsTheGoalButAnyActivityDoesNot() {
        val d = daily(today.minusDays(1) to 90, today to 90)
        val goal = DailyGoal(GoalType.MINUTES, 5)
        assertEquals(2, StatsCalculator.streaks(d, today, StreakRule.ANY_ACTIVITY, goal).current)
        assertEquals(0, StatsCalculator.streaks(d, today, StreakRule.GOAL_MET, goal).current)
    }

    @Test fun tooShortToCountAsActive() {
        assertEquals(0, StatsCalculator.streaks(daily(today to 20), today).current)
        // ...unless a chapter was finished.
        val d = StatsCalculator.dailyActivity(listOf(session(today, 20)), listOf(ChapterEvent(1001, ms(today), false)), emptyList(), utc)
        assertEquals(1, StatsCalculator.streaks(d, today).current)
    }

    // ----- streaks and grace days

    @Test fun noActivityNoStreak() {
        val s = StatsCalculator.streaks(emptyMap(), today)
        assertEquals(0, s.current); assertEquals(0, s.longest); assertEquals(0, s.graceHeld)
    }

    @Test fun consecutiveDaysBuildAStreak() {
        val s = StatsCalculator.streaks(daysBack(0, 1, 2), today)
        assertEquals(3, s.current); assertEquals(3, s.longest); assertTrue(s.todayDone)
    }

    @Test fun todayNotYetDoneDoesNotBreakTheStreak() {
        val s = StatsCalculator.streaks(daysBack(1, 2, 3), today)
        assertEquals(3, s.current); assertFalse(s.todayDone)
    }

    @Test fun missedDayWithoutGraceResetsTheStreak() {
        val s = StatsCalculator.streaks(daysBack(0, 1, 3, 4, 5), today)
        assertEquals(2, s.current)
        assertEquals(3, s.longest)
        assertEquals(0, s.graceHeld)
        assertEquals(2, s.runs.size)
    }

    @Test fun sevenDayStreakEarnsOneGrace() {
        val s = StatsCalculator.streaks(daysBack(*(0..6).toList().toIntArray()), today)
        assertEquals(7, s.current); assertEquals(1, s.graceHeld); assertTrue(s.graceEarnedToday)
        assertEquals(7, s.daysToNextGrace)
    }

    @Test fun graceIsCappedAtTwo() {
        val s = StatsCalculator.streaks(daysBack(*(0..22).toList().toIntArray()), today) // 23 days: 7, 14, 21 earned
        assertEquals(2, s.graceHeld)
        assertEquals(23, s.current)
    }

    @Test fun graceDayProtectsAMissedDay() {
        // 7 days (earns 1), miss one day, then 2 more.
        val d = daysBack(0, 1, 3, 4, 5, 6, 7, 8, 9) // active: today,-1, gap at -2, then -3..-9 (7 days)
        val s = StatsCalculator.streaks(d, today)
        assertEquals(setOf(today.minusDays(2)), s.protectedDates)
        assertEquals(9, s.current) // 7 + 2; the protected day itself does not add
        assertEquals(0, s.graceHeld)
        assertEquals(1, s.runs.size)
    }

    @Test fun protectedYesterdayIsReported() {
        val d = daysBack(2, 3, 4, 5, 6, 7, 8) // 7 days ending 2 days ago, yesterday missed, today not yet
        val s = StatsCalculator.streaks(d, today)
        assertTrue(s.protectedYesterday)
        assertEquals(7, s.current)
        assertEquals(0, s.graceHeld)
    }

    @Test fun twoMissedDaysConsumeTwoGraces() {
        // 14 days earn 2 graces, then two misses, then back.
        val d = daysBack(0, *(3..16).toList().toIntArray())
        val s = StatsCalculator.streaks(d, today)
        assertEquals(setOf(today.minusDays(1), today.minusDays(2)), s.protectedDates)
        assertEquals(15, s.current)
        assertEquals(0, s.graceHeld)
    }

    @Test fun threeMissedDaysBreakAfterTheGracesRunOut() {
        val d = daysBack(0, *(4..17).toList().toIntArray()) // 14 days, then 3 missed
        val s = StatsCalculator.streaks(d, today)
        assertEquals(1, s.current)
        assertEquals(14, s.longest)
        assertEquals(0, s.graceHeld)
    }

    @Test fun graceIsNotSpentWhileAStreakIsZero() {
        val s = StatsCalculator.streaks(daysBack(0, 5, 6), today) // 2 days, long gap, today: no grace was ever earned
        assertEquals(1, s.current)
        assertEquals(emptySet<LocalDate>(), s.protectedDates)
    }

    @Test fun longestSurvivesAReset() {
        val s = StatsCalculator.streaks(daysBack(0, 10, 11, 12, 13, 14), today)
        assertEquals(1, s.current); assertEquals(5, s.longest)
    }

    @Test fun goalMetRuleWithMinutesGoal() {
        val d = daily(today to 600, today.minusDays(1) to 300, today.minusDays(2) to 120)
        val goal = DailyGoal(GoalType.MINUTES, 5)
        val s = StatsCalculator.streaks(d, today, StreakRule.GOAL_MET, goal)
        assertEquals(2, s.current)
    }

    @Test fun planGoalStreakUsesPlanDaysInHistoryAndTodayProgress() {
        val d = StatsCalculator.dailyActivity(emptyList(), emptyList(), listOf(ms(today.minusDays(1))), utc)
        val goal = DailyGoal(GoalType.PLAN, 0)
        assertEquals(2, StatsCalculator.streaks(d, today, StreakRule.GOAL_MET, goal, PlanDayProgress(2, 2)).current)
        assertEquals(1, StatsCalculator.streaks(d, today, StreakRule.GOAL_MET, goal, PlanDayProgress(1, 2)).current)
    }

    // ----- heatmap, week dots

    @Test fun heatmapCoversSixMonthsAndLevels() {
        val d = daily(today to 40 * 60, today.minusDays(1) to 3 * 60, today.minusDays(100) to 10 * 60)
        val h = StatsCalculator.heatmap(d, today, 26, DayOfWeek.MONDAY)
        assertEquals(26, h.weeks.size)
        assertTrue(h.weeks.all { it.size == 7 })
        assertEquals(DayOfWeek.MONDAY, h.firstDay.dayOfWeek)
        val cells = h.weeks.flatten().filterNotNull()
        assertEquals(4, cells.first { it.date == today }.level)
        assertEquals(1, cells.first { it.date == today.minusDays(1) }.level)
        assertEquals(2, cells.first { it.date == today.minusDays(100) }.level)
        assertEquals(0, cells.first { it.date == today.minusDays(5) }.level)
        assertEquals(3, h.activeDays)
        assertEquals(53, h.totalMinutes)
        assertNull(h.weeks.last()[6]) // today is a Monday; Sunday is in the future
        assertNotNull(h.weeks.last()[0])
    }

    @Test fun weekDotsMarkActiveTodayFutureAndProtected() {
        val d = daysBack(0, 1)
        val s = StatsCalculator.streaks(d, today)
        val dots = StatsCalculator.weekDots(d, today, s, firstDayOfWeek = DayOfWeek.SUNDAY) // Sun 11 .. Sat 17
        assertEquals(7, dots.size)
        assertTrue(dots[0].active && dots[1].active && dots[1].isToday)
        assertTrue(dots[2].isFuture)
    }

    // ----- coverage

    private val books = listOf(
        BookInfo(1, "Genesis", 3, false), BookInfo(2, "Exodus", 2, false), BookInfo(40, "Matthew", 2, true),
    )

    @Test fun coverageReadListenedBoth() {
        val p = listOf(
            ChapterProgressRow(1001, 5L, null), ChapterProgressRow(1002, null, 6L), ChapterProgressRow(1003, 1L, 2L),
            ChapterProgressRow(40001, 1L, null),
        )
        val c = StatsCalculator.coverage(p, books)
        val gen = c.books[0]
        assertEquals(listOf(CellState.READ, CellState.LISTENED, CellState.BOTH), gen.cells)
        assertEquals(CoverageTotals(3, 2, 2, 1), gen.totals)
        assertEquals(3, gen.totals.any)
        assertTrue(gen.totals.complete)
        assertEquals(CoverageTotals(5, 2, 2, 1), c.oldTestament)
        assertEquals(CoverageTotals(2, 1, 0, 0), c.newTestament)
        assertEquals(7, c.whole.chapters)
        assertEquals(4, c.whole.any)
        assertEquals(0.5f, c.books[2].totals.fraction, 0f)
    }

    @Test fun emptyCoverage() {
        val c = StatsCalculator.coverage(emptyList(), books)
        assertEquals(0, c.whole.any)
        assertFalse(c.whole.complete)
    }

    // ----- weekly summary

    @Test fun weeklySummaryFindsTopBook() {
        val d = daily(today to 1800, today.minusDays(3) to 1080, today.minusDays(9) to 3600)
        val listen = StatsCalculator.dailyActivity(listOf(session(today, 600, SessionKind.LISTEN)), emptyList(), emptyList(), utc)
        val e = listOf(
            ChapterEvent(45001, ms(today), false), ChapterEvent(45002, ms(today.minusDays(1)), false),
            ChapterEvent(45003, ms(today.minusDays(2)), true), ChapterEvent(43001, ms(today), false),
            ChapterEvent(45004, ms(today.minusDays(10)), false),
        )
        val w = StatsCalculator.weeklySummary(d + listen.mapValues { (k, v) -> d[k]!!.copy(listenSeconds = v.listenSeconds) }, e, today, utc)
        assertEquals(48, w.readMinutes)
        assertEquals(10, w.listenMinutes)
        assertEquals(58, w.totalMinutes)
        assertEquals(45, w.topBook)
        assertEquals(3, w.topBookChapters)
        assertEquals(4, w.chaptersCompleted)
        assertEquals(2, w.activeDays)
    }
}
