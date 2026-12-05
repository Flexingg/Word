package app.word.feature.reader

import androidx.compose.runtime.Immutable
import app.word.core.model.ReferenceFormatter
import app.word.core.model.VerseId

/** A note as the margin sees it: its Markdown and the VerseId range it is anchored to. */
@Immutable
data class MarginNote(
    val id: String,
    val title: String,
    val body: String,
    val chapterNote: Boolean,
    val start: Int,
    val end: Int,
)

/** One note card, ready to draw. Equal cards compare equal so an unrelated note change does not redraw it. */
@Immutable
data class MarginCard(
    val noteId: String,
    /** "John 3:16-18", or "Genesis 1-9" for a chapter run. */
    val label: String,
    val title: String,
    val body: String,
    /** The body is long enough that a card starts collapsed. */
    val long: Boolean,
)

/** Where each card goes: the key of the reader item (paragraph or chapter header) it is drawn with. */
@Immutable
class MarginLayout(private val byItem: Map<String, List<MarginCard>>) {
    fun cardsFor(itemKey: String): List<MarginCard> = byItem[itemKey] ?: emptyList()

    val isEmpty: Boolean get() = byItem.isEmpty()

    override fun equals(other: Any?) = other is MarginLayout && other.byItem == byItem
    override fun hashCode() = byItem.hashCode()

    companion object {
        val EMPTY = MarginLayout(emptyMap())
    }
}

/** The cards of a margin run that fit, and how many sit behind "+N more". */
data class MarginStack(val shown: List<MarginCard>, val hidden: Int)

/**
 * Pure placement of notes into the reader's items. Notes ride along with the item they belong to, so a card is
 * always top-aligned with its verse's paragraph and cards of one paragraph stack (push each other down) in order.
 */
object MarginPlacement {
    /** Cards beyond this many in one paragraph's margin sit behind "+N more". */
    const val MAX_VISIBLE = 2

    /** A chapter note over a run of chapters is shown in each of them, up to this many. */
    private const val MAX_CHAPTER_RUN = 150

    private const val LONG_CHARS = 140
    private const val LONG_LINES = 4

    fun place(items: List<ReaderItem>, notes: List<MarginNote>, bookName: (Int) -> String): MarginLayout {
        if (notes.isEmpty() || items.isEmpty()) return MarginLayout.EMPTY
        val paragraphs = items.filterIsInstance<ReaderItem.Paragraph>()
        val firsts = IntArray(paragraphs.size) { paragraphs[it].verses.minOf { v -> v.value } }
        val headers = items.filterIsInstance<ReaderItem.ChapterHeader>().associateBy { it.book to it.chapter }
        val placed = HashMap<String, MutableList<MarginCard>>()

        for (note in notes.sortedWith(compareBy({ it.start }, { it.end }, { it.id }))) {
            val card = card(note, bookName)
            if (note.chapterNote) {
                val s = VerseId(note.start)
                val e = VerseId(note.end)
                val last = if (e.book == s.book && e.chapter >= s.chapter) minOf(e.chapter, s.chapter + MAX_CHAPTER_RUN - 1) else s.chapter
                for (c in s.chapter..last) headers[s.book to c]?.let { placed.getOrPut(it.key) { ArrayList() } += card }
            } else {
                paragraphFor(paragraphs, firsts, VerseId(note.start))?.let { placed.getOrPut(it.key) { ArrayList() } += card }
            }
        }
        return MarginLayout(placed)
    }

    /**
     * The paragraph that holds [verse]. A verse the chapter lacks (or verse 0) falls back to the paragraph before
     * it in the same chapter, or the chapter's first. Null when that chapter is not loaded.
     */
    private fun paragraphFor(paragraphs: List<ReaderItem.Paragraph>, firsts: IntArray, verse: VerseId): ReaderItem.Paragraph? {
        var i = firsts.binarySearch(verse.value)
        if (i < 0) i = -i - 2
        paragraphs.getOrNull(i)?.takeIf { it.book == verse.book && it.chapter == verse.chapter }?.let { return it }
        // Before the chapter's first paragraph (or not found): the chapter's first, if it is loaded.
        return paragraphs.getOrNull(i + 1)?.takeIf { it.book == verse.book && it.chapter == verse.chapter }
    }

    private fun card(note: MarginNote, bookName: (Int) -> String) = MarginCard(
        noteId = note.id,
        label = label(note, bookName),
        title = note.title.trim(),
        body = note.body.trim(),
        long = isLong(note.body),
    )

    fun label(note: MarginNote, bookName: (Int) -> String): String {
        val s = VerseId(note.start)
        val e = VerseId(note.end)
        val name = bookName(s.book)
        return if (note.chapterNote) {
            if (e.book == s.book && e.chapter > s.chapter) "$name ${s.chapter}-${e.chapter}" else "$name ${s.chapter}"
        } else when {
            e.value <= s.value -> ReferenceFormatter.format(name, s.chapter, s.verse)
            e.book == s.book && e.chapter == s.chapter ->
                ReferenceFormatter.format(name, s.chapter, s.verse, if (e.isChapterEnd) null else e.verse)
            e.book == s.book -> "$name ${s.chapter}:${s.verse}-${e.chapter}:${if (e.isChapterEnd) "end" else e.verse.toString()}"
            else -> "$name ${s.chapter}:${s.verse} - ${bookName(e.book)} ${e.chapter}:${e.verse}"
        }
    }

    fun isLong(body: String): Boolean = body.length > LONG_CHARS || body.lines().count { it.isNotBlank() } > LONG_LINES

    /** The wide margin's view of one paragraph's [cards]: all of them when [expanded], else the first [MAX_VISIBLE]. */
    fun stack(cards: List<MarginCard>, expanded: Boolean): MarginStack =
        if (expanded || cards.size <= MAX_VISIBLE) MarginStack(cards, 0)
        else MarginStack(cards.take(MAX_VISIBLE), cards.size - MAX_VISIBLE)
}
