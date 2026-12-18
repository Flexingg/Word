package app.word

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReadingGateTest {
    private val date = LocalDate.of(2026, 12, 18)
    @Test fun chosenGoalAndBoundary() {
        val total = ReadingTotal(date, 9, 2)
        assertTrue(total.needsReading(date, false, 10))
        assertFalse(total.needsReading(date, false, 9))
        assertTrue(total.needsReading(date, true, 3))
        assertFalse(total.needsReading(date, true, 2))
    }

    @Test fun staleStatsDoNotLockAppsAndNewDayStartsEmpty() {
        val tomorrow = date.plusDays(1)
        assertFalse(ReadingTotal(date, 0, 0).needsReading(tomorrow, true, 1))
        assertTrue(ReadingTotal(tomorrow, 0, 0).needsReading(tomorrow, true, 1))
    }
}
