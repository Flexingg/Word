package app.word.core.modules

import app.word.core.model.VerseId
import kotlinx.serialization.Serializable
import java.io.File

enum class ModuleType { BIBLE, COMMENTARY, BOOK }

/** What an importer learned about a module before (or while) reading its text. */
data class ModuleMeta(
    val id: String,
    val name: String,
    val type: ModuleType,
    /** BCP 47-ish language code ("en", "grc"), or empty when the source does not say. */
    val language: String = "",
    /** The license / About text shown before and after import. */
    val about: String = "",
    /** "KJV" for verse-keyed modules; empty for books. */
    val versification: String = "",
    /** The format of the original: "sword", "usfm", "osis" or "markdown". */
    val format: String = "",
    val author: String = "",
    val contentHash: String = "",
)

/** An installed module as listed in the library; persisted in the registry. */
@Serializable
data class ModuleInfo(
    val id: String,
    val name: String,
    val type: ModuleType,
    val language: String = "",
    val about: String = "",
    val versification: String = "",
    val format: String = "",
    /** Size of the module's database on disk, in bytes. */
    val sizeBytes: Long = 0,
    val entryCount: Int = 0,
    val importedAt: Long = 0,
    /** File name of the kept original below `modules/src/`; empty when there is none. */
    val sourceFile: String = "",
    /** The name the file had when it was imported (importers read ids and languages from it). */
    val sourceName: String = "",
    val author: String = "",
    val contentHash: String = "",
    val synced: Boolean = false,
    val circleIds: List<String> = emptyList(),
)

/** One 1-based paragraph/heading/poetry block inside a book module section. */
data class BookBlock(
    val sectionIdx: Int,
    val blockIdx: Int,
    val kind: BlockKind,
    val text: String,
    val spans: List<StyleSpan>,
)

/** Auto-detected Scripture citation inside an imported book paragraph. */
data class BookBibleRef(
    val bookId: String,
    val bookTitle: String,
    val sectionIdx: Int,
    val sectionTitle: String = "",
    val blockIdx: Int,
    val startOffset: Int,
    val endOffset: Int,
    val verseStart: Int,
    val verseEnd: Int,
    val excerpt: String = "",
)

/** Full-text search match inside an imported book module. */
data class BookSearchHit(
    val bookId: String,
    val bookTitle: String,
    val sectionIdx: Int,
    val sectionTitle: String,
    val blockIdx: Int,
    val text: String,
    val ranges: List<IntRange>,
)

/** Exportable section payload for personal sync and Circle book uploads. */
@kotlinx.serialization.Serializable
data class BookChapterPayload(
    val idx: Int,
    val level: Int,
    val title: String,
    val text: String,
)

/** One verse or verse range of a Bible or commentary. A verse number of 0 is a chapter introduction. */
data class ModuleEntry(val start: VerseId, val end: VerseId, val text: String)

/** One section of a book, in reading order. [level] is 1 for the top level of the table of contents. */
data class BookSection(val index: Int, val level: Int, val title: String, val text: String)

/** Where an importer writes what it reads. Calls come in order: [begin] first, then entries or sections. */
interface ModuleSink {
    fun begin(meta: ModuleMeta)

    /** [text] is in the markup of [Mk] (use [MarkupBuilder]). */
    fun entry(start: VerseId, end: VerseId, text: String)

    fun section(level: Int, title: String, text: String)
}

fun interface Progress {
    /** [fraction] is 0..1; importers report coarsely and never go backwards. */
    fun report(fraction: Float)

    companion object {
        val NONE = Progress { }
    }
}

/** A file to import: [file] holds the bytes, [displayName] is the name the user knows it by. */
class ImportSource(val file: File, val displayName: String) {
    val extension: String get() = displayName.substringAfterLast('.', "").lowercase()
}

/** A reason an import cannot proceed, worded for the user. */
class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface ModuleImporter {
    /** Cheap check by name and a peek at the content; false lets the next importer try. */
    fun accepts(source: ImportSource): Boolean

    /** Reads [source] and feeds [sink]. Throws [ImportException] for input that cannot be used. */
    fun import(source: ImportSource, sink: ModuleSink, progress: Progress)
}
