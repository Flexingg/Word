package app.word.feature.reader

import app.word.core.model.Chapter
import app.word.core.model.Heading
import app.word.core.model.ParaFlags
import app.word.core.model.Token
import app.word.core.model.VerseId

/** One inline piece of a reader line. */
sealed interface Run {
    val verse: VerseId

    data class Number(override val verse: VerseId) : Run
    data class Words(
        override val verse: VerseId,
        val text: String,
        val strongs: String?,
        val supplied: Boolean,
    ) : Run
    data class FootnoteMark(override val verse: VerseId, val marker: String, val note: String) : Run
}

/** A visual line: prose has exactly one; poetry lines carry an indent [level] (1 = flush, 2 = indented, ...). */
data class Line(val level: Int, val runs: List<Run>)

/** A reader list item (chapter title, section heading or a paragraph/stanza). */
sealed interface ReaderItem {
    val key: String
    val book: Int
    val chapter: Int

    data class ChapterHeader(
        override val book: Int,
        override val chapter: Int,
        val bookName: String,
        val isFirstChapter: Boolean,
    ) : ReaderItem {
        override val key get() = "h-$book-$chapter"
    }

    data class HeadingItem(
        override val book: Int,
        override val chapter: Int,
        val index: Int,
        val level: Int,
        val text: String,
        val verse: VerseId,
    ) : ReaderItem {
        override val key get() = "s-$book-$chapter-${verse.verse}-$index"
    }

    data class Paragraph(
        override val book: Int,
        override val chapter: Int,
        val index: Int,
        val poetry: Boolean,
        /** Stanza break (extra space) before this block. */
        val blankBefore: Boolean,
        val lines: List<Line>,
    ) : ReaderItem {
        override val key get() = "p-$book-$chapter-$index"
        val verses: List<VerseId> = lines.flatMap { l -> l.runs.map { it.verse } }.distinct()
        val firstVerse: VerseId get() = verses.first()
    }
}

/** Pure conversion of a [Chapter] into reader items. See tools/pipeline/README.md for flag semantics. */
object ReaderBlocks {

    fun build(chapter: Chapter): List<ReaderItem> {
        val out = ArrayList<ReaderItem>()
        out += ReaderItem.ChapterHeader(
            chapter.book.id, chapter.chapter, chapter.book.name, isFirstChapter = chapter.chapter == 1,
        )
        val b = Builder(chapter.book.id, chapter.chapter, out)
        for (verse in chapter.verses) {
            val headings = chapter.headings[verse.id].orEmpty()
            if (headings.isNotEmpty()) {
                b.flush()
                headings.forEachIndexed { i, h -> b.heading(h, i) }
            }
            val flags = verse.para
            if (flags != 0 || b.isEmpty) b.startLine(flags) // verse start
            b.run(Run.Number(verse.id))
            appendVerse(b, verse, chapter.footnotes[verse.id].orEmpty().sortedBy { it.pos })
        }
        b.flush()
        return out
    }

    private fun appendVerse(
        b: Builder,
        verse: app.word.core.model.Verse,
        notes: List<app.word.core.model.Footnote>,
    ) {
        var off = 0
        var n = 0
        fun emitNotesUpTo(limit: Int) {
            while (n < notes.size && notes[n].pos <= limit) {
                b.run(Run.FootnoteMark(verse.id, notes[n].marker, notes[n].text)); n++
            }
        }
        for (t in verse.tokens) {
            when (t) {
                is Token.Break -> {
                    emitNotesUpTo(off)
                    b.startLine(t.flags)
                    off += 1
                }
                is Token.Text -> {
                    emitNotesUpTo(off)
                    var local = 0
                    while (n < notes.size && notes[n].pos < off + t.text.length) {
                        val cut = (notes[n].pos - off).coerceIn(local, t.text.length)
                        if (cut > local) b.run(Run.Words(verse.id, t.text.substring(local, cut), t.strongs, t.supplied))
                        local = cut
                        b.run(Run.FootnoteMark(verse.id, notes[n].marker, notes[n].text)); n++
                    }
                    if (local < t.text.length) b.run(Run.Words(verse.id, t.text.substring(local), t.strongs, t.supplied))
                    off += t.text.length
                }
            }
        }
        emitNotesUpTo(Int.MAX_VALUE)
    }

    private class Builder(val book: Int, val chapter: Int, val out: MutableList<ReaderItem>) {
        private var poetry = false
        private var blank = false
        private var lines = ArrayList<Line>()
        private var current: ArrayList<Run>? = null
        private var currentLevel = 0
        private var index = 0
        private var lastLevel = 0

        val isEmpty get() = current == null

        fun heading(h: Heading, i: Int) {
            out += ReaderItem.HeadingItem(book, chapter, i, h.level, h.text, h.verseId)
        }

        /** Starts a new line with the given flags (verse start or in-token break). */
        fun startLine(flags: Int) {
            val level = ParaFlags.level(flags)
            val effective = if (flags == 0) lastLevel else level
            val isPoetry = effective > 0
            val newBlock = current == null || !isPoetry || !poetry || ParaFlags.blankBefore(flags)
            if (newBlock) {
                flush()
                poetry = isPoetry
                blank = isPoetry && ParaFlags.blankBefore(flags)
            } else {
                closeLine()
            }
            lastLevel = effective
            currentLevel = effective
            current = ArrayList()
        }

        fun run(r: Run) {
            val c = current ?: ArrayList<Run>().also { current = it }
            c += r
        }

        private fun closeLine() {
            current?.let { if (it.isNotEmpty()) lines += Line(currentLevel, it.toList()) }
            current = null
        }

        fun flush() {
            closeLine()
            if (lines.isNotEmpty()) {
                out += ReaderItem.Paragraph(book, chapter, index++, poetry, blank, lines.toList())
            }
            lines = ArrayList()
            current = null
            poetry = false
            blank = false
        }
    }
}
