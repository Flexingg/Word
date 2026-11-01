package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VerseInsertTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, Testament.NT, 1, aliases.toList())
    private val parser = ReferenceParser(ReferenceParser.aliasMap(listOf(book(43, "John", "Jn"), book(46, "1 Corinthians", "1 Cor"))))

    private fun at(text: String, cursor: Int = text.length) = VerseInsert.typedReferenceAt(text, cursor, parser)

    @Test fun findsAReferenceRightBeforeTheCursor() {
        assertEquals(BibleRef(43, 3, 16, null), at("John 3:16")?.ref)
        assertEquals(BibleRef(43, 3, 16, 18), at("see Jn 3:16-18")?.ref)
        assertEquals(BibleRef(46, 13, 4, null), at("1 Cor 13:4")?.ref)
        assertEquals(BibleRef(43, 3, 16, null), at("[[John 3#16]]")?.ref)
        assertEquals(BibleRef(43, 3, 16, null), at("[[John 3#16|the verse]]")?.ref)
    }

    @Test fun toleratesTrailingSpacesAndPunctuation() {
        assertEquals(BibleRef(43, 3, 16, null), at("John 3:16 ")?.ref)
        assertEquals(BibleRef(43, 3, 16, null), at("as in John 3:16.")?.ref)
        assertEquals(BibleRef(43, 3, 16, null), at("(John 3:16)")?.ref)
    }

    @Test fun ignoresWhatIsNotAVerseReferenceAtTheCursor() {
        assertNull(at("John 3"))            // whole chapter: no verse text to paste
        assertNull(at("John"))
        assertNull(at("John 3:16 is great")) // the reference is not at the cursor
        assertNull(at("hello"))
        assertNull(at("> John 3:16"))        // already inside a quote
    }

    @Test fun usesOnlyTheLineTheCursorIsOn() {
        val text = "first line\nJohn 3:16\nlast"
        val cursor = text.indexOf('\n', 11)
        assertEquals(BibleRef(43, 3, 16, null), at(text, cursor)?.ref)
        assertNull(at(text, 5))
    }

    @Test fun hidesOnceTheVerseIsPasted() {
        assertNull(at("John 3:16\n> For God so loved", 9))
        assertNotNull(at("John 3:16\nmore text", 9))
    }

    @Test fun wholeLineMeansNothingElseOnIt() {
        assertTrue(at("John 3:16")!!.wholeLine)
        assertTrue(at("  John 3:16 ")!!.wholeLine)
        assertTrue(at("[[John 3#16]]")!!.wholeLine)
        assertFalse(at("As in John 3:16")!!.wholeLine)
        assertFalse(at("John 3:16 and more", 9)!!.wholeLine)
    }

    @Test fun quoteFormatting() {
        assertEquals("> For God so loved", VerseInsert.quote("For God so loved"))
        assertEquals("> a b — [[John 3#16]]", VerseInsert.quote("a\nb ", "[[John 3#16]]"))
    }

    @Test fun insertsBelowTheLineAndLeavesTheRestAlone() {
        val text = "intro\nJohn 3:16\noutro"
        val typed = at(text, text.indexOf('\n', 6))!!
        val r = VerseInsert.insertBelow(text, typed, "> v")
        assertEquals("intro\nJohn 3:16\n> v\noutro", r.text)
        assertEquals("intro\nJohn 3:16\n> v".length, r.cursor)
    }

    @Test fun insertingAtTheEndStartsAFreshLine() {
        val text = "John 3:16"
        val r = VerseInsert.insertBelow(text, at(text)!!, "> v")
        assertEquals("John 3:16\n> v\n", r.text)
        assertEquals(r.text.length, r.cursor)
    }

    @Test fun insertAtCursorStartsALineWhenNeeded() {
        assertEquals("a\n> v\n", VerseInsert.insertAtCursor(EditState("a", 1, 1), "> v").text)
        assertEquals("a\n> v\nb", VerseInsert.insertAtCursor(EditState("a\nb", 2, 2), "> v").text)
        assertEquals("> v\n", VerseInsert.insertAtCursor(EditState("", 0, 0), "> v").text)
    }
}
