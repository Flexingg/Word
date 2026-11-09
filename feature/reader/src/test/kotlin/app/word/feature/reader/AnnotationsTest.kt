package app.word.feature.reader

import app.word.core.data.NoteAnchor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationsTest {
    private fun id(b: Int, c: Int, v: Int) = VerseId.of(b, c, v).value

    @Test fun aChapterNoteOnOneChapterCountsThere() {
        val a = Annotations(anchors = listOf(NoteAnchor("n", NoteKind.CHAPTER, id(43, 3, 0), id(43, 3, 0))))
        assertEquals(1, a.chapterNoteCount(43, 3))
        assertEquals(0, a.chapterNoteCount(43, 4))
    }

    @Test fun aChapterNoteOnGenesisOneToNineCountsInEachOfThoseChapters() {
        val a = Annotations(anchors = listOf(NoteAnchor("g", NoteKind.CHAPTER, id(1, 1, 0), id(1, 9, VerseId.END_OF_CHAPTER))))
        for (c in 1..9) assertEquals("chapter $c", 1, a.chapterNoteCount(1, c))
        assertEquals(0, a.chapterNoteCount(1, 10))
        assertEquals(0, a.chapterNoteCount(2, 1))
    }

    @Test fun severalNotesAddUpPerChapter() {
        val a = Annotations(
            anchors = listOf(
                NoteAnchor("a", NoteKind.CHAPTER, id(1, 1, 0), id(1, 3, VerseId.END_OF_CHAPTER)),
                NoteAnchor("b", NoteKind.CHAPTER, id(1, 2, 0), id(1, 2, 0)),
            ),
        )
        assertEquals(1, a.chapterNoteCount(1, 1))
        assertEquals(2, a.chapterNoteCount(1, 2))
        assertEquals(1, a.chapterNoteCount(1, 3))
    }

    @Test fun versesInsideAVerseNoteRangeAreMarkedAcrossChapters() {
        val a = Annotations(anchors = listOf(NoteAnchor("v", NoteKind.VERSE, id(43, 3, 16), id(43, 4, 2))))
        assertTrue(a.hasNote(VerseId.of(43, 3, 20)))
        assertTrue(a.hasNote(VerseId.of(43, 4, 1)))
        assertFalse(a.hasNote(VerseId.of(43, 4, 3)))
        assertFalse(a.hasNote(VerseId.of(43, 3, 15)))
    }

    @Test fun aChapterRunDoesNotMarkIndividualVerses() {
        val a = Annotations(anchors = listOf(NoteAnchor("g", NoteKind.CHAPTER, id(1, 1, 0), id(1, 9, VerseId.END_OF_CHAPTER))))
        assertFalse(a.hasNote(VerseId.of(1, 3, 3)))
    }
}
