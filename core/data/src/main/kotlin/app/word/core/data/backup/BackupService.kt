package app.word.core.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.room.withTransaction
import app.word.core.data.AudioStore
import app.word.core.data.HabitStore
import app.word.core.data.BibleRepository
import app.word.core.data.ReaderStore
import app.word.core.data.UserRepository
import app.word.core.data.vault.ExportBuilder
import app.word.core.database.user.NoteDao
import app.word.core.database.user.NoteEntity
import app.word.core.database.user.NoteTagEntity
import app.word.core.database.user.UserDataDao
import app.word.core.database.user.UserDatabase
import app.word.core.markdown.ZipWriter
import app.word.core.model.HighlightColor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import app.word.core.model.chapterAnchor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

enum class RestoreMode { REPLACE, MERGE }

/** First backup format version that carries memory verses. */
private const val MEMORY_BACKUP_VERSION = 6
private const val BOOKS_BACKUP_VERSION = 7

/** First backup format version that carries catechisms. */
private const val CATECHISM_BACKUP_VERSION = 7

/** What a chosen backup file contains, shown in the confirmation dialog. */
data class RestorePreview(
    val uri: Uri,
    val source: Source,
    val createdAt: String,
    val highlights: Int,
    val bookmarks: Int,
    val notes: Int,
    val hasSettings: Boolean,
    val note: String = "",
) {
    enum class Source { WORD, WORDWIDEWEB }
}

data class RestoreResult(val summary: String)

