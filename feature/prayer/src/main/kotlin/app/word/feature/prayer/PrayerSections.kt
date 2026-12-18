package app.word.feature.prayer

import app.word.core.data.Prayer
import app.word.core.data.PrayerGroup
import app.word.core.data.PrayerPerson
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** How the Praying list is split into sections. */
enum class SectionBy { PERSON, GROUP }

/** The group chip row: everything, only the user's own prayer life, or one group. */
sealed interface GroupFilter {
    data object All : GroupFilter
    data object Me : GroupFilter
    data class Group(val id: String) : GroupFilter
}

/** Who a prayer is for, as shown on its card. */
sealed interface PrayerFor {
    data object Me : PrayerFor
    data class Person(val person: PrayerPerson) : PrayerFor
    data class Group(val group: PrayerGroup) : PrayerFor
    /** The person or group was deleted while the screen was open. */
    data object Unknown : PrayerFor
}

data class PrayerSection(val key: String, val title: String, val subtitle: String? = null, val personId: String? = null, val prayers: List<Prayer>)

/** Pure grouping and filtering for the Prayer tab, kept apart from Android for tests. */
class PrayerIndex(prayers: List<Prayer>, people: List<PrayerPerson>, val groups: List<PrayerGroup>) {
    private val all = prayers
    val peopleById = people.associateBy { it.id }
    val groupsById = groups.associateBy { it.id }
    val people = people

    fun forOf(p: Prayer): PrayerFor = when {
        p.personId != null -> peopleById[p.personId]?.let { PrayerFor.Person(it) } ?: PrayerFor.Unknown
        p.groupId != null -> groupsById[p.groupId]?.let { PrayerFor.Group(it) } ?: PrayerFor.Unknown
        else -> PrayerFor.Me
    }

    /** The groups a prayer files under: its own group, or its person's groups. */
    fun groupIdsOf(p: Prayer): List<String> = when {
        p.groupId != null -> listOfNotNull(p.groupId)
        p.personId != null -> peopleById[p.personId]?.groupIds.orEmpty()
        else -> emptyList()
    }

    fun matches(p: Prayer, filter: GroupFilter, query: String): Boolean {
        val inFilter = when (filter) {
            GroupFilter.All -> true
            GroupFilter.Me -> p.isPersonal
            is GroupFilter.Group -> filter.id in groupIdsOf(p)
        }
        if (!inFilter) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        val who = when (val f = forOf(p)) {
            is PrayerFor.Person -> f.person.name
            is PrayerFor.Group -> f.group.name
            else -> ""
        }
        return listOf(p.title, p.details, p.answerNote, who).any { it.contains(q, ignoreCase = true) }
    }

    /** Prayers still being prayed for, in sections: the user's own first, then people or groups alphabetically. */
    fun praying(sectionBy: SectionBy, filter: GroupFilter, query: String): List<PrayerSection> {
        val active = all.filter { !it.answered && matches(it, filter, query) }.sortedByDescending { it.updated }
        if (active.isEmpty()) return emptyList()
        val sections = mutableListOf<PrayerSection>()
        active.filter { it.isPersonal }.takeIf { it.isNotEmpty() }?.let {
            sections += PrayerSection("me", MY_PRAYER_LIFE, prayers = it)
        }
        when (sectionBy) {
            SectionBy.PERSON -> {
                active.filter { it.personId != null }.groupBy { it.personId!! }
                    .mapNotNull { (id, list) -> peopleById[id]?.let { it to list } }
                    .sortedBy { it.first.name.lowercase() }
                    .forEach { (person, list) ->
                        val groupNames = person.groupIds.mapNotNull { groupsById[it]?.name }.joinToString(" · ").ifEmpty { null }
                        sections += PrayerSection("person-${person.id}", person.name, groupNames, person.id, list)
                    }
                active.filter { it.personId == null && it.groupId != null }.groupBy { it.groupId!! }
                    .mapNotNull { (id, list) -> groupsById[id]?.let { it to list } }
                    .sortedBy { it.first.sort }
                    .forEach { (g, list) -> sections += PrayerSection("group-${g.id}", g.name, "Whole group", prayers = list) }
            }
            SectionBy.GROUP -> {
                val visibleGroups = if (filter is GroupFilter.Group) groups.filter { it.id == filter.id } else groups
                for (g in visibleGroups) {
                    val list = active.filter { !it.isPersonal && g.id in groupIdsOf(it) }
                    if (list.isNotEmpty()) sections += PrayerSection("group-${g.id}", g.name, prayers = list)
                }
                val loose = active.filter { !it.isPersonal && groupIdsOf(it).none { id -> id in groupsById } }
                if (loose.isNotEmpty()) sections += PrayerSection("nogroup", "Not in a group", prayers = loose)
            }
        }
        return sections
    }

    /** Answered prayers, newest answer first, in month sections. */
    fun answered(filter: GroupFilter, query: String, zone: ZoneId, locale: Locale = Locale.getDefault()): List<PrayerSection> =
        all.filter { it.answered && matches(it, filter, query) }
            .sortedByDescending { it.answeredAt ?: it.updated }
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.answeredAt ?: it.updated).atZone(zone)) }
            .map { (month, list) ->
                PrayerSection("month-$month", "${month.month.getDisplayName(TextStyle.FULL, locale)} ${month.year}", prayers = list)
            }

    /** People in the chosen group (all of them for All; none for Me). */
    fun peopleIn(filter: GroupFilter, query: String): List<PrayerPerson> = when (filter) {
        GroupFilter.All -> people
        GroupFilter.Me -> emptyList()
        is GroupFilter.Group -> people.filter { filter.id in it.groupIds }
    }.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) || it.note.contains(query.trim(), ignoreCase = true) }

    fun counts(personId: String): Pair<Int, Int> {
        val mine = all.filter { it.personId == personId }
        return mine.count { !it.answered } to mine.count { it.answered }
    }

    companion object {
        const val MY_PRAYER_LIFE = "My prayer life"
    }
}
