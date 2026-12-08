package app.word.core.circles

import app.word.core.model.prayer.ReminderRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class CircleRemindersTest {
    private fun store() = CircleReminderStore(File(java.nio.file.Files.createTempDirectory("rem").toFile(), "r.json"))

    @Test fun labels() {
        assertEquals("Every day at 9:00 PM", CircleReminder(1, "c", "Family", 21 * 60, ReminderRule.EVERY_DAY).label())
        assertEquals("Weekdays at 7:30 AM", CircleReminder(1, "c", "Family", 7 * 60 + 30, ReminderRule.WEEKDAYS).label())
        assertEquals("Mon, Wed at 12:05 AM", CircleReminder(1, "c", "F", 5, 0b101).label())
        assertEquals("Every day at 12:00 PM", CircleReminder(1, "c", "F", 12 * 60, ReminderRule.EVERY_DAY).label())
    }

    @Test fun storeRoundTripsAndFiltersByCircle() {
        val s = store()
        val a = CircleReminder(1, "c1", "Family \"A\"", 540, ReminderRule.EVERY_DAY)
        val b = CircleReminder(2, "c2", "Study", 600, ReminderRule.WEEKDAYS, enabled = false)
        s.save(a); s.save(b)
        assertEquals(listOf(a, b), s.all())
        assertEquals(listOf(a), s.forCircle("c1"))
        s.save(a.copy(enabled = false))
        assertEquals(false, s.get(1)!!.enabled)
        s.delete(1)
        assertNull(s.get(1)); assertEquals(1, s.all().size)
    }

    @Test fun anEmptyOrCorruptFileIsNoReminders() {
        val f = File(java.nio.file.Files.createTempDirectory("rem").toFile(), "r.json")
        assertEquals(emptyList<CircleReminder>(), CircleReminderStore(f).all())
        f.writeText("{nope"); assertEquals(emptyList<CircleReminder>(), CircleReminderStore(f).all())
    }

    @Test fun theLinkOpensThePrayerSection() {
        assertEquals("word://circle/c1?section=prayer", CircleReminderScheduler.link("c1"))
    }
}
