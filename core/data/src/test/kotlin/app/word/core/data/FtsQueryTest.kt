package app.word.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FtsQueryTest {
    @Test fun normalizesPunctuationLikePipeline() {
        assertEquals("God s love", FtsQuery.normalize("God’s love"))
        assertEquals("a b c", FtsQuery.normalize("a_b-c"))
    }

    @Test fun prefixOnLastTermOnly() {
        assertEquals("shepherd lov*", FtsQuery.build("Shepherd lov"))
        assertEquals("shepherd love", FtsQuery.build("Shepherd love", prefixLast = false))
    }

    @Test fun phraseQueries() {
        assertEquals("\"so loved\" world*", FtsQuery.build("\"So loved\" world"))
        assertEquals("\"so loved\"", FtsQuery.build("\"so loved\""))
    }

    @Test fun nothingSearchable() {
        assertEquals(null, FtsQuery.build("  ?!  "))
        assertEquals(null, FtsQuery.build(""))
    }

    @Test fun operatorsAreNeutralised() {
        assertEquals("love or hate*", FtsQuery.build("love OR hate"))
        assertEquals("a*", FtsQuery.build("-a"))
    }

    @Test fun offsetsToCharRanges() {
        val text = "For God so loved the world"
        // col 0, term 0, byte 7 size 5 ("loved" starts at char 11?) compute actual:
        val start = text.indexOf("loved")
        val r = FtsQuery.matchRanges(text, "0 0 $start 5")
        assertEquals(listOf(start until start + 5), r)
    }

    @Test fun offsetsAccountForMultiByteChars() {
        val text = "He said “love” now love"
        // normalised: quotes become spaces (1 byte each) -> bytes equal chars here, but the original text has
        // 3-byte quotes only in the *source*; FTS offsets are over the normalised (ASCII) text.
        val r = FtsQuery.matchRanges(text, "0 0 9 4 0 0 19 4")
        assertEquals(listOf("love", "love"), r.map { text.substring(it) })
    }

    @Test fun nonAsciiLetters() {
        val text = "Café love"
        // é is 2 bytes in the FTS text, so "love" starts at byte 6 (char 5).
        val r = FtsQuery.matchRanges(text, "0 0 6 4")
        assertEquals(listOf("love"), r.map { text.substring(it) })
    }
}
