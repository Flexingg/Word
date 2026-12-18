package app.word.core.data

import androidx.room.withTransaction
import app.word.core.database.user.BookmarkDao
import app.word.core.database.user.HighlightDao
import app.word.core.database.user.NoteDao
import app.word.core.database.user.NoteEntity
import app.word.core.database.user.NoteWithTags
import app.word.core.database.user.TagCount
import app.word.core.database.user.VerseFlagDao
import app.word.core.database.user.VerseFlagEntity
import app.word.core.database.user.UserDatabase
import app.word.core.markdown.ExportBookmark
import app.word.core.markdown.ExportHighlight
import app.word.core.markdown.ExportNote
import app.word.core.model.HighlightColor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import app.word.core.model.chapterAnchor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class Note(
    val id: String,
    val kind: NoteKind,
    val title: String,
    val body: String,
    val anchorStart: Int?,
    val anchorEnd: Int?,
    val tags: List<String>,
    val created: Long,
    val updated: Long,
    /** ISO date of a daily or plan-day note. */
    val day: String? = null,
    /** The plan and 1-based plan day of a plan-day note. */
    val planId: String? = null,
    val planDay: Int? = null,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val bookSection: Int? = null,
    val bookStart: Int? = null,
    val bookEnd: Int? = null,
    val bookQuote: String? = null,
) {
    val isBlank get() = title.isBlank() && body.isBlank() && tags.isEmpty()

    /** The calendar date of a daily or plan-day note. */
    val date: java.time.LocalDate? get() = day?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
}

data class Highlight(val id: Long, val start: Int, val end: Int, val color: HighlightColor)
data class Bookmark(val id: Long, val verseId: Int, val label: String, val created: Long)

/**
 * A verse flagged while listening, waiting in the study queue. [verse] has verse 0 for a chapter without verse
 * timings; [positionMs] is where in the chapter's audio it was flagged.
 */
data class VerseFlag(val verse: VerseId, val positionMs: Long?, val created: Long)

/** Mark category for unified search results. */
enum class MarkKind { HIGHLIGHT, BOOKMARK }

/** A highlight or bookmark match returned by [UserRepository.searchMarks]. */
data class MarkHit(
    val kind: MarkKind,
    val verseStart: VerseId,
    val verseEnd: VerseId,
    val color: HighlightColor?,
    val label: String?,
    val text: String,
    val matches: List<IntRange> = emptyList(),
)

/** Candidate mark for filtering in [UserRepository.filterMarks]. */
data class MarkCandidate(
    val kind: MarkKind,
    val verseStart: VerseId,
    val verseEnd: VerseId = verseStart,
    val color: HighlightColor? = null,
    val label: String? = null,
    val text: String = "",
)

/** A range anchored to a note, for the reader's margin indicators. */
data class NoteAnchor(val noteId: String, val kind: NoteKind, val start: Int, val end: Int)

/** What the undo snackbar needs to bring a deleted note back. */
data class DeletedNote(val note: Note)

