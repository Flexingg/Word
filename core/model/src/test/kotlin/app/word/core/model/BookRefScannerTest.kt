package app.word.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookRefScannerTest {
    @Test
    fun `detects valid scripture citations across formats`() {
        val prose = "As we see in John 3:16 and Rom. 8:28-30, as well as 1 Cor 13, Psalm 23, " +
            "Genesis 1-2, Job 38:4, Isa 53:5, and Mark 1:15 (plus Job 3 in parens)."
        val hits = BookRefScanner.scan(prose)
        val matched = hits.map { prose.substring(it.startOffset, it.endOffset) }
        assertEquals(
            listOf("John 3:16", "Rom. 8:28-30", "1 Cor 13", "Psalm 23", "Genesis 1-2", "Job 38:4", "Isa 53:5", "Mark 1:15", "Job 3"),
            matched,
        )
        assertEquals(VerseId.of(43, 3, 16).value, hits[0].verseStart)
        assertEquals(VerseId.of(43, 3, 16).value, hits[0].verseEnd)
        assertEquals(VerseId.of(45, 8, 28).value, hits[1].verseStart)
        assertEquals(VerseId.of(45, 8, 30).value, hits[1].verseEnd)
        assertEquals(VerseId.of(46, 13, 1).value, hits[2].verseStart)
        assertEquals(VerseId.of(46, 13, VerseId.END_OF_CHAPTER).value, hits[2].verseEnd)
        assertEquals(VerseId.of(1, 1, 1).value, hits[4].verseStart)
        assertEquals(VerseId.of(1, 2, VerseId.END_OF_CHAPTER).value, hits[4].verseEnd)
    }

    @Test
    fun `filters out common English prose false positives and invalid chapters`() {
        val prose = "It is 5:30 in the morning; he 3 times asked at 2 am, am 3:15 maybe, he 1:2, " +
            "held a job 3 years ago, mark 2 items off, Job 3 started poorly, Is 53 maybe, In 3 days, " +
            "and check John 99:1 which does not exist."
        val hits = BookRefScanner.scan(prose)
        assertTrue("Expected no false positives, got: ${hits.map { prose.substring(it.startOffset, it.endOffset) }}", hits.isEmpty())
    }

    @Test
    fun `accepts capitalized dotted two-letter chapter citation and Romans 8`() {
        val prose = "Compare Is. 53 with Romans 8 and Hebrews 11 and Acts 2."
        val hits = BookRefScanner.scan(prose)
        assertEquals(
            listOf("Is. 53", "Romans 8", "Hebrews 11", "Acts 2"),
            hits.map { prose.substring(it.startOffset, it.endOffset) },
        )
    }

    @Test
    fun `BookAnchor formatLabel formats chapter and paragraph spans`() {
        val whole = BookAnchor(bookId = "id", bookTitle = "Confessions", section = 0, sectionTitle = "Book I", start = 0)
        val single = whole.copy(start = 4, end = 4)
        val span = whole.copy(start = 4, end = 7)
        assertEquals("Confessions · Book I", whole.formatLabel())
        assertEquals("Confessions · Book I ¶4", single.formatLabel())
        assertEquals("Confessions · Book I ¶4–7", span.formatLabel())
    }
}
