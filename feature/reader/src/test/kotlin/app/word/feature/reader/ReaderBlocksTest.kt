package app.word.feature.reader

import app.word.core.model.Book
import app.word.core.model.Chapter
import app.word.core.model.Footnote
import app.word.core.model.Heading
import app.word.core.model.TokenParser
import app.word.core.model.Testament
import app.word.core.model.Verse
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderBlocksTest {
    private val book = Book(19, "Ps", "Psalms", "Ps", Testament.OT, 150, emptyList())

    private fun verse(n: Int, tokensJson: String, para: Int): Verse {
        val tokens = TokenParser.parse(tokensJson)
        return Verse(VerseId.of(19, 23, n), TokenParser.plainText(tokens), tokens, para)
    }

    private fun chapter(
        verses: List<Verse>,
        headings: List<Heading> = emptyList(),
        notes: List<Footnote> = emptyList(),
    ) = Chapter(book, 23, verses, headings.groupBy { it.verseId }, notes.groupBy { it.verseId })

    private fun ReaderItem.Paragraph.text() = lines.joinToString("|") { l ->
        l.runs.filterIsInstance<Run.Words>().joinToString("") { it.text }
    }

    @Test fun proseParagraphsAndContinuation() {
        val items = ReaderBlocks.build(
            chapter(
                listOf(
                    verse(1, """["In the beginning"]""", 8),
                    verse(2, """[" and then"]""", 0),
                    verse(3, """["New paragraph"]""", 8),
                ),
            ),
        )
        assertTrue(items[0] is ReaderItem.ChapterHeader)
        val paras = items.filterIsInstance<ReaderItem.Paragraph>()
        assertEquals(2, paras.size)
        assertFalse(paras[0].poetry)
        assertEquals(listOf(1, 2), paras[0].verses.map { it.verse })
        assertEquals("In the beginning and then", paras[0].text())
        assertEquals(1, paras[0].lines.size)
    }

    @Test fun poetryLinesStanzasAndBreakMarkers() {
        val items = ReaderBlocks.build(
            chapter(
                listOf(
                    verse(1, """[["The LORD","H1"],[" is my shepherd;","H2"],[2],["I shall not want.","H3"]]""", 17),
                    verse(2, """["He makes me lie down"]""", 1),
                    verse(3, """["He restores my soul"]""", 17),
                ),
            ),
        )
        val paras = items.filterIsInstance<ReaderItem.Paragraph>()
        assertEquals(2, paras.size)
        assertTrue(paras.all { it.poetry })
        assertTrue(paras[0].blankBefore)
        assertEquals(listOf(1, 2, 1), paras[0].lines.map { it.level })
        assertEquals("The LORD is my shepherd;|I shall not want.|He makes me lie down", paras[0].text())
        assertEquals("He restores my soul", paras[1].text())
    }

    @Test fun headingSplitsParagraphAndOrdersBeforeVerse() {
        val items = ReaderBlocks.build(
            chapter(
                listOf(verse(1, """["A"]""", 8), verse(2, """["B"]""", 0)),
                headings = listOf(Heading(1, VerseId.of(19, 23, 2), 2, "Section")),
            ),
        )
        assertEquals(
            listOf("ChapterHeader", "Paragraph", "HeadingItem", "Paragraph"),
            items.map { it::class.simpleName },
        )
        assertEquals(listOf(2), (items[3] as ReaderItem.Paragraph).verses.map { it.verse })
    }

    @Test fun footnoteMarkersSplitTokens() {
        val v = verse(1, """["In the beginning God created"]""", 8)
        val pos = "In the beginning".length
        val items = ReaderBlocks.build(
            chapter(listOf(v), notes = listOf(Footnote(1, v.id, "a", pos, "Or first"))),
        )
        val runs = (items[1] as ReaderItem.Paragraph).lines.single().runs
        assertEquals(
            listOf("Number", "Words", "FootnoteMark", "Words"),
            runs.map { it::class.simpleName },
        )
        assertEquals("In the beginning", (runs[1] as Run.Words).text)
        assertEquals(" God created", (runs[3] as Run.Words).text)
    }

    @Test fun footnoteAtVerseEndGoesLast() {
        val v = verse(1, """["Done."]""", 8)
        val items = ReaderBlocks.build(
            chapter(listOf(v), notes = listOf(Footnote(1, v.id, "a", v.text.length, "x"))),
        )
        val runs = (items[1] as ReaderItem.Paragraph).lines.single().runs
        assertTrue(runs.last() is Run.FootnoteMark)
    }
}