/** Single entry point for the user's highlights, bookmarks and notes. */
@Singleton
class UserRepository @Inject constructor(
    private val db: UserDatabase,
    private val highlightDao: HighlightDao,
    private val bookmarkDao: BookmarkDao,
    private val noteDao: NoteDao,
    private val flagDao: VerseFlagDao,
    private val bible: BibleRepository,
) {
    /** Writes that must outlive a screen (autosave on back) run here. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _noteDeleted = MutableSharedFlow<DeletedNote>(extraBufferCapacity = 8)

    /** Emits after a note was soft-deleted so the app can offer Undo. */
    val noteDeleted: SharedFlow<DeletedNote> = _noteDeleted.asSharedFlow()

    /** Emits whenever notes, tags, highlights or bookmarks change (drives the vault sync). */
    val changes: Flow<Set<String>> =
        db.invalidationTracker.createFlow("notes", "note_tags", "highlights", "bookmarks", emitInitialState = false)

    // ----- highlights ----------------------------------------------------------------------------------------

    val highlights: Flow<List<Highlight>> = highlightDao.observeAll().map { rows ->
        rows.mapNotNull { r -> HighlightColor.fromId(r.color)?.let { Highlight(r.id, r.verseStart, r.verseEnd, it) } }
    }

    /** Colours whole verses; [color] null clears them. Non-adjacent verses become separate ranges. */
    suspend fun setHighlight(verses: Collection<VerseId>, color: HighlightColor?) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (run in runs(verses)) highlightDao.applyColor(run.first, run.last, color?.id, now)
        }
    }

    // ----- bookmarks -----------------------------------------------------------------------------------------

    val bookmarks: Flow<List<Bookmark>> = bookmarkDao.observeAll().map { rows ->
        rows.map { Bookmark(it.id, it.verseId, it.label, it.created) }
    }

    /** Bookmarks every selected verse, or removes them all if they were all bookmarked. True when added. */
    suspend fun toggleBookmarks(verses: Collection<VerseId>): Boolean =
        bookmarkDao.toggle(verses.map { it.value }.distinct(), System.currentTimeMillis())

    suspend fun removeBookmark(verse: Int) = bookmarkDao.deleteVerses(listOf(verse))

    // ----- flagged verses (study queue) -----------------------------------------------------------------------

    /** Most recently flagged first. */
    val flags: Flow<List<VerseFlag>> = flagDao.observeAll().map { rows ->
        rows.map { VerseFlag(VerseId(it.verseId), it.positionMs, it.created) }
    }

    /** Flags [verse], or unflags it if it is already in the queue. True when flagged. */
    suspend fun toggleFlag(verse: VerseId, positionMs: Long?): Boolean =
        flagDao.toggle(verse.value, positionMs, System.currentTimeMillis())

    suspend fun removeFlag(verse: VerseId) = flagDao.delete(verse.value)

    /** Puts a removed flag back as it was (Undo). */
    suspend fun restoreFlag(flag: VerseFlag) {
        flagDao.put(VerseFlagEntity(verseId = flag.verse.value, positionMs = flag.positionMs, created = flag.created))
    }

    // ----- notes ---------------------------------------------------------------------------------------------

    fun newNoteId(): String = UUID.randomUUID().toString()

    /** [query] is matched against title and body; [kind] and [tag] filter. Most recently updated first. */
    fun observeNotes(query: String = "", kind: NoteKind? = null, tag: String? = null): Flow<List<Note>> =
        noteDao.observe(escapeLike(query.trim()), kind?.id, tag).map { rows -> rows.map { it.toNote() } }

    val anchors: Flow<List<NoteAnchor>> = noteDao.observeAnchors().map { rows ->
        rows.map { NoteAnchor(it.id, NoteKind.fromId(it.kind), it.anchorStart, it.anchorEnd ?: it.anchorStart) }
    }

    val tags: Flow<List<TagCount>> = noteDao.observeTags()

    suspend fun note(id: String): Note? = noteDao.get(id)?.takeIf { !it.note.deleted }?.toNote()

    /** Verse notes covering [verse]. */
    suspend fun notesCovering(verse: VerseId): List<Note> = noteDao.covering(verse.value).map { it.toNote() }

    // ----- daily notes -----------------------------------------------------------------------------------------

    /** The general note for [date], if one was written. */
    suspend fun dayNote(date: java.time.LocalDate): Note? = noteDao.dayNote(date.toString())?.toNote()

    fun observeDayNote(date: java.time.LocalDate): Flow<Note?> = noteDao.observeDayNote(date.toString()).map { it?.toNote() }

    /** The note for [planDay] of the plan [planId], if one was written. */
    suspend fun planDayNote(planId: String, planDay: Int): Note? = noteDao.planDayNote(planId, planDay)?.toNote()

    fun observePlanDayNote(planId: String, planDay: Int): Flow<Note?> =
        noteDao.observePlanDayNote(planId, planDay).map { it?.toNote() }

    /** Days of [planId] that have a note. */
    fun observePlanNoteDays(planId: String): Flow<Set<Int>> = noteDao.observePlanNoteDays(planId).map { it.toSet() }

    suspend fun chapterNotes(book: Int, chapter: Int): List<Note> =
        noteDao.covering(chapterAnchor(book, chapter).value).filter { it.note.kind == NoteKind.CHAPTER.id }.map { it.toNote() }

    fun observeBookSectionNotes(bookId: String, section: Int): Flow<List<Note>> =
        noteDao.observeBookSectionNotes(bookId, section).map { rows -> rows.map { it.toNote() } }

    fun observeBookNotes(bookId: String): Flow<List<Note>> =
        noteDao.observeBookNotes(bookId).map { rows -> rows.map { it.toNote() } }

    suspend fun createBookNote(
        bookId: String,
        bookTitle: String,
        section: Int,
        start: Int = 0,
        end: Int = start,
        quote: String? = null,
        title: String = "",
        body: String = "",
        tags: List<String> = emptyList(),
    ): Note {
        val now = System.currentTimeMillis()
        val note = Note(
            id = newNoteId(),
            kind = NoteKind.BOOK,
            title = title,
            body = body,
            anchorStart = null,
            anchorEnd = null,
            tags = tags,
            created = now,
            updated = now,
            bookId = bookId,
            bookTitle = bookTitle,
            bookSection = section,
            bookStart = start,
            bookEnd = end,
            bookQuote = quote,
        )
        saveNote(note)
        return note
    }

    /** Inserts or updates a note. [Note.updated] is set to now. */
    suspend fun saveNote(note: Note) {
        val now = System.currentTimeMillis()
        noteDao.save(
            NoteEntity(
                id = note.id, kind = note.kind.id, title = note.title, bodyMd = note.body,
                anchorStart = note.anchorStart, anchorEnd = note.anchorEnd ?: note.anchorStart,
                created = note.created, updated = now,
                day = note.day, planId = note.planId, planDay = note.planDay,
                bookId = note.bookId, bookTitle = note.bookTitle, bookSection = note.bookSection,
                bookStart = note.bookStart, bookEnd = note.bookEnd, bookQuote = note.bookQuote,
            ),
            note.tags.map { it.trim().trimStart('#') }.filter { it.isNotEmpty() }.distinct(),
        )
    }

    /** Fire-and-forget save that is not cancelled with the calling screen. */
    // Order editor writes through screen transitions, including a delete during autosave.
    private var lastEditorWrite: kotlinx.coroutines.Job? = null

    @Synchronized
    private fun enqueueEditorWrite(block: suspend () -> Unit) {
        val previous = lastEditorWrite
        lastEditorWrite = scope.launch {
            previous?.join()
            block()
        }
    }

    fun saveNoteDetached(note: Note, finished: (Boolean) -> Unit = {}) {
        enqueueEditorWrite {
            val saved = try {
                saveNote(note)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            kotlinx.coroutines.withContext(Dispatchers.Main.immediate) { finished(saved) }
        }
    }

    /** Soft-deletes (the exported file is removed by the next sync) and announces it for Undo. */
    suspend fun deleteNote(id: String) {
        val n = noteDao.get(id)?.toNote() ?: return
        noteDao.setDeleted(id, true)
        _noteDeleted.tryEmit(DeletedNote(n))
    }

    fun deleteNoteDetached(id: String) {
        enqueueEditorWrite { deleteNote(id) }
    }

    /** Undo for [deleteNote]; re-creates the row if a sync already purged it. */
    suspend fun restoreNote(deleted: DeletedNote) {
        val row = noteDao.get(deleted.note.id)
        if (row != null) noteDao.setDeleted(deleted.note.id, false)
        else noteDao.save(deleted.note.toEntity(), deleted.note.tags)
    }

    // ----- export / backup snapshots -------------------------------------------------------------------------

    /** All rows including soft-deleted ones. */
    suspend fun allNoteRows(): List<NoteWithTags> = noteDao.allIncludingDeleted()

    suspend fun exportNotes(): List<ExportNote> = noteDao.allIncludingDeleted().filter { !it.note.deleted }.map {
        ExportNote(
            it.note.id, NoteKind.fromId(it.note.kind), it.note.title, it.note.bodyMd, it.note.anchorStart,
            it.note.anchorEnd ?: it.note.anchorStart, it.tagNames, it.note.created, it.note.updated,
            day = it.note.day, planId = it.note.planId, planDay = it.note.planDay,
            bookId = it.note.bookId, bookTitle = it.note.bookTitle, bookSection = it.note.bookSection,
            bookStart = it.note.bookStart, bookEnd = it.note.bookEnd, bookQuote = it.note.bookQuote,
        )
    }

    /** One note as the exporter sees it, or null if it is missing or deleted. */
    suspend fun exportNote(id: String): ExportNote? =
        noteDao.get(id)?.takeIf { !it.note.deleted }?.let { row ->
            ExportNote(
                row.note.id, NoteKind.fromId(row.note.kind), row.note.title, row.note.bodyMd, row.note.anchorStart,
                row.note.anchorEnd ?: row.note.anchorStart, row.tagNames, row.note.created, row.note.updated,
                day = row.note.day, planId = row.note.planId, planDay = row.note.planDay,
                bookId = row.note.bookId, bookTitle = row.note.bookTitle, bookSection = row.note.bookSection,
                bookStart = row.note.bookStart, bookEnd = row.note.bookEnd, bookQuote = row.note.bookQuote,
            )
        }

    /**
     * Saves a note read back from a vault file through [saveNote], so cloud sync and every observer see it like any
     * other edit. An existing note keeps its kind, anchor and dates; a new one is a free note. [restore] un-deletes.
     */
    suspend fun importNote(id: String, title: String, body: String, tags: List<String>, created: Long, restore: Boolean) {
        val old = noteDao.get(id)?.toNote()
        if (restore && old != null) noteDao.setDeleted(id, false)
        val base = old ?: Note(id, NoteKind.FREE, title, body, null, null, tags, created, created)
        saveNote(base.copy(title = title, body = body, tags = tags))
    }

    /** Soft-deletes a note whose file was removed from the vault. Unlike [deleteNote] it offers no Undo. */
    suspend fun softDeleteNote(id: String) = noteDao.setDeleted(id, true)

    suspend fun exportHighlights(): List<ExportHighlight> =
        highlightDao.all().map { ExportHighlight(it.verseStart, it.verseEnd, it.color) }

    suspend fun exportBookmarks(): List<ExportBookmark> =
        bookmarkDao.all().map { ExportBookmark(it.verseId, it.label, it.created) }

    suspend fun markExported(id: String, path: String?, hash: String?) = noteDao.markExported(id, path, hash)
    suspend fun purgeNote(id: String) = noteDao.purge(id)

    // ----- search marks --------------------------------------------------------------------------------------

    /**
     * Searches highlights and bookmarks matching [query] (case-insensitive substring in verse text or bookmark label)
     * scoped to books [minBook]..[maxBook], returning up to 100 hits.
     */
    suspend fun searchMarks(
        query: String,
        minBook: Int = 1,
        maxBook: Int = 66,
    ): List<MarkHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val hlEntities = highlightDao.all().filter {
            VerseId(it.verseStart).book in minBook..maxBook
        }
        val bmEntities = bookmarkDao.all().filter {
            VerseId(it.verseId).book in minBook..maxBook
        }

        val candidates = ArrayList<MarkCandidate>(hlEntities.size + bmEntities.size)

        for (h in hlEntities) {
            val start = VerseId(h.verseStart)
            val end = VerseId(h.verseEnd)
            val text = bible.snippet(start, end).text
            candidates += MarkCandidate(
                kind = MarkKind.HIGHLIGHT,
                verseStart = start,
                verseEnd = end,
                color = HighlightColor.fromId(h.color),
                label = null,
                text = text,
            )
        }

        for (b in bmEntities) {
            val v = VerseId(b.verseId)
            val text = bible.snippet(v, v).text
            candidates += MarkCandidate(
                kind = MarkKind.BOOKMARK,
                verseStart = v,
                verseEnd = v,
                color = null,
                label = b.label.ifBlank { null },
                text = text,
            )
        }

        candidates.sortBy { it.verseStart.value }
        return filterMarks(candidates, q, minBook, maxBook, limit = 100)
    }

    companion object {
        /** Splits verse ids into runs of consecutive ids. */
        fun runs(verses: Collection<VerseId>): List<IntRange> {
            val sorted = verses.map { it.value }.distinct().sorted()
            if (sorted.isEmpty()) return emptyList()
            val out = ArrayList<IntRange>()
            var start = sorted[0]
            var prev = start
            for (v in sorted.drop(1)) {
                if (v == prev + 1) prev = v else { out += start..prev; start = v; prev = v }
            }
            out += start..prev
            return out
        }

        /** Escapes LIKE wildcards for the `ESCAPE '\'` clause. */
        fun escapeLike(q: String): String = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        /** Case-insensitive substring ranges of [query] within [text]. */
        fun substringRanges(text: String, query: String): List<IntRange> {
            val q = query.trim()
            if (q.isEmpty() || text.isEmpty()) return emptyList()
            val ranges = ArrayList<IntRange>()
            var start = 0
            while (start < text.length) {
                val idx = text.indexOf(q, start, ignoreCase = true)
                if (idx == -1) break
                ranges.add(idx until idx + q.length)
                start = idx + q.length
            }
            return ranges
        }

        /**
         * Pure filter for [marks] matching [query] by verse text or bookmark label within books [minBook]..[maxBook].
         * Returns at most [limit] hits.
         */
        fun filterMarks(
            marks: List<MarkCandidate>,
            query: String,
            minBook: Int = 1,
            maxBook: Int = 66,
            limit: Int = 100,
        ): List<MarkHit> {
            val q = query.trim()
            if (q.isEmpty()) return emptyList()

            return marks
                .filter { mark ->
                    mark.verseStart.book in minBook..maxBook &&
                        (mark.text.contains(q, ignoreCase = true) ||
                            (mark.label != null && mark.label.contains(q, ignoreCase = true)))
                }
                .take(limit)
                .map { mark ->
                    MarkHit(
                        kind = mark.kind,
                        verseStart = mark.verseStart,
                        verseEnd = mark.verseEnd,
                        color = mark.color,
                        label = mark.label,
                        text = mark.text,
                        matches = substringRanges(mark.text, q),
                    )
                }
        }
    }
}

