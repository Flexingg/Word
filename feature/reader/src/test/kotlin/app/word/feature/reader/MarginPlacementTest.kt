package app.word.feature.reader

import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarginPlacementTest {
    private fun id(b: Int, c: Int, v: Int) = VerseId.of(b, c, v).value
    private fun names(b: Int) = if (b == 43) "John" else "Genesis"

    private fun para(book: Int, chapter: Int, index: Int, vararg verses: Int) = ReaderItem.Paragraph(
        book, chapter, index, poetry = false, blankBefore = false,
        lines = listOf(Line(0, verses.map { Run.Number(VerseId.of(book, chapter, it)) })),
    )

    private fun header(book: Int, chapter: Int) = ReaderItem.ChapterHeader(book, chapter, names(book), chapter == 1)

    /** John 3: verses 1-8, 9-15, 16-21, then John 4: 1-6. */
    private val items = listOf(
        header(43, 3), para(43, 3, 0, 1, 2, 3, 4, 5, 6, 7, 8), para(43, 3, 1, 9, 10, 11, 12, 13, 14, 15),
        para(43, 3, 2, 16, 17, 18, 19, 20, 21), header(43, 4), para(43, 4, 0, 1, 2, 3, 4, 5, 6),
    )

    private fun verseNote(idn: String, s: Int, e: Int = s, body: String = "text") =
        MarginNote(idn, "", body, chapterNote = false, start = s, end = e)

    private fun chapterNote(idn: String, s: Int, e: Int = s) =
        MarginNote(idn, "", "chapter thoughts", chapterNote = true, start = s, end = e)

    private fun place(vararg notes: MarginNote) = MarginPlacement.place(items, notes.toList(), ::names)

    @Test fun aVerseNoteLandsOnTheParagraphHoldingItsVerse() {
        val layout = place(verseNote("a", id(43, 3, 12)))
        assertEquals(listOf("a"), layout.cardsFor("p-43-3-1").map { it.noteId })
        assertTrue(layout.cardsFor("p-43-3-0").isEmpty())
    }

    @Test fun aNoteOnTheFirstVerseOfAParagraphLandsOnIt() {
        val layout = place(verseNote("a", id(43, 3, 16)))
        assertEquals(listOf("a"), layout.cardsFor("p-43-3-2").map { it.noteId })
    }

    @Test fun aMultiVerseNoteIsShownOnceAtItsFirstVerseWithTheRangeLabel() {
        val layout = place(verseNote("m", id(43, 3, 7), id(43, 3, 12)))
        assertEquals(listOf("John 3:7-12"), layout.cardsFor("p-43-3-0").map { it.label })
        assertTrue(layout.cardsFor("p-43-3-1").isEmpty())
    }

    @Test fun aNoteRunningIntoTheNextChapterIsShownOnceInTheFirstChapter() {
        val layout = place(verseNote("x", id(43, 3, 20), id(43, 4, 2)))
        assertEquals(listOf("John 3:20-4:2"), layout.cardsFor("p-43-3-2").map { it.label })
        assertTrue(layout.cardsFor("p-43-4-0").isEmpty())
    }

    @Test fun notesOnTheSameParagraphKeepVerseOrderAndStack() {
        val layout = place(verseNote("late", id(43, 3, 14)), verseNote("early", id(43, 3, 10)), verseNote("same-b", id(43, 3, 10)))
        assertEquals(listOf("early", "same-b", "late"), layout.cardsFor("p-43-3-1").map { it.noteId })
    }

    @Test fun aChapterNoteGoesToTheChapterHeader() {
        val layout = place(chapterNote("c", id(43, 4, 0)))
        assertEquals(listOf("John 4"), layout.cardsFor("h-43-4").map { it.label })
        assertTrue(layout.cardsFor("h-43-3").isEmpty())
    }

    @Test fun aChapterRunShowsInEachLoadedChapterItReaches() {
        val layout = place(chapterNote("run", id(43, 3, 0), id(43, 9, VerseId.END_OF_CHAPTER)))
        assertEquals(listOf("John 3-9"), layout.cardsFor("h-43-3").map { it.label })
        assertEquals(1, layout.cardsFor("h-43-4").size)
    }

    @Test fun aNoteInAChapterThatIsNotLoadedIsLeftOut() {
        val layout = place(verseNote("far", id(1, 1, 1)), chapterNote("farc", id(1, 2, 0)))
        assertTrue(layout.isEmpty)
    }

    @Test fun aMissingVerseFallsBackToTheParagraphBeforeIt() {
        val gappy = listOf(header(43, 3), para(43, 3, 0, 1, 2), para(43, 3, 1, 5, 6))
        val layout = MarginPlacement.place(gappy, listOf(verseNote("gap", id(43, 3, 4))), ::names)
        assertEquals(1, layout.cardsFor("p-43-3-0").size)
    }

    @Test fun verseZeroGoesToTheChaptersFirstParagraph() {
        val layout = place(verseNote("zero", id(43, 4, 0)))
        assertEquals(1, layout.cardsFor("p-43-4-0").size)
    }

    @Test fun noNotesMeansAnEmptyLayout() {
        assertTrue(place().isEmpty)
    }

    @Test fun anEditedNoteLeavesTheOtherItemsCardsEqual() {
        val a = place(verseNote("a", id(43, 3, 2)), verseNote("b", id(43, 3, 12)))
        val b = place(verseNote("a", id(43, 3, 2), body = "changed"), verseNote("b", id(43, 3, 12)))
        assertEquals(a.cardsFor("p-43-3-1"), b.cardsFor("p-43-3-1"))
        assertFalse(a.cardsFor("p-43-3-0") == b.cardsFor("p-43-3-0"))
    }

    @Test fun stackShowsTwoThenPlusMore() {
        val cards = (1..5).map { MarginCard("n$it", "John 3:$it", "", "x", long = false) }
        val collapsed = MarginPlacement.stack(cards, expanded = false)
        assertEquals(2, collapsed.shown.size)
        assertEquals(3, collapsed.hidden)
        val open = MarginPlacement.stack(cards, expanded = true)
        assertEquals(5, open.shown.size)
        assertEquals(0, open.hidden)
        assertEquals(0, MarginPlacement.stack(cards.take(2), expanded = false).hidden)
    }

    @Test fun longBodiesStartCollapsed() {
        assertFalse(MarginPlacement.isLong("short note"))
        assertTrue(MarginPlacement.isLong("x".repeat(200)))
        assertTrue(MarginPlacement.isLong("a\nb\nc\nd\ne"))
    }
}
