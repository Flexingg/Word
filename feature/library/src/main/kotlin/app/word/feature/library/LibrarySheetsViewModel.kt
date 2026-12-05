package app.word.feature.library

import androidx.lifecycle.ViewModel
import app.word.core.data.BibleRepository
import app.word.core.model.ReferenceFormatter
import app.word.core.model.VerseId
import app.word.core.modules.ModuleEntry
import app.word.core.modules.ModuleRepository
import app.word.core.modules.ModuleType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

data class CommentaryItem(val moduleName: String, val range: String, val text: String)

data class CompareRow(val label: String, val text: String)

data class CommentarySheetData(val title: String, val items: List<CommentaryItem>, val hasCommentaries: Boolean)

data class CompareSheetData(val title: String, val rows: List<CompareRow>)

/** Feeds the reader's "Commentaries" and "Compare translations" sheets. */
@HiltViewModel
class LibrarySheetsViewModel @Inject constructor(
    private val modules: ModuleRepository,
    private val bible: BibleRepository,
) : ViewModel() {
    @Volatile private var names: Map<Int, String> = emptyMap()

    val hasCommentaries: Boolean get() = modules.modules.value.any { it.type == ModuleType.COMMENTARY }

    private suspend fun bookNames(): Map<Int, String> {
        if (names.isEmpty()) names = bible.books().associate { it.id to it.name }
        return names
    }

    private suspend fun label(book: Int, chapter: Int, verse: Int?): String =
        ReferenceFormatter.format(bookNames()[book] ?: "Book $book", chapter, verse?.takeIf { it > 0 })

    suspend fun commentary(sheet: LibrarySheet.Commentary): CommentarySheetData {
        val id = sheet.verse
        val title = if (sheet.wholeChapter) "Commentary on ${label(id.book, id.chapter, null)}" else "Commentaries on ${label(id.book, id.chapter, id.verse)}"
        val hits = if (sheet.wholeChapter) modules.commentaryForChapter(id.book, id.chapter) else modules.commentaryFor(id)
        val items = hits.map { CommentaryItem(it.module.name, rangeLabel(it.entry), it.entry.text) }
        return CommentarySheetData(title, items, hasCommentaries)
    }

    /** The BSB first, then every installed translation that has the verse. */
    suspend fun compare(verse: VerseId): CompareSheetData {
        val rows = ArrayList<CompareRow>()
        bible.verse(verse)?.let { rows += CompareRow("BSB", it.text) }
        modules.compare(verse).forEach { (module, text) -> rows += CompareRow(module.name, text) }
        return CompareSheetData(label(verse.book, verse.chapter, verse.verse), rows)
    }

    private fun rangeLabel(e: ModuleEntry): String {
        val s = e.start
        val name = names[s.book] ?: "Book ${s.book}"
        return when {
            s.chapter == 0 -> name
            s.verse == 0 && e.end.verse >= VerseId.END_OF_CHAPTER -> "$name ${s.chapter}"
            s.verse == 0 -> "$name ${s.chapter} (introduction)"
            e.end.chapter == s.chapter -> ReferenceFormatter.format(name, s.chapter, s.verse, e.end.verse)
            else -> "$name ${s.chapter}:${s.verse}–${e.end.chapter}:${e.end.verse}"
        }
    }
}
