package app.word.feature.reader

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.word.core.data.Highlight
import app.word.core.data.NoteAnchor
import app.word.core.model.HighlightColor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import app.word.core.model.chapterAnchor

/** The user's highlights, bookmarks and note anchors, indexed for per-verse lookups while rendering. */
@Immutable
class Annotations(
    highlights: List<Highlight> = emptyList(),
    val bookmarks: Set<Int> = emptySet(),
    anchors: List<NoteAnchor> = emptyList(),
) {
    private val sorted = highlights.sortedBy { it.start }
    private val starts = IntArray(sorted.size) { sorted[it].start }
    private val verseNotes = anchors.filter { it.kind != NoteKind.CHAPTER }
    // A chapter note can cover a run of chapters (Genesis 1-9), so it counts once for each chapter it reaches.
    private val chapterNotes: Map<Int, Int> = HashMap<Int, Int>().also { counts ->
        for (a in anchors) {
            if (a.kind != NoteKind.CHAPTER) continue
            val s = VerseId(a.start)
            val e = VerseId(a.end)
            val last = if (e.book == s.book && e.chapter >= s.chapter) minOf(e.chapter, s.chapter + MAX_RUN - 1) else s.chapter
            for (c in s.chapter..last) counts.merge(chapterAnchor(s.book, c).value, 1, Int::plus)
        }
    }

    fun highlightAt(verse: VerseId): HighlightColor? {
        var i = starts.binarySearch(verse.value)
        if (i < 0) i = -i - 2
        if (i < 0) return null
        val h = sorted[i]
        return if (verse.value in h.start..h.end) h.color else null
    }

    fun hasNote(verse: VerseId): Boolean = verseNotes.any { verse.value in it.start..it.end }

    fun chapterNoteCount(book: Int, chapter: Int): Int = chapterNotes[chapterAnchor(book, chapter).value] ?: 0

    /** Everything a paragraph needs; equal results compare equal so unrelated changes do not re-render it. */
    fun marksFor(verses: List<VerseId>, colorOf: (HighlightColor) -> Color): ParagraphMarks {
        var hl: HashMap<VerseId, Color>? = null
        var bm: HashSet<VerseId>? = null
        var nt: HashSet<VerseId>? = null
        for (v in verses) {
            highlightAt(v)?.let { (hl ?: HashMap<VerseId, Color>().also { m -> hl = m })[v] = colorOf(it) }
            if (v.value in bookmarks) (bm ?: HashSet<VerseId>().also { s -> bm = s }) += v
            if (hasNote(v)) (nt ?: HashSet<VerseId>().also { s -> nt = s }) += v
        }
        return if (hl == null && bm == null && nt == null) ParagraphMarks.NONE
        else ParagraphMarks(hl ?: emptyMap(), bm ?: emptySet(), nt ?: emptySet())
    }

    companion object {
        val EMPTY = Annotations()
        private const val MAX_RUN = 150
    }
}

/** Marks that apply to the verses of one paragraph. */
@Immutable
data class ParagraphMarks(
    val highlights: Map<VerseId, Color>,
    val bookmarks: Set<VerseId>,
    val notes: Set<VerseId>,
) {
    companion object {
        val NONE = ParagraphMarks(emptyMap(), emptySet(), emptySet())
    }
}
