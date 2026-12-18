package app.word.feature.prayer

import app.word.core.data.Prayer
import app.word.core.data.PrayerGroup
import app.word.core.data.PrayerPerson
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class PrayerIndexTest {
    private val family = PrayerGroup("fam", "Family", 0)
    private val church = PrayerGroup("church", "Church", 1)
    private val anna = PrayerPerson("anna", "Anna", "", listOf("fam", "church"))
    private val ben = PrayerPerson("ben", "Ben", "", emptyList())

    private fun prayer(
        id: String, person: String? = null, group: String? = null, answeredOn: LocalDate? = null, updated: Long = 1, title: String = id,
    ) = Prayer(
        id, title, "", person, group, answeredOn != null, 1, updated,
        answeredOn?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(), "", 0, null, emptyList(), emptyList(),
    )

    private val prayers = listOf(
        prayer("mine", updated = 5),
        prayer("annaJob", person = "anna", updated = 4),
        prayer("benHealth", person = "ben", updated = 3, title = "Healing"),
        prayer("building", group = "church", updated = 2),
        prayer("annaAnswered", person = "anna", answeredOn = LocalDate.of(2026, 11, 20)),
        prayer("oldAnswer", answeredOn = LocalDate.of(2026, 10, 2)),
    )
    private val index = PrayerIndex(prayers, listOf(anna, ben), listOf(family, church))

    @Test fun byPersonPutsMyPrayersFirstThenPeopleThenWholeGroups() {
        val s = index.praying(SectionBy.PERSON, GroupFilter.All, "")
        assertEquals(listOf("My prayer life", "Anna", "Ben", "Church"), s.map { it.title })
        assertEquals("Family · Church", s[1].subtitle)
        assertEquals(listOf("annaJob"), s[1].prayers.map { it.id })
    }

    @Test fun byGroupFilesPeoplesPrayersUnderEachOfTheirGroups() {
        val s = index.praying(SectionBy.GROUP, GroupFilter.All, "")
        assertEquals(listOf("My prayer life", "Family", "Church", "Not in a group"), s.map { it.title })
        assertEquals(listOf("annaJob"), s[1].prayers.map { it.id })
        assertEquals(listOf("annaJob", "building"), s[2].prayers.map { it.id })
        assertEquals(listOf("benHealth"), s[3].prayers.map { it.id })
    }

    @Test fun filtersByGroupMeAndText() {
        assertEquals(
            listOf("annaJob", "building"),
            index.praying(SectionBy.PERSON, GroupFilter.Group("church"), "").flatMap { s -> s.prayers.map { it.id } },
        )
        assertEquals(listOf("mine"), index.praying(SectionBy.PERSON, GroupFilter.Me, "").flatMap { s -> s.prayers.map { it.id } })
        // text matches the title or who it's for
        assertEquals(listOf("benHealth"), index.praying(SectionBy.PERSON, GroupFilter.All, "heal").flatMap { s -> s.prayers.map { it.id } })
        assertEquals(listOf("annaJob"), index.praying(SectionBy.PERSON, GroupFilter.All, "anna").flatMap { s -> s.prayers.map { it.id } })
    }

    @Test fun answeredAreNewestFirstByMonth() {
        val s = index.answered(GroupFilter.All, "", ZoneOffset.UTC, Locale.US)
        assertEquals(listOf("November 2026", "October 2026"), s.map { it.title })
        assertEquals(listOf("annaAnswered"), s[0].prayers.map { it.id })
    }

    @Test fun noteSearchRespectsGroup() {
        val people = listOf(anna, ben).map { it.copy(note = "Check in") }
        val search = PrayerIndex(prayers, people, listOf(family, church))
        assertEquals(listOf("anna"), search.peopleIn(GroupFilter.Group("fam"), " CHECK ").map { it.id })
    }

    @Test fun peopleAndCounts() {
        assertEquals(listOf("anna"), index.peopleIn(GroupFilter.Group("fam"), "").map { it.id })
        assertEquals(1 to 1, index.counts("anna"))
    }
}
