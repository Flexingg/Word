package app.word.core.habit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ReminderPlannerTest {
    private val ny = ZoneId.of("America/New_York")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val hour = 3_600_000L

    private fun zdt(y: Int, m: Int, d: Int, h: Int, min: Int, zone: ZoneId) =
        ZonedDateTime.of(LocalDateTime.of(y, m, d, h, min), zone)

    @Test fun laterTodayWhenTimeIsAhead() {
        val now = zdt(2025, 6, 10, 6, 0, ny)
        val next = ReminderPlanner.nextTrigger(now, LocalTime.of(7, 30))
        assertEquals(LocalDate.of(2025, 6, 10), next.toLocalDate())
        assertEquals(LocalTime.of(7, 30), next.toLocalTime())
    }

    @Test fun tomorrowWhenTimeHasPassed() {
        val now = zdt(2025, 6, 10, 9, 0, ny)
        val next = ReminderPlanner.nextTrigger(now, LocalTime.of(7, 30))
        assertEquals(LocalDate.of(2025, 6, 11), next.toLocalDate())
    }

    @Test fun exactlyNowRollsToTomorrow() {
        val now = zdt(2025, 6, 10, 7, 30, ny)
        val next = ReminderPlanner.nextTrigger(now, LocalTime.of(7, 30))
        assertEquals(LocalDate.of(2025, 6, 11), next.toLocalDate())
        assertEquals(24 * hour, ReminderPlanner.delayMs(now.toInstant().toEpochMilli(), ny, LocalTime.of(7, 30)))
    }

    @Test fun springForwardGapShiftsForward() {
        // 2025-03-09: 02:00-03:00 does not exist in New York.
        val now = zdt(2025, 3, 9, 1, 0, ny)
        val next = ReminderPlanner.nextTrigger(now, LocalTime.of(2, 30))
        assertEquals(LocalDate.of(2025, 3, 9), next.toLocalDate())
        assertEquals(LocalTime.of(3, 30), next.toLocalTime())
        assertEquals(hour + hour / 2, ReminderPlanner.delayMs(now.toInstant().toEpochMilli(), ny, LocalTime.of(2, 30)))
    }

    @Test fun springForwardDayIsShort() {
        val now = zdt(2025, 3, 8, 10, 0, ny)
        val delay = ReminderPlanner.delayMs(now.toInstant().toEpochMilli(), ny, LocalTime.of(7, 30))
        assertEquals(20 * hour + hour / 2, delay)
    }

    @Test fun fallBackUsesFirstOccurrence() {
        // 2025-11-02: 01:30 happens twice; the first one (EDT) is next from 00:30.
        val now = zdt(2025, 11, 2, 0, 30, ny)
        val next = ReminderPlanner.nextTrigger(now, LocalTime.of(1, 30))
        assertEquals(ZoneOffset.ofHours(-4), next.offset)
        assertEquals(hour, ReminderPlanner.delayMs(now.toInstant().toEpochMilli(), ny, LocalTime.of(1, 30)))
    }

    @Test fun fallBackDayIsLong() {
        val now = zdt(2025, 11, 1, 10, 0, ny)
        val delay = ReminderPlanner.delayMs(now.toInstant().toEpochMilli(), ny, LocalTime.of(7, 30))
        assertEquals(22 * hour + hour / 2, delay)
    }

    @Test fun zonesDifferForTheSameInstant() {
        val nowMs = zdt(2025, 6, 10, 6, 0, ny).toInstant().toEpochMilli()
        val a = ReminderPlanner.nextTriggerMs(nowMs, ny, LocalTime.of(7, 30))
        val b = ReminderPlanner.nextTriggerMs(nowMs, tokyo, LocalTime.of(7, 30))
        assertEquals(nowMs + hour + hour / 2, a)
        assertTrue(b != a)
        assertEquals(LocalTime.of(7, 30), java.time.Instant.ofEpochMilli(b).atZone(tokyo).toLocalTime())
    }

    @Test fun sundayFromMidweek() {
        val now = zdt(2026, 10, 14, 10, 0, ny)
        val next = java.time.Instant.ofEpochMilli(ReminderPlanner.nextSunday(now.toInstant().toEpochMilli(), ny)).atZone(ny)
        assertEquals(DayOfWeek.SUNDAY, next.dayOfWeek)
        assertEquals(LocalDate.of(2026, 10, 18), next.toLocalDate())
        assertEquals(LocalTime.of(18, 30), next.toLocalTime())
    }

    @Test fun sundayBeforeTimeUsesToday() {
        val now = zdt(2026, 10, 18, 10, 0, ny)
        val next = java.time.Instant.ofEpochMilli(ReminderPlanner.nextSunday(now.toInstant().toEpochMilli(), ny)).atZone(ny)
        assertEquals(LocalDate.of(2026, 10, 18), next.toLocalDate())
    }

    @Test fun sundayAtOrAfterTimeUsesNextWeek() {
        for (t in listOf(zdt(2026, 10, 18, 18, 30, ny), zdt(2026, 10, 18, 20, 0, ny))) {
            val next = java.time.Instant.ofEpochMilli(ReminderPlanner.nextSunday(t.toInstant().toEpochMilli(), ny)).atZone(ny)
            assertEquals(LocalDate.of(2026, 10, 25), next.toLocalDate())
        }
    }

    @Test fun lateSkip() {
        val target = 1_000_000L
        assertTrue(ReminderPlanner.shouldPostLate(target, target))
        assertTrue(ReminderPlanner.shouldPostLate(target + 10 * 60_000L, target))
        assertTrue(ReminderPlanner.shouldPostLate(target + 3 * hour, target))
        assertFalse(ReminderPlanner.shouldPostLate(target + 3 * hour + 1, target))
        assertTrue(ReminderPlanner.shouldPostLate(target - 1000, target))
    }

    @Test fun decision() {
        assertTrue(ReminderPlanner.shouldRemind(enabled = true, goalMet = false, alreadySentToday = false))
        assertFalse(ReminderPlanner.shouldRemind(enabled = false, goalMet = false, alreadySentToday = false))
        assertFalse(ReminderPlanner.shouldRemind(enabled = true, goalMet = true, alreadySentToday = false))
        assertFalse(ReminderPlanner.shouldRemind(enabled = true, goalMet = false, alreadySentToday = true))
    }
}
