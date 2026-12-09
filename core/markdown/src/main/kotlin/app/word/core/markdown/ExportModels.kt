package app.word.core.markdown

import app.word.core.model.NoteKind

/** A note as the exporter sees it (no Android / Room types, so everything here is unit-testable). */
data class ExportNote(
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
    val planId: String? = null,
    val planDay: Int? = null,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val bookSection: Int? = null,
    val bookStart: Int? = null,
    val bookEnd: Int? = null,
    val bookQuote: String? = null,
)

/** A highlighted whole-verse range ([start]..[end] are VerseId values) with a [colorId] such as "yellow". */
data class ExportHighlight(val start: Int, val end: Int, val colorId: String)

data class ExportBookmark(val verseId: Int, val label: String, val created: Long)

/** Bible lookups the exporter needs. */
interface ExportContext {
    /** Display name of a book id ("John", "1 Corinthians"). */
    fun bookName(book: Int): String

    /** Verses with ids in [start]..[end] (inclusive, canonical order), at most [limit] of them. */
    fun verses(start: Int, end: Int, limit: Int): List<Pair<Int, String>>
}

/** A note rendered to a file: [path] is relative to the `Word/` folder. */
data class RenderedNote(val id: String, val path: String, val content: String, val hash: String)

/** Everything the exporter wants on disk, relative to the `Word/` folder. */
data class ExportSet(
    val notes: List<RenderedNote>,
    /** Highlights files, Bookmarks.md and README.md: path to content. */
    val aggregates: Map<String, String>,
) {
    /** All files as path to content (used by the zip export). */
    fun allFiles(): Map<String, String> = LinkedHashMap<String, String>().also { m ->
        notes.forEach { m[it.path] = it.content }
        m.putAll(aggregates)
    }
}