@Singleton
class BackupService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: UserDatabase,
    private val users: UserRepository,
    private val noteDao: NoteDao,
    private val dataDao: UserDataDao,
    private val bible: BibleRepository,
    private val exportBuilder: ExportBuilder,
    @ReaderStore private val readerStore: DataStore<Preferences>,
    @AudioStore private val audioStore: DataStore<Preferences>,
    @HabitStore private val habitStore: DataStore<Preferences>,
) {
    private val stores get() = mapOf("reader" to readerStore, "audio" to audioStore, "habit" to habitStore)

    // ----- zip export ------------------------------------------------------------------------------------------

    /** Writes every note, highlight file, bookmark list and the README to [uri] as a zip with a Word/ folder. */
    suspend fun exportZip(uri: Uri): Int = withContext(Dispatchers.IO) {
        val files = exportBuilder.build().allFiles()
        context.contentResolver.openOutputStream(uri, "wt")!!.use { ZipWriter.write(it, files) }
        files.size
    }

    // ----- JSON backup -----------------------------------------------------------------------------------------

    suspend fun buildBackup(): BackupFile {
        val notes = users.allNoteRows().filter { !it.note.deleted }.map {
            NoteDto(
                it.note.id, it.note.kind, it.note.title, it.note.bodyMd, it.note.anchorStart, it.note.anchorEnd,
                it.tagNames, it.note.created, it.note.updated,
                day = it.note.day, planId = it.note.planId, planDay = it.note.planDay,
                bookId = it.note.bookId, bookTitle = it.note.bookTitle, bookSection = it.note.bookSection,
                bookStart = it.note.bookStart, bookEnd = it.note.bookEnd, bookQuote = it.note.bookQuote,
            )
        }
        val settings = stores.mapValues { (_, store) ->
            store.data.first().asMap().mapNotNull { (k, v) -> BackupCodec.prefToDto(v)?.let { k.name to it } }.toMap()
        }
        return BackupFile(
            createdAt = Instant.now().toString(),
            appVersion = "word",
            data = BackupData(
                highlights = db.highlightDao().all().map { it.toDto() },
                bookmarks = db.bookmarkDao().all().map { it.toDto() },
                notes = notes,
                sessions = dataDao.sessions().map { it.toDto() },
                chapterProgress = dataDao.chapterProgress().map { it.toDto() },
                plansSubscribed = dataDao.plansSubscribed().map { it.toDto() },
                planProgress = dataDao.planProgress().map { it.toDto() },
                customPlans = db.planDao().customPlans().map { it.toDto() },
                planOverrides = db.planDao().overrides().map { it.toDto() },
                milestones = db.habitDao().milestones().map { it.toDto() },
                verseFlags = db.verseFlagDao().all().map { it.toDto() },
                partners = db.partnerDao().all().map { it.toDto() },
                prayerGroups = db.prayerDao().groups().map { it.toDto() },
                prayerPeople = db.prayerDao().let { dao ->
                    val members = dao.personGroups().groupBy({ it.personId }, { it.groupId })
                    dao.people().map { p ->
                        PrayerPersonDto(p.person.id, p.person.name, p.person.note, members[p.person.id].orEmpty(), p.person.created, p.person.updated)
                    }
                },
                prayers = db.prayerDao().prayers().map { it.toDto() },
                memoryCards = db.memoryDao().all().map { it.toDto() },
                memoryReviews = db.memoryDao().reviews().map { it.toDto() },
                bookHighlights = db.bookStudyDao().allHighlights().map { it.toDto() },
                bookBookmarks = db.bookStudyDao().allBookmarks().map { it.toDto() },
                bookProgress = db.bookStudyDao().allProgress().map { it.toDto() },
                crossLinks = db.bookStudyDao().allCrossLinks().map { it.toDto() },
                catechisms = db.catechismDao().allIncludingDeleted().map { it.toDto() },
                settings = settings,
            ),
        )
    }

    suspend fun exportBackup(uri: Uri) = withContext(Dispatchers.IO) {
        val text = BackupCodec.encode(buildBackup())
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    private fun readText(uri: Uri): String =
        context.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }

    /** Parses [uri] and reports what it holds; throws [BackupException] for unusable files. */
    suspend fun inspect(uri: Uri): RestorePreview = withContext(Dispatchers.IO) {
        val text = readText(uri)
        if (BackupCodec.looksLikeWebBackup(text)) {
            val parser = bible.referenceParser()
            val web = WebBackup.parse(text) { parser.parse(it) }
            val note = buildString {
                append("WordWideWeb web-app backup. Highlights and chapter notes are imported (merged)")
                if (web.skippedWordHighlights > 0) append("; ${web.skippedWordHighlights} word-level highlights are skipped")
                append(". Settings, history, plans and statistics are not imported.")
            }
            RestorePreview(uri, RestorePreview.Source.WORDWIDEWEB, "", web.highlights.size, 0, web.notes.size, false, note)
        } else {
            val file = BackupCodec.decode(text)
            RestorePreview(
                uri, RestorePreview.Source.WORD, file.createdAt, file.data.highlights.size, file.data.bookmarks.size,
                file.data.notes.size, file.data.settings.isNotEmpty(),
            )
        }
    }

    suspend fun restore(preview: RestorePreview, mode: RestoreMode): RestoreResult = withContext(Dispatchers.IO) {
        val text = readText(preview.uri)
        when (preview.source) {
            RestorePreview.Source.WORD -> restoreWord(BackupCodec.decode(text), mode)
            RestorePreview.Source.WORDWIDEWEB -> importWeb(text)
        }
    }

    private suspend fun restoreWord(file: BackupFile, mode: RestoreMode): RestoreResult {
        val d = file.data
        db.withTransaction {
            val existing = noteDao.allIncludingDeleted().associateBy { it.note.id }
            if (mode == RestoreMode.REPLACE) {
                val incoming = d.notes.map { it.id }.toSet()
                // Rows that are not in the backup disappear; exported ones are soft-deleted so the next sync
                // removes their files from the vault.
                for ((id, row) in existing) if (id !in incoming) {
                    if (row.note.exportPath != null) noteDao.setDeleted(id, true) else noteDao.purge(id)
                }
                dataDao.clearHighlights(); dataDao.clearBookmarks(); dataDao.clearSessions()
                dataDao.clearChapterProgress(); dataDao.clearPlansSubscribed(); dataDao.clearPlanProgress()
                db.planDao().clearCustoms(); db.planDao().clearOverrides(); db.habitDao().clearMilestones()
                db.verseFlagDao().clear()
                db.partnerDao().clear()
                // people and prayers go with their groups' cascades; clear all three explicitly anyway
                db.prayerDao().clearPrayers(); db.prayerDao().clearPeople(); db.prayerDao().clearGroups()
                // Older backups know nothing of memory verses; replacing from one must not wipe the deck.
                if (file.version >= MEMORY_BACKUP_VERSION) { db.memoryDao().clearReviews(); db.memoryDao().clearCards() }
                if (file.version >= BOOKS_BACKUP_VERSION) {
                    db.bookStudyDao().clearHighlights()
                    db.bookStudyDao().clearBookmarks()
                    db.bookStudyDao().clearProgress()
                    db.bookStudyDao().clearCrossLinks()
                }
                if (file.version >= CATECHISM_BACKUP_VERSION) db.catechismDao().clear()
            }
            for (n in d.notes) {
                val old = existing[n.id]?.note
                if (mode == RestoreMode.MERGE && old != null && !old.deleted && old.updated >= n.updated) continue
                val entity = n.toEntity().copy(exportPath = old?.exportPath, exportHash = old?.exportHash, deleted = false)
                dataDao.upsertNotes(listOf(entity))
                noteDao.deleteTags(n.id)
                dataDao.upsertNoteTags(n.tagEntities())
            }
            // Highlights: later entries win over overlapping ones, which keeps ranges disjoint.
            for (h in d.highlights.sortedBy { it.updated }) {
                db.highlightDao().applyColor(h.verseStart, h.verseEnd, h.color, h.updated)
            }
            dataDao.insertBookmarks(d.bookmarks.map { it.toEntity() })
            dataDao.insertSessions(d.sessions.map { it.toEntity() })
            val progress = if (mode == RestoreMode.MERGE) {
                val have = dataDao.chapterProgress().associateBy { it.chapterId }
                d.chapterProgress.map { it.toEntity() }.map { n ->
                    val o = have[n.chapterId] ?: return@map n
                    n.copy(
                        readAt = maxOfNullable(o.readAt, n.readAt), listenedAt = maxOfNullable(o.listenedAt, n.listenedAt),
                        readCount = maxOf(o.readCount, n.readCount), listenCount = maxOf(o.listenCount, n.listenCount),
                    )
                }
            } else d.chapterProgress.map { it.toEntity() }
            dataDao.upsertChapterProgress(progress)
            dataDao.upsertPlansSubscribed(d.plansSubscribed.map { it.toEntity() })
            dataDao.upsertPlanProgress(d.planProgress.map { it.toEntity() })
            db.planDao().putCustoms(d.customPlans.map { it.toEntity() })
            db.planDao().putOverrides(d.planOverrides.map { it.toEntity() })
            db.habitDao().upsertMilestones(d.milestones.map { it.toEntity() })
            db.verseFlagDao().insertAll(d.verseFlags.map { it.toEntity() })
            db.partnerDao().putAll(d.partners.map { it.toEntity() })
            restorePrayers(d)
            restoreCatechisms(d)
            restoreMemory(d)
            restoreBooks(d, mode)
        }
        for ((name, values) in d.settings) {
            val store = stores[name] ?: continue
            store.edit { prefs ->
                if (mode == RestoreMode.REPLACE) prefs.clear()
                applyPrefs(prefs, values)
            }
        }
        val verb = if (mode == RestoreMode.REPLACE) "Replaced with" else "Merged"
        return RestoreResult("$verb backup: ${d.notes.size} notes, ${d.highlights.size} highlights, ${d.bookmarks.size} bookmarks" +
            (if (d.prayers.isNotEmpty()) ", ${d.prayers.size} prayers" else "") +
            (if (d.memoryCards.isNotEmpty()) ", ${d.memoryCards.count { !it.deleted }} memory cards" else "") +
            (if (d.catechisms.any { !it.deleted }) ", ${d.catechisms.count { !it.deleted }} catechisms" else ""))
    }

    /** A catechism merges by id like a card: the later `updated` wins and brings its items with it. */
    private suspend fun restoreCatechisms(d: BackupData) {
        val dao = db.catechismDao()
        for (c in d.catechisms) {
            val old = dao.get(c.id)?.catechism
            if (old == null || old.updated < c.updated) dao.save(c.toEntity(), c.itemEntities())
        }
    }

    /** Cards merge by id and the later `updated` wins (a deletion is just a newer copy); reviews already logged are skipped. */
    private suspend fun restoreMemory(d: BackupData) {
        val dao = db.memoryDao()
        for (c in d.memoryCards) dao.mergeCard(c.toEntity())
        val known = dao.all().map { it.id }.toSet()
        dao.insertReviews(d.memoryReviews.filter { it.cardId in known }.map { it.toEntity() })
    }

    private suspend fun restoreBooks(d: BackupData, mode: RestoreMode) {
        val dao = db.bookStudyDao()
        for (h in d.bookHighlights.sortedBy { it.updated }) {
            dao.applyHighlightColor(h.bookId, h.section, h.blockStart, h.blockEnd, h.color, h.updated)
        }
        dao.insertBookmarks(d.bookBookmarks.map { it.toEntity().copy(id = 0) })
        if (mode == RestoreMode.MERGE) {
            val existing = dao.allProgress().associateBy { it.bookId }
            val merged = d.bookProgress.map { it.toEntity() }.map { n ->
                val o = existing[n.bookId] ?: return@map n
                val readUnion = (parseReadSections(o.readSections) + parseReadSections(n.readSections))
                    .sorted()
                    .joinToString(",")
                val newest = if (n.updated >= o.updated) n else o
                newest.copy(readSections = readUnion)
            }
            dao.upsertAllProgress(merged)
        } else {
            dao.upsertAllProgress(d.bookProgress.map { it.toEntity() })
        }
        val existingLinks = dao.allCrossLinks().associateBy { it.id }
        for (l in d.crossLinks) {
            val old = existingLinks[l.id]
            if (mode == RestoreMode.REPLACE || old == null || l.updated >= old.updated) {
                dao.upsertCrossLink(l.toEntity())
            }
        }
    }

    private fun parseReadSections(raw: String): Set<Int> =
        raw.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    /** Groups, people and memberships are added when missing; a prayer replaces the local copy when it is newer. */
    private suspend fun restorePrayers(d: BackupData) {
        val dao = db.prayerDao()
        dao.insertGroups(d.prayerGroups.map { it.toEntity() })
        val groupIds = dao.groups().map { it.id }.toSet()
        dao.insertPeople(d.prayerPeople.map { it.toEntity() })
        dao.insertPersonGroups(
            d.prayerPeople.flatMap { p -> p.groupIds.filter { it in groupIds }.map { app.word.core.database.user.PrayerPersonGroupEntity(p.id, it) } },
        )
        val personIds = dao.people().map { it.person.id }.toSet()
        for (p in d.prayers) {
            val entity = p.toEntity().copy(
                personId = p.personId?.takeIf { it in personIds },
                groupId = p.groupId?.takeIf { it in groupIds },
            )
            val old = dao.prayer(p.id)
            if (old == null) {
                dao.insertPrayer(entity)
                dao.insertVerses(p.verseEntities())
                dao.upsertReminders(p.reminderEntities())
            } else if (old.prayer.updated < p.updated) {
                dao.updatePrayer(entity)
                dao.insertVerses(p.verseEntities())
            }
        }
    }

    private fun maxOfNullable(a: Long?, b: Long?): Long? = if (a == null) b else if (b == null) a else maxOf(a, b)

    private fun applyPrefs(prefs: MutablePreferences, values: Map<String, PrefDto>) {
        for ((name, dto) in values) {
            when (val v = BackupCodec.dtoToPref(dto)) {
                is Boolean -> prefs[booleanPreferencesKey(name)] = v
                is Int -> prefs[intPreferencesKey(name)] = v
                is Long -> prefs[longPreferencesKey(name)] = v
                is Float -> prefs[floatPreferencesKey(name)] = v
                is Double -> prefs[doublePreferencesKey(name)] = v
                is String -> prefs[stringPreferencesKey(name)] = v
                is Set<*> -> prefs[stringSetPreferencesKey(name)] = v.filterIsInstance<String>().toSet()
                else -> {}
            }
        }
    }

    private suspend fun importWeb(text: String): RestoreResult {
        val parser = bible.referenceParser()
        val web = WebBackup.parse(text) { parser.parse(it) }
        val now = System.currentTimeMillis()
        db.withTransaction {
            // consecutive verses of one colour become a single range
            val sorted = web.highlights.sortedBy { it.verse.value }
            var i = 0
            while (i < sorted.size) {
                var j = i
                while (j + 1 < sorted.size && sorted[j + 1].color == sorted[i].color &&
                    sorted[j + 1].verse.value == sorted[j].verse.value + 1
                ) j++
                db.highlightDao().applyColor(sorted[i].verse.value, sorted[j].verse.value, sorted[i].color.id, now)
                i = j + 1
            }
            for (n in web.notes) {
                if (noteDao.get(n.id) != null) continue // already imported earlier
                val anchor = chapterAnchor(n.book, n.chapter).value
                noteDao.save(
                    NoteEntity(n.id, NoteKind.CHAPTER.id, "", n.text, anchor, anchor, created = now, updated = now),
                    listOf("imported"),
                )
            }
        }
        return RestoreResult("Imported ${web.highlights.size} highlighted verses and ${web.notes.size} chapter notes from WordWideWeb")
    }
}
