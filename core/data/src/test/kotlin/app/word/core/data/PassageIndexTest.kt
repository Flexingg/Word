package app.word.core.data

import app.word.core.model.Book
import app.word.core.model.NoteKind
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassageIndexTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, if (id <= 39) Testament.OT else Testament.NT, 1, aliases.toList())

    private val parser = ReferenceParser(
        ReferenceParser.aliasMap(listOf(book(1, "Genesis", "Gen"), book(19, "Psalms", "Psalm", "Ps"), book(43, "John", "Jn"), book(44, "Acts"))),
    )

    private fun id(b: Int, c: Int, v: Int) = VerseId.of(b, c, v).value

    private fun note(
        id: String,
        kind: NoteKind = NoteKind.FREE,
        title: String = "",
        body: String = "",
        s: Int? = null,
        e: Int? = s,
        updated: Long = 1,
    ) = Note(id, kind, title, body, s, e, emptyList(), 1, updated)

    private fun index(vararg notes: Note) = PassageIndex.build(notes.toList(), parser)

    @Test fun aChapterNoteOnGenesisOneToNineReachesNineChapters() {
        val idx = index(note("g", NoteKind.CHAPTER, "Creation to Noah", s = id(1, 1, 0), e = id(1, 9, VerseId.END_OF_CHAPTER)))
        assertEquals((1..9).toSet(), idx.chaptersWithNotes(1))
        for (c in 1..9) assertEquals("chapter $c", listOf("g"), idx.notesIn(1, c).map { it.id })
        assertTrue(idx.notesIn(1, 3).single().anchored)
        assertTrue(idx.notesIn(1, 10).isEmpty())
        assertEquals(1, idx.countIn(1)) // one note, however many chapters it reaches
    }

    @Test fun aVerseNoteReachesItsChapterOnly() {
        val idx = index(note("v", NoteKind.VERSE, s = id(43, 3, 16)))
        assertEquals(setOf(3), idx.chaptersWithNotes(43))
        assertTrue(idx.notesIn(43, 4).isEmpty())
        assertEquals(0, idx.countIn(1))
    }

    @Test fun aVerseRangeRunningIntoTheNextChapterReachesBoth() {
        val idx = index(note("v", NoteKind.VERSE, s = id(43, 3, 16), e = id(43, 4, 2)))
        assertEquals(setOf(3, 4), idx.chaptersWithNotes(43))
    }

    @Test fun textMentionsReachTheirChaptersWithoutBeingAnchored() {
        val idx = index(note("f", body = "Prayer list. Read Psalm 23-25 and [[John 3#16]]; also John 3:16-4:2."))
        assertEquals(setOf(23, 24, 25), idx.chaptersWithNotes(19))
        assertEquals(setOf(3, 4), idx.chaptersWithNotes(43))
        assertFalse(idx.notesIn(19, 24).single().anchored)
    }

    @Test fun theTitleCountsToo() {
        val idx = index(note("t", title = "Study of Genesis 1-3"))
        assertEquals(setOf(1, 2, 3), idx.chaptersWithNotes(1))
    }

    @Test fun ownPassageWinsOverAMentionOfTheSameChapter() {
        val idx = index(note("v", NoteKind.VERSE, body = "This is John 3 again", s = id(43, 3, 16)))
        val n = idx.notesIn(43, 3).single()
        assertTrue(n.anchored)
        assertEquals(id(43, 3, 16), n.anchorStart)
    }

    @Test fun anchoredNotesComeFirstThenNewestFirst() {
        val idx = index(
            note("old-mention", body = "John 3", updated = 10),
            note("new-mention", body = "John 3", updated = 30),
            note("mine", NoteKind.CHAPTER, s = id(43, 3, 0), updated = 5),
        )
        assertEquals(listOf("mine", "new-mention", "old-mention"), idx.notesIn(43, 3).map { it.id })
    }

    @Test fun notesOfABookAreGroupedByChapterInOrder() {
        val idx = index(
            note("a", body = "John 5"),
            note("b", NoteKind.CHAPTER, s = id(43, 1, 0)),
            note("c", body = "John 5 and John 1"),
        )
        val grouped = idx.notesIn(43)
        assertEquals(listOf(1, 5), grouped.map { it.chapter })
        assertEquals(setOf("b", "c"), grouped[0].notes.map { it.id }.toSet())
        assertEquals(3, idx.countIn(43))
    }

    @Test fun dailyAndPlanNotesReachOnlyWhatTheirTextMentions() {
        val idx = index(
            // A date or plan note is never attached to a passage, even if it carries stray anchor ids.
            note("d", NoteKind.DAY, body = "Read Acts 2 today", s = id(43, 3, 16)),
            note("p", NoteKind.PLAN, title = "Day 5"),
        )
        assertEquals(setOf(2), idx.chaptersWithNotes(44))
        assertTrue(idx.chaptersWithNotes(43).isEmpty())
        assertFalse(idx.notesIn(44, 2).single().anchored)
    }

    @Test fun aRangeAcrossBooksKeepsItsTwoEnds() {
        val idx = index(note("x", NoteKind.VERSE, s = id(43, 21, 25), e = id(44, 1, 3)))
        assertEquals(setOf(21), idx.chaptersWithNotes(43))
        assertEquals(setOf(1), idx.chaptersWithNotes(44))
    }

    @Test fun absurdRangesAreCapped() {
        val idx = index(note("big", body = "Psalm 1-999"))
        assertTrue(idx.chaptersWithNotes(19).size <= 150)
    }

    @Test fun notesWithNoPassageAreNotIndexed() {
        val idx = index(note("n", body = "Buy bread. 3 apples."), note("m", NoteKind.FREE, title = "Ideas"))
        assertEquals(PassageIndex.EMPTY.chaptersWithNotes(1), idx.chaptersWithNotes(1))
        assertTrue(idx.chaptersWithNotes(43).isEmpty())
    }

    @Test fun snippetSkipsMarkdownMarkers() {
        assertEquals("Grief and hope", PassageIndex.snippet(note("s", body = "\n## Grief and hope\nmore")))
        assertEquals("Quoted line", PassageIndex.snippet(note("s", body = "> Quoted line")))
        assertEquals("", PassageIndex.snippet(note("s", body = "   \n\n")))
        val long = PassageIndex.snippet(note("s", body = "x".repeat(300)))
        assertEquals(120, long.length)
        assertTrue(long.endsWith("…"))
    }
}
