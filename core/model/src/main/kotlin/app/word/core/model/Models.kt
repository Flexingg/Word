package app.word.core.model

enum class Testament { OT, NT }

data class Book(
    val id: Int,
    val osis: String,
    val name: String,
    val abbrev: String,
    val testament: Testament,
    val chapterCount: Int,
    val aliases: List<String>,
)

/** Para / break flag helpers (see tools/pipeline/README.md). */
object ParaFlags {
    const val LEVEL_MASK = 0x7
    const val NEW_PARAGRAPH = 8
    const val BLANK_BEFORE = 16

    fun level(flags: Int) = flags and LEVEL_MASK
    fun isPoetry(flags: Int) = level(flags) > 0
    fun startsParagraph(flags: Int) = flags and NEW_PARAGRAPH != 0
    fun blankBefore(flags: Int) = flags and BLANK_BEFORE != 0
}

/** One element of `verses.tokens`. */
sealed interface Token {
    /** A phrase; [strongs] is e.g. "G26" or "H2617", [supplied] marks translator-supplied words. */
    data class Text(val text: String, val strongs: String? = null, val supplied: Boolean = false) : Token

    /** Line break; the new line starts with [flags] (same bits as [Verse.para]). */
    data class Break(val flags: Int) : Token
}

data class Verse(
    val id: VerseId,
    val text: String,
    val tokens: List<Token>,
    val para: Int,
) {
    val book get() = id.book
    val chapter get() = id.chapter
    val number get() = id.verse
}

data class Heading(val id: Int, val verseId: VerseId, val level: Int, val text: String)

/** Footnote [marker] goes after [pos] characters of the verse text. */
data class Footnote(val id: Int, val verseId: VerseId, val marker: String, val pos: Int, val text: String)

data class Chapter(
    val book: Book,
    val chapter: Int,
    val verses: List<Verse>,
    val headings: Map<VerseId, List<Heading>>,
    val footnotes: Map<VerseId, List<Footnote>>,
)

data class LexiconEntry(
    val strongs: String,
    val lemma: String,
    val translit: String,
    val pronunciation: String,
    val definition: String,
    val derivation: String,
    val seeAlso: List<String>,
) {
    val isHebrew get() = strongs.startsWith("H", ignoreCase = true)
}

data class CrossRef(val from: VerseId, val toStart: VerseId, val toEnd: VerseId, val votes: Int)

/** Result of a text search; [matches] are char ranges inside [text]. */
data class SearchHit(val verseId: VerseId, val text: String, val matches: List<IntRange>)

/** A verse in a Strong's occurrence list; [highlights] are char ranges of the phrases tagged with the code. */
data class Occurrence(val verseId: VerseId, val text: String, val highlights: List<IntRange>)
