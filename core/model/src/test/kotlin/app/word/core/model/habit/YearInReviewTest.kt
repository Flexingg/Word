package app.word.core.model.habit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset

class YearInReviewTest {
    private val zone = ZoneOffset.UTC
    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun day(y: Int, m: Int, d: Int, read: Int = 0, listen: Int = 0) =
        LocalDate.of(y, m, d).let { it to DayActivity(it, readSeconds = read, listenSeconds = listen) }

    @Test fun summarizesOnlyTheRequestedYear() {
        val daily = mapOf(
            day(2025, 12, 31, read = 600),
            day(2026, 3, 1, read = 1200, listen = 600),
            day(2026, 3, 2, read = 600),
            day(2026, 7, 4, listen = 600),
        )
        val events = listOf(
            ChapterEvent(43003, ms(2026, 3, 1), false),
            ChapterEvent(43003, ms(2026, 7, 4), false), // revisited: counts once
            ChapterEvent(43004, ms(2026, 3, 2), true),
            ChapterEvent(19023, ms(2026, 7, 4), true),
            ChapterEvent(1001, ms(2025, 12, 31), false), // other year
        )
        val runs = listOf(StreakRun(LocalDate.of(2025, 12, 20), LocalDate.of(2026, 1, 5), 17), StreakRun(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 2), 2))
        val s = YearInReview.summarize(2026, daily, events, runs, mapOf(43003 to 36, 43004 to 54, 19023 to 6), zone)

        assertEquals(30, s.readMinutes)
        assertEquals(20, s.listenMinutes)
        assertEquals(3, s.activeDays)
        assertEquals(1, s.chaptersRead)
        assertEquals(2, s.chaptersListened)
        assertEquals(36, s.versesRead)
        assertEquals(60, s.versesListened)
        assertEquals(5, s.longestStreak) // 17-day run clipped to Jan 1..5
        assertEquals(43, s.topBook)
        assertEquals(2, s.topBookChapters)
        assertEquals(Month.MARCH, s.busiestMonth)
        assertEquals(40, s.busiestMonthMinutes)
    }

    @Test fun emptyYear() {
        val s = YearInReview.summarize(2026, emptyMap(), emptyList(), emptyList(), emptyMap(), zone)
        assertTrue(s.isEmpty)
        assertNull(s.topBook)
        assertNull(s.busiestMonth)
        assertEquals(0, s.longestStreak)
    }

    @Test fun yearsListedNewestFirst() {
        val daily = mapOf(day(2024, 5, 1, read = 300))
        val events = listOf(ChapterEvent(1001, ms(2026, 1, 2), false))
        assertEquals(listOf(2026, 2024), YearInReview.years(daily, events, zone))
    }
}
