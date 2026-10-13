package app.word.core.model.habit

import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

/** A calendar year of reading and listening, summarised. Months are 1..12. */
data class YearSummary(
    val year: Int,
    val readMinutes: Int,
    val listenMinutes: Int,
    val activeDays: Int,
    /** Distinct chapters marked read / listened in the year. */
    val chaptersRead: Int,
    val chaptersListened: Int,
    /** Verses in the distinct chapters read / listened (a chapter counts once however often it was revisited). */
    val versesRead: Int,
    val versesListened: Int,
    /** Longest run of streak days that falls inside the year (runs crossing a year edge are clipped). */
    val longestStreak: Int,
    /** Book with the most distinct chapters finished in the year, and how many. Ties go to the lower id. */
    val topBook: Int?,
    val topBookChapters: Int,
    /** Month with the most time in the Word, and its minutes; null when the year is empty. */
    val busiestMonth: Month?,
    val busiestMonthMinutes: Int,
) {
    val totalMinutes: Int get() = readMinutes + listenMinutes
    val isEmpty: Boolean get() = totalMinutes == 0 && chaptersRead == 0 && chaptersListened == 0
}

object YearInReview {
    /**
     * [daily] is the per-day activity, [events] the chapter read/listen timestamps, [runs] the streak history,
     * [verseCounts] maps chapter id (book * 1000 + chapter) to its verse count.
     */
    fun summarize(
        year: Int,
        daily: Map<LocalDate, DayActivity>,
        events: List<ChapterEvent>,
        runs: List<StreakRun>,
        verseCounts: Map<Int, Int>,
        zone: ZoneId,
    ): YearSummary {
        val days = daily.values.filter { it.date.year == year }
        val readSeconds = days.sumOf { it.readSeconds }
        val listenSeconds = days.sumOf { it.listenSeconds }

        val inYear = events.filter { Instant.ofEpochMilli(it.atMs).atZone(zone).year == year }
        val read = inYear.filter { !it.listened }.map { it.chapterId }.toSet()
        val listened = inYear.filter { it.listened }.map { it.chapterId }.toSet()
        val perBook = (read + listened).groupingBy { it / 1000 }.eachCount()
        val top = perBook.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()

        val start = LocalDate.of(year, 1, 1)
        val end = LocalDate.of(year, 12, 31)
        val longest = runs.maxOfOrNull { r ->
            val s = maxOf(r.start, start)
            val e = minOf(r.end, end)
            if (e.isBefore(s)) 0 else (e.toEpochDay() - s.toEpochDay() + 1).toInt()
        } ?: 0

        val perMonth = days.groupBy { it.date.month }.mapValues { (_, v) -> v.sumOf { it.totalSeconds } }
        val busiest = perMonth.entries.filter { it.value > 0 }
            .sortedWith(compareByDescending<Map.Entry<Month, Int>> { it.value }.thenBy { it.key.value }).firstOrNull()

        return YearSummary(
            year = year,
            readMinutes = readSeconds / 60,
            listenMinutes = listenSeconds / 60,
            activeDays = days.count { StatsCalculator.isActive(it) },
            chaptersRead = read.size,
            chaptersListened = listened.size,
            versesRead = read.sumOf { verseCounts[it] ?: 0 },
            versesListened = listened.sumOf { verseCounts[it] ?: 0 },
            longestStreak = longest,
            topBook = top?.key,
            topBookChapters = top?.value ?: 0,
            busiestMonth = busiest?.key,
            busiestMonthMinutes = (busiest?.value ?: 0) / 60,
        )
    }

    /** Years that have any activity, newest first. */
    fun years(daily: Map<LocalDate, DayActivity>, events: List<ChapterEvent>, zone: ZoneId): List<Int> =
        (daily.values.filter { StatsCalculator.isActive(it) }.map { it.date.year } +
            events.map { Instant.ofEpochMilli(it.atMs).atZone(zone).year }).distinct().sortedDescending()
}
