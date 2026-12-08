package app.word.core.model.catechism

import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatechismTextTest {
    private fun book(id: Int, name: String, abbrev: String, vararg aliases: String) =
        Book(id, abbrev, name, abbrev, if (id <= 39) Testament.OT else Testament.NT, 1, aliases.toList())

    private val parser = ReferenceParser(
        ReferenceParser.aliasMap(
            listOf(
                book(19, "Psalms", "Ps", "Ps", "Psalm"), book(45, "Romans", "Rom", "Rom"),
                book(46, "1 Corinthians", "1 Cor", "1Cor", "1 Cor"), book(55, "2 Timothy", "2 Tim", "2Tim", "2 Tim"),
                book(49, "Ephesians", "Eph", "Eph"), book(62, "1 John", "1 Jn", "1John", "1 Jn"),
            ),
        ),
    )
    private val answer = "Man's chief end is to **glorify God** (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26)."

    @Test fun frontLine() = assertEquals("Q1. What is the chief end of man?", CatechismText.front(1, " What is the chief end of man? "))

    @Test fun plainStripsMarkdown() {
        assertEquals("Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).", CatechismText.plain(answer))
        assertEquals("one two Rom 3:23 link", CatechismText.plain("- one\n- two\n[[Rom 3#23]] [link](http://x)"))
    }

    @Test fun detectsReferencesInAnAnswer() {
        val refs = CatechismText.references(answer, parser)
        assertEquals(listOf("1 Cor 10:31", "Ps 73:25–26"), refs.map { CatechismText.plain(answer).substring(it.range) })
        assertEquals(46, refs[0].ref.book); assertEquals(10, refs[0].ref.chapter); assertEquals(31, refs[0].ref.verseStart)
        assertEquals(19, refs[1].ref.book); assertEquals(25, refs[1].ref.verseStart); assertEquals(26, refs[1].ref.verseEnd)
    }

    @Test fun detectsSeveralReferencesSeparatedBySemicolon() {
        val refs = CatechismText.references("Scripture (2 Tim 3:16; Eph 2:20), rule.", parser)
        assertEquals(2, refs.size)
        assertEquals(55, refs[0].ref.book); assertEquals(49, refs[1].ref.book)
    }

    @Test fun referencesStayVisibleAtEveryStage() {
        val text = CatechismText.plain(answer)
        for (stage in 0..4) {
            val parts = CatechismText.cloze(answer, stage, "card-1", parser)
            assertEquals(text, parts.joinToString("") { it.text })
            val shown = parts.filter { !it.hidden }.joinToString("") { it.text }
            assertTrue("stage $stage", shown.contains("1 Cor 10:31") && shown.contains("Ps 73:25–26"))
        }
    }

    @Test fun stagesStillHideWordsOutsideReferences() {
        assertTrue(CatechismText.cloze(answer, 0, "c", parser).none { it.hidden })
        val full = CatechismText.cloze(answer, 4, "c", parser)
        val words = full.filter { it.text.first().isLetterOrDigit() }
        assertTrue(words.count { it.hidden } >= 12)
        assertFalse(words.any { it.text == "Cor" && it.hidden })
        // Without a parser nothing is protected.
        assertTrue(CatechismText.cloze(answer, 4, "c", null).filter { it.text.first().isLetterOrDigit() }.all { it.hidden })
    }

    @Test fun sameSeedGivesTheSameBlanks() {
        assertEquals(CatechismText.cloze(answer, 2, "x", parser), CatechismText.cloze(answer, 2, "x", parser))
    }
}
