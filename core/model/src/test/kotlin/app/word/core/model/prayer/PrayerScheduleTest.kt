package app.word.core.model.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class PrayerScheduleTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private fun fmt(t: LocalTime) = "%d:%02d".format(t.hour, t.minute)

    @Test fun dailyFiresLaterTodayOrTomorrow() {
        val rule = ReminderRule.daily(LocalTime.of(7, 0))
        // Tue 1 Dec 2026, 6:00 -> today 7:00
        assertEquals(ms(2026, 12, 1, 7, 0), PrayerSchedule.next(rule, ms(2026, 12, 1, 6, 0), zone))
        // exactly at 7:00 -> tomorrow (strictly after now)
        assertEquals(ms(2026, 12, 2, 7, 0), PrayerSchedule.next(rule, ms(2026, 12, 1, 7, 0), zone))
    }

    @Test fun chosenDaysSkipTheOthers() {
        val days = ReminderRule.bit(DayOfWeek.MONDAY) or ReminderRule.bit(DayOfWeek.FRIDAY)
        val rule = ReminderRule(20 * 60 + 30, days)
        // Tue 1 Dec -> Fri 4 Dec 20:30
        assertEquals(ms(2026, 12, 4, 20, 30), PrayerSchedule.next(rule, ms(2026, 12, 1, 9, 0), zone))
        // Fri after 20:30 -> Mon 7 Dec
        assertEquals(ms(2026, 12, 7, 20, 30), PrayerSchedule.next(rule, ms(2026, 12, 4, 21, 0), zone))
        // the same weekday a week later when today's time has passed
        val monOnly = ReminderRule(8 * 60, ReminderRule.bit(DayOfWeek.MONDAY))
        assertEquals(ms(2026, 12, 14, 8, 0), PrayerSchedule.next(monOnly, ms(2026, 12, 7, 9, 0), zone))
    }

    @Test fun onceFiresOnItsDateThenNever() {
        val rule = ReminderRule.once(LocalDate.of(2026, 12, 3), LocalTime.of(9, 15))
        assertEquals(ms(2026, 12, 3, 9, 15), PrayerSchedule.next(rule, ms(2026, 12, 1, 0, 0), zone))
        assertNull(PrayerSchedule.next(rule, ms(2026, 12, 3, 9, 15), zone))
    }

    @Test fun noDaysNeverFires() {
        assertNull(PrayerSchedule.next(ReminderRule(60, 0, null), ms(2026, 12, 1, 0, 0), zone))
    }

    @Test fun daylightSavingGapFiresAfterTheJump() {
        // 8 Mar 2026: 2:00 -> 3:00 in Chicago
        val rule = ReminderRule.daily(LocalTime.of(2, 30))
        assertEquals(ms(2026, 3, 8, 3, 30), PrayerSchedule.next(rule, ms(2026, 3, 8, 1, 0), zone))
    }

    @Test fun describesTheRule() {
        val l = Locale.US
        assertEquals("Every day at 7:00", PrayerSchedule.describe(ReminderRule.daily(LocalTime.of(7, 0)), ::fmt, l))
        assertEquals("Weekdays at 6:30", PrayerSchedule.describe(ReminderRule(390, ReminderRule.WEEKDAYS), ::fmt, l))
        assertEquals("Weekends at 6:30", PrayerSchedule.describe(ReminderRule(390, ReminderRule.WEEKENDS), ::fmt, l))
        val mwf = ReminderRule.bit(DayOfWeek.MONDAY) or ReminderRule.bit(DayOfWeek.WEDNESDAY) or ReminderRule.bit(DayOfWeek.FRIDAY)
        assertEquals("Mon, Wed, Fri at 21:00", PrayerSchedule.describe(ReminderRule(21 * 60, mwf), ::fmt, l))
        assertEquals(
            "Once, Thu Dec 3 at 8:00",
            PrayerSchedule.describe(ReminderRule.once(LocalDate.of(2026, 12, 3), LocalTime.of(8, 0)), ::fmt, l),
        )
    }
}
