package app.word.core.data

import androidx.room.withTransaction
import app.word.core.database.user.PersonWithGroups
import app.word.core.database.user.PrayerDao
import app.word.core.database.user.PrayerEntity
import app.word.core.database.user.PrayerGroupEntity
import app.word.core.database.user.PrayerPersonEntity
import app.word.core.database.user.PrayerReminderEntity
import app.word.core.database.user.PrayerVerseEntity
import app.word.core.database.user.PrayerWithLinks
import app.word.core.database.user.UserDatabase
import app.word.core.model.prayer.ReminderRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A named group of people (Family, Church...). */
data class PrayerGroup(val id: String, val name: String, val sort: Int)

data class PrayerPerson(val id: String, val name: String, val note: String, val groupIds: List<String>)

/** A passage linked to a prayer; VerseId values, verse 0 for whole chapters. */
data class PrayerPassage(val start: Int, val end: Int)

data class PrayerReminder(val id: Long, val prayerId: String, val rule: ReminderRule, val enabled: Boolean)

data class Prayer(
    val id: String,
    val title: String,
    val details: String,
    /** Who it's for; null with a null [groupId] means the user's own prayer life. */
    val personId: String?,
    val groupId: String?,
    val answered: Boolean,
    val created: Long,
    val updated: Long,
    val answeredAt: Long?,
    val answerNote: String,
    val prayedCount: Int,
    val lastPrayed: Long?,
    val passages: List<PrayerPassage>,
    val reminders: List<PrayerReminder>,
) {
    val isPersonal: Boolean get() = personId == null && groupId == null
}

/** Starter names offered when the user has no groups yet. */
val SUGGESTED_PRAYER_GROUPS = listOf("Family", "Church", "Friends", "Small group", "Work", "Missions")

