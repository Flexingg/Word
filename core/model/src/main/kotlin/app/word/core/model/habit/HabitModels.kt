package app.word.core.model.habit

import java.time.LocalDate

enum class SessionKind { READ, LISTEN }

/** One reading or listening session. [seconds] is active time (pauses excluded), not [endMs] - [startMs]. */
data class SessionRecord(val startMs: Long, val endMs: Long, val kind: SessionKind, val seconds: Int)

/** A chapter that was marked read ([listened] = false) or listened ([listened] = true) at [atMs]. */
data class ChapterEvent(val chapterId: Int, val atMs: Long, val listened: Boolean)

/** What a "day in the Word" is made of. */
data class DayActivity(
    val date: LocalDate,
    val readSeconds: Int = 0,
    val listenSeconds: Int = 0,
    /** Distinct chapters read or listened to that day. */
    val chapters: Int = 0,
    /** Plan days completed that day. */
    val planDays: Int = 0,
) {
    val totalSeconds: Int get() = readSeconds + listenSeconds
    val minutes: Int get() = totalSeconds / 60
    val readMinutes: Int get() = readSeconds / 60
    val listenMinutes: Int get() = listenSeconds / 60
}

enum class GoalType { MINUTES, CHAPTERS, PLAN }

/** The daily goal. [value] is minutes or chapters (ignored for [GoalType.PLAN]). */
data class DailyGoal(val type: GoalType = GoalType.MINUTES, val value: Int = 5) {
    companion object { val DEFAULT = DailyGoal(GoalType.MINUTES, 5) }
}

/**
 * What counts as a streak day. [ANY_ACTIVITY] (default, the gentle option) counts any real time in the Word;
 * [GOAL_MET] needs the daily goal.
 */
enum class StreakRule { ANY_ACTIVITY, GOAL_MET }

/** Today's plan readings, for the "today's plan reading" goal. */
data class PlanDayProgress(val done: Int, val total: Int)

data class GoalProgress(val current: Int, val target: Int, val met: Boolean, val type: GoalType, val fraction: Float) {
    constructor(current: Int, target: Int, met: Boolean, type: GoalType) :
        this(current, target, met, type, if (target <= 0) (if (met) 1f else 0f) else (current.toFloat() / target).coerceIn(0f, 1f))
}

data class StreakRun(val start: LocalDate, val end: LocalDate, val length: Int)

data class StreakState(
    val current: Int,
    val longest: Int,
    /** Grace days currently held (0..[StatsCalculator.MAX_GRACE]). */
    val graceHeld: Int,
    /** Missed days that a grace day covered. */
    val protectedDates: Set<LocalDate>,
    val todayDone: Boolean,
    /** Yesterday was missed and a grace day kept the streak alive. */
    val protectedYesterday: Boolean,
    /** Today's activity just completed a 7-day block and earned a grace day. */
    val graceEarnedToday: Boolean,
    /** Days of activity until the next grace day is earned. */
    val daysToNextGrace: Int,
    val runs: List<StreakRun>,
) {
    companion object {
        val EMPTY = StreakState(0, 0, 0, emptySet(), false, false, false, StatsCalculator.GRACE_EVERY, emptyList())
    }
}

data class HeatCell(val date: LocalDate, val minutes: Int, val level: Int)

/** [weeks] are columns, each with 7 entries (first day of week first); null = outside the range. */
data class Heatmap(val weeks: List<List<HeatCell?>>, val firstDay: LocalDate, val totalMinutes: Int, val activeDays: Int)

data class WeekDot(val date: LocalDate, val active: Boolean, val isToday: Boolean, val isFuture: Boolean, val protected: Boolean)

data class BookInfo(val id: Int, val name: String, val chapterCount: Int, val isNewTestament: Boolean)

data class ChapterProgressRow(val chapterId: Int, val readAt: Long?, val listenedAt: Long?)

data class CoverageTotals(val chapters: Int, val read: Int, val listened: Int, val both: Int) {
    /** Chapters that are read or listened (or both). */
    val any: Int get() = read + listened - both
    val fraction: Float get() = if (chapters == 0) 0f else any.toFloat() / chapters
    val complete: Boolean get() = chapters > 0 && any == chapters
}

data class BookCoverage(val book: BookInfo, val totals: CoverageTotals, val cells: List<CellState>)

enum class CellState { NONE, READ, LISTENED, BOTH }

data class Coverage(
    val books: List<BookCoverage>,
    val oldTestament: CoverageTotals,
    val newTestament: CoverageTotals,
    val whole: CoverageTotals,
)

data class WeeklySummary(
    val readMinutes: Int,
    val listenMinutes: Int,
    val activeDays: Int,
    val chaptersCompleted: Int,
    /** Book with the most chapters completed this week, and how many. */
    val topBook: Int?,
    val topBookChapters: Int,
) {
    val totalMinutes: Int get() = readMinutes + listenMinutes
}
