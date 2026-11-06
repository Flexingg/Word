package app.word.core.data

import app.word.core.model.HighlightColor
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMarksTest {
    private val john316 = MarkCandidate(
        kind = MarkKind.HIGHLIGHT,
        verseStart = VerseId(43003016),
        verseEnd = VerseId(43003016),
        color = HighlightColor.YELLOW,
        label = null,
        text = "For God so loved the world, that He gave His only begotten Son.",
    )

    private val rom828 = MarkCandidate(
        kind = MarkKind.BOOKMARK,
        verseStart = VerseId(45008028),
        verseEnd = VerseId(45008028),
        color = null,
        label = "God's Providence",
        text = "And we know that God causes all things to work together for good.",
    )

    private val gen11 = MarkCandidate(
        kind = MarkKind.BOOKMARK,
        verseStart = VerseId(1001001),
        verseEnd = VerseId(1001001),
        color = null,
        label = "Creation",
        text = "In the beginning God created the heavens and the earth.",
    )

    @Test fun matchesSubstringInVerseTextCaseInsensitive() {
        val marks = listOf(john316, rom828)
        val hits = UserRepository.filterMarks(marks, "loved")
        assertEquals(1, hits.size)
        assertEquals(MarkKind.HIGHLIGHT, hits[0].kind)
        assertEquals(VerseId(43003016), hits[0].verseStart)
        assertEquals(listOf("loved"), hits[0].matches.map { hits[0].text.substring(it) })
    }

    @Test fun matchesBookmarkLabel() {
        val marks = listOf(john316, rom828)
        val hits = UserRepository.filterMarks(marks, "providence")
        assertEquals(1, hits.size)
        assertEquals(MarkKind.BOOKMARK, hits[0].kind)
        assertEquals("God's Providence", hits[0].label)
        // Query "providence" matches label, but is not present in verse text -> matches is empty
        assertTrue(hits[0].matches.isEmpty())
    }

    @Test fun returnsAllMatchesInText() {
        val candidate = MarkCandidate(
            kind = MarkKind.HIGHLIGHT,
            verseStart = VerseId(43003016),
            text = "God loves, for God is love",
        )
        val hits = UserRepository.filterMarks(listOf(candidate), "god")
        assertEquals(1, hits.size)
        assertEquals(2, hits[0].matches.size)
        assertEquals(listOf("God", "God"), hits[0].matches.map { hits[0].text.substring(it) })
    }

    @Test fun respectsBookScope() {
        val marks = listOf(gen11, john316, rom828)
        // OT only (books 1..39)
        val otHits = UserRepository.filterMarks(marks, "God", minBook = 1, maxBook = 39)
        assertEquals(listOf(VerseId(1001001)), otHits.map { it.verseStart })

        // NT only (books 40..66)
        val ntHits = UserRepository.filterMarks(marks, "God", minBook = 40, maxBook = 66)
        assertEquals(listOf(VerseId(43003016), VerseId(45008028)), ntHits.map { it.verseStart })
    }

    @Test fun capsResultsAtLimit() {
        val marks = (1..150).map { i ->
            MarkCandidate(
                kind = MarkKind.HIGHLIGHT,
                verseStart = VerseId(43001000 + i),
                text = "Verse $i with target keyword",
            )
        }
        val hits = UserRepository.filterMarks(marks, "target", limit = 100)
        assertEquals(100, hits.size)
    }

    @Test fun blankQueryReturnsEmpty() {
        val marks = listOf(john316, rom828)
        assertTrue(UserRepository.filterMarks(marks, "").isEmpty())
        assertTrue(UserRepository.filterMarks(marks, "   ").isEmpty())
    }

    @Test fun topLevelFilterMarksFunctionMatches() {
        val hits = filterMarks(listOf(john316), "loved")
        assertEquals(1, hits.size)
    }
}