@Singleton
class PrayerRepository @Inject constructor(
    private val db: UserDatabase,
    private val dao: PrayerDao,
) {
    /** Outlives screens, for saves that must finish after the user has left (back press, app stop). */
    private val detached = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    fun detached(block: suspend PrayerRepository.() -> Unit) {
        detached.launch { try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } }
    }

    val groups: Flow<List<PrayerGroup>> = dao.observeGroups().map { l -> l.map { it.toModel() } }
    val people: Flow<List<PrayerPerson>> = dao.observePeople().map { l -> l.map { it.toModel() } }
    val prayers: Flow<List<Prayer>> = dao.observePrayers().map { l -> l.map { it.toModel() } }

    fun observePrayer(id: String): Flow<Prayer?> = dao.observePrayer(id).map { it?.toModel() }

    suspend fun prayer(id: String): Prayer? = dao.prayer(id)?.toModel()
    suspend fun person(id: String): PrayerPerson? = dao.person(id)?.toModel()

    fun newId(): String = UUID.randomUUID().toString()

    // ----- groups ------------------------------------------------------------------------------------------------

    /** Adds a group named [name] (trimmed) unless one with that name exists; returns its id either way. */
    suspend fun addGroup(name: String): String? {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return null
        return db.withTransaction {
            dao.groups().firstOrNull { it.name.equals(clean, ignoreCase = true) }?.id
                ?: newId().also { dao.insertGroup(PrayerGroupEntity(it, clean, dao.nextGroupSort(), now())) }
        }
    }

    suspend fun renameGroup(id: String, name: String) {
        name.trim().takeIf { it.isNotEmpty() }?.let { dao.renameGroup(id, it) }
    }

    suspend fun deleteGroup(id: String) = dao.deleteGroup(id)

    // ----- people ------------------------------------------------------------------------------------------------

    /** Saves a person (new when [id] is null) and their groups; returns the id. */
    suspend fun savePerson(id: String?, name: String, note: String, groupIds: List<String>): String {
        val personId = id ?: newId()
        val t = now()
        dao.savePerson(PrayerPersonEntity(personId, name.trim(), note.trim(), created = t, updated = t), groupIds)
        return personId
    }

    /** Change only the selected memberships, using the latest person data. */
    suspend fun setMembers(groupId: String, changes: Map<String, Boolean>) = db.withTransaction {
        if (dao.groups().none { it.id == groupId }) return@withTransaction
        val t = now()
        for ((id, include) in changes) {
            val current = dao.person(id) ?: continue
            val ids = current.groups.map { it.groupId }
            if (include != (groupId in ids)) {
                dao.savePerson(current.person.copy(updated = t), if (include) ids + groupId else ids - groupId)
            }
        }
    }

    suspend fun deletePerson(id: String) = dao.deletePerson(id, now())

    // ----- prayers -----------------------------------------------------------------------------------------------

    /** Inserts or updates the request part of a prayer, keeping its answer, count, passages and reminders. */
    suspend fun savePrayer(id: String, title: String, details: String, personId: String?, groupId: String?) {
        db.withTransaction {
            val old = dao.prayer(id)?.prayer
            val t = now()
            val entity = old?.copy(title = title.trim(), details = details.trim(), personId = personId, groupId = groupId, updated = t)
                ?: PrayerEntity(id, title.trim(), details.trim(), personId, groupId, created = t, updated = t)
            dao.savePrayer(entity)
        }
    }

    /** Marks the prayer answered (or updates the answer) with the user's [note] on how it was answered. */
    suspend fun markAnswered(id: String, note: String, answeredOn: LocalDate? = null) {
        val old = dao.prayer(id)?.prayer ?: return
        val t = now()
        val at = answeredOn?.let { day ->
            // keep the time of day of an earlier answer, or now, so the order within a day stays sensible
            val time = java.time.Instant.ofEpochMilli(old.answeredAt ?: t).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
            day.atTime(time).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        } ?: old.answeredAt ?: t
        dao.updatePrayer(old.copy(status = PrayerEntity.STATUS_ANSWERED, answeredAt = at, answerNote = note.trim(), updated = t))
    }

    /** Back to praying: the answer note is kept in case it's answered later after all. */
    suspend fun reopen(id: String) {
        val old = dao.prayer(id)?.prayer ?: return
        dao.updatePrayer(old.copy(status = PrayerEntity.STATUS_ACTIVE, answeredAt = null, updated = now()))
    }

    suspend fun markPrayed(id: String) = dao.markPrayed(id, now())

    suspend fun deletePrayer(id: String) = dao.deletePrayer(id)

    suspend fun addPassage(prayerId: String, start: Int, end: Int) =
        dao.insertVerses(listOf(PrayerVerseEntity(prayerId, start, maxOf(start, end))))

    suspend fun removePassage(prayerId: String, p: PrayerPassage) = dao.deleteVerse(prayerId, p.start, p.end)

    // ----- reminders ---------------------------------------------------------------------------------------------

    suspend fun saveReminder(prayerId: String, rule: ReminderRule, id: Long = 0, enabled: Boolean = true): Long =
        dao.upsertReminder(
            PrayerReminderEntity(id, prayerId, rule.minuteOfDay, rule.days, rule.date?.toString(), enabled),
        )

    suspend fun setReminderEnabled(id: Long, enabled: Boolean) = dao.setReminderEnabled(id, enabled)

    suspend fun deleteReminder(id: Long) = dao.deleteReminder(id)

    private fun now() = System.currentTimeMillis()
}

// ----- mapping -----------------------------------------------------------------------------------------------------

private fun PrayerGroupEntity.toModel() = PrayerGroup(id, name, sort)

private fun PersonWithGroups.toModel() = PrayerPerson(person.id, person.name, person.note, groups.map { it.groupId })

fun PrayerReminderEntity.toModel() = PrayerReminder(
    id, prayerId,
    ReminderRule(minuteOfDay, days, date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }),
    enabled,
)

private fun PrayerWithLinks.toModel() = Prayer(
    id = prayer.id,
    title = prayer.title,
    details = prayer.details,
    personId = prayer.personId,
    groupId = prayer.groupId,
    answered = prayer.status == PrayerEntity.STATUS_ANSWERED,
    created = prayer.created,
    updated = prayer.updated,
    answeredAt = prayer.answeredAt,
    answerNote = prayer.answerNote,
    prayedCount = prayer.prayedCount,
    lastPrayed = prayer.lastPrayed,
    passages = verses.map { PrayerPassage(it.verseStart, it.verseEnd) }.sortedBy { it.start },
    reminders = reminders.map { it.toModel() }.sortedBy { it.id },
)
