package app.word.core.markdown

import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerseShorthandTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, Testament.NT, 1, aliases.toList())

    private val books = listOf(
        book(43, "John", "Jn"),
        book(46, "1 Corinthians", "1 Cor"),
        book(51, "Colossians", "Col"),
    )
    private val parser = ReferenceParser(ReferenceParser.aliasMap(books))
    private val bookNames = books.associate { it.id to it.name }

    private fun expand(text: String, cursor: Int = text.length): EditState? =
        VerseShorthand.tryExpand(text, cursor, parser) { id -> bookNames[id] ?: "Unknown" }

    @Test fun expandsSingleVerseWithTrailingSpace() {
        val input = "We read Colossians 3:1 earlier.\nNow see v5 "
        val result = expand(input)
        val expected = "We read Colossians 3:1 earlier.\nNow see Colossians 3:5 "
        assertEquals(expected, result?.text)
        assertEquals(expected.length, result?.cursor)
    }

    @Test fun expandsVerseRangeWithTrailingSpace() {
        val input = "Colossians 3:1 notes.\nCheck v7-12 "
        val result = expand(input)
        val expected = "Colossians 3:1 notes.\nCheck Colossians 3:7-12 "
        assertEquals(expected, result?.text)
        assertEquals(expected.length, result?.cursor)
    }

    @Test fun expandsWithNewlineDelimiter() {
        val input = "Study John 11:35\nv40\n"
        val result = expand(input)
        val expected = "Study John 11:35\nJohn 11:40\n"
        assertEquals(expected, result?.text)
        assertEquals(expected.length, result?.cursor)
    }

    @Test fun handlesCaseInsensitiveV() {
        val input = "Col 3:1\nV5 "
        val result = expand(input)
        val expected = "Col 3:1\nColossians 3:5 "
        assertEquals(expected, result?.text)
    }

    @Test fun usesClosestPrecedingReference() {
        val input = "First John 3:16.\nLater Colossians 3:1.\nKey text is v5 "
        val result = expand(input)
        val expected = "First John 3:16.\nLater Colossians 3:1.\nKey text is Colossians 3:5 "
        assertEquals(expected, result?.text)
    }

    @Test fun findsPrecedingWikilinkReference() {
        val input = "See [[Colossians 3#1]] for context.\nAlso read v5 "
        val result = expand(input)
        val expected = "See [[Colossians 3#1]] for context.\nAlso read Colossians 3:5 "
        assertEquals(expected, result?.text)
    }

    @Test fun returnsNullWhenNoReferenceAbove() {
        val input = "Just some notes without any scriptures v5 "
        assertNull(expand(input))
    }

    @Test fun doesNotExpandMidWordOrWithoutNumber() {
        val input1 = "Col 3:1 prev5 "
        assertNull(expand(input1))

        val input2 = "Col 3:1 v "
        assertNull(expand(input2))

        val input3 = "Col 3:1 v5" // no space or newline yet
        assertNull(expand(input3))
    }

    @Test fun preservesTextAfterCursorWhenEditingMidDocument() {
        val text = "Colossians 3:1-4 is great.\nSee v5  and reflect on this."
        // Cursor right after the first space of "v5 "
        val cursor = text.indexOf("v5 ") + 3
        val result = expand(text, cursor)
        val expected = "Colossians 3:1-4 is great.\nSee Colossians 3:5  and reflect on this."
        assertEquals(expected, result?.text)
        val expectedCursor = text.indexOf("v5 ") + "Colossians 3:5 ".length
        assertEquals(expectedCursor, result?.cursor)
    }
}