/** Pure list filtering function for mark search candidates. */
fun filterMarks(
    marks: List<MarkCandidate>,
    query: String,
    minBook: Int = 1,
    maxBook: Int = 66,
    limit: Int = 100,
): List<MarkHit> = UserRepository.filterMarks(marks, query, minBook, maxBook, limit)

internal fun NoteWithTags.toNote() = Note(
    id = note.id, kind = NoteKind.fromId(note.kind), title = note.title, body = note.bodyMd,
    anchorStart = note.anchorStart, anchorEnd = note.anchorEnd, tags = tagNames, created = note.created, updated = note.updated,
    day = note.day, planId = note.planId, planDay = note.planDay,
    bookId = note.bookId, bookTitle = note.bookTitle, bookSection = note.bookSection,
    bookStart = note.bookStart, bookEnd = note.bookEnd, bookQuote = note.bookQuote,
)

internal fun Note.toEntity() = NoteEntity(
    id = id, kind = kind.id, title = title, bodyMd = body, anchorStart = anchorStart, anchorEnd = anchorEnd,
    created = created, updated = updated, day = day, planId = planId, planDay = planDay,
    bookId = bookId, bookTitle = bookTitle, bookSection = bookSection,
    bookStart = bookStart, bookEnd = bookEnd, bookQuote = bookQuote,
)
