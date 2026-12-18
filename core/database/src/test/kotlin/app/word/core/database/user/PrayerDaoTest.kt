package app.word.core.database.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrayerDaoTest {
    private lateinit var db: UserDatabase
    private val dao get() = db.prayerDao()

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = UserDatabase.builder(context, null).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private fun prayer(id: String, person: String? = null, group: String? = null) =
        PrayerEntity(id, "Prayer $id", personId = person, groupId = group, created = 1, updated = 1)

    @Test fun savingAPrayerAgainKeepsItsPassagesAndReminders() = runBlocking {
        dao.savePrayer(prayer("a"))
        dao.insertVerses(listOf(PrayerVerseEntity("a", 50004006, 50004007)))
        dao.upsertReminder(PrayerReminderEntity(prayerId = "a", minuteOfDay = 420, days = 127))
        dao.savePrayer(prayer("a").copy(title = "Renamed", updated = 2))
        val row = dao.prayer("a")!!
        assertEquals("Renamed", row.prayer.title)
        assertEquals(1, row.verses.size)
        assertEquals(1, row.reminders.size)
        assertEquals(listOf("active"), dao.observeReminderRows().first().map { it.status })
    }

    @Test fun editingAPersonKeepsTheirPrayersAndReplacesGroups() = runBlocking {
        dao.insertGroup(PrayerGroupEntity("fam", "Family", 0, 1))
        dao.insertGroup(PrayerGroupEntity("church", "Church", 1, 1))
        dao.savePerson(PrayerPersonEntity("p", "Anna", created = 1, updated = 1), listOf("fam"))
        dao.savePrayer(prayer("a", person = "p"))
        dao.savePerson(PrayerPersonEntity("p", "Anna B.", created = 5, updated = 5), listOf("church", "church"))
        val p = dao.person("p")!!
        assertEquals("Anna B.", p.person.name)
        assertEquals(1L, p.person.created)
        assertEquals(listOf("church"), p.groups.map { it.groupId })
        assertEquals("p", dao.prayer("a")!!.prayer.personId)
    }

    @Test fun deletingPeopleAndGroupsKeepsPrayersAndReminders() = runBlocking {
        dao.insertGroup(PrayerGroupEntity("church", "Church", 0, 1))
        dao.savePerson(PrayerPersonEntity("p", "Ben", created = 1, updated = 1), listOf("church"))
        dao.savePrayer(prayer("forBen", person = "p"))
        dao.savePrayer(prayer("forChurch", group = "church"))
        dao.upsertReminder(PrayerReminderEntity(prayerId = "forBen", minuteOfDay = 60, days = 1))

        dao.deleteGroup("church")
        assertNull(dao.prayer("forChurch")!!.prayer.groupId)
        assertEquals(0, dao.person("p")!!.groups.size)

        dao.deletePerson("p", 123L)
        assertNull(dao.person("p"))
        val kept = dao.prayer("forBen")!!
        assertNull(kept.prayer.personId)
        assertEquals(123L, kept.prayer.updated)
        assertEquals(1, dao.reminders().size)
        assertEquals(2, dao.prayers().size)
    }

    @Test fun markPrayedCounts() = runBlocking {
        dao.savePrayer(prayer("a"))
        dao.markPrayed("a", 10)
        dao.markPrayed("a", 20)
        val p = dao.prayer("a")!!.prayer
        assertEquals(2, p.prayedCount)
        assertEquals(20L, p.lastPrayed)
    }
}
