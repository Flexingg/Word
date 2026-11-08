package app.word.core.data

import app.word.core.database.dao.LexiconHead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LexiconMatcherTest {
    private val agape = LexiconHead("G26", "ἀγάπη", "agapē")
    private val agapao = LexiconHead("G25", "ἀγαπάω", "agapaō")
    private val checed = LexiconHead("H2617", "חֶסֶד", "cheçed")
    private val chesed = LexiconHead("H2618", "חֶסֶד", "chesed")

    @Test fun diacriticsFolding() {
        assertEquals("agape", LexiconMatcher.fold("agapē"))
        assertEquals("chesed", LexiconMatcher.fold("cheçed"))
        assertEquals("chesed", LexiconMatcher.fold("chesed"))
        assertEquals("αγαπη", LexiconMatcher.fold("ἀγάπη"))
        assertEquals("shalom", LexiconMatcher.fold("  Shālôm  "))
    }

    @Test fun agapeMatchesAgapeWithDiacritic() {
        val heads = listOf(agape, agapao)
        val hits = LexiconMatcher.rank(heads, "agape")
        assertEquals(1, hits.size)
        assertEquals("G26", hits[0].strongs)
        assertEquals("agapē", hits[0].translit)
    }

    @Test fun chesedMatchesVariants() {
        val heads = listOf(checed, chesed)
        val hitsPlain = LexiconMatcher.rank(heads, "chesed")
        assertEquals(listOf("H2617", "H2618"), hitsPlain.map { it.strongs })

        val hitsCedilla = LexiconMatcher.rank(heads, "cheçed")
        assertEquals(listOf("H2617", "H2618"), hitsCedilla.map { it.strongs })
    }

    @Test fun rankingOrderExactBeforePrefixBeforeSubstring() {
        val exact = LexiconHead("G1", "lemma1", "logos")
        val prefix = LexiconHead("G2", "lemma2", "logosthing")
        val substr = LexiconHead("G3", "lemma3", "theologos")
        val heads = listOf(substr, prefix, exact)

        val hits = LexiconMatcher.rank(heads, "logos")
        assertEquals(listOf("G1", "G2", "G3"), hits.map { it.strongs })
    }

    @Test fun tiesBrokenByShorterTranslitThenStrongs() {
        val longTranslit = LexiconHead("G30", "lemma30", "testLonger")
        val shortB = LexiconHead("G20", "lemma20", "testShort")
        val shortA = LexiconHead("G10", "lemma10", "testShort")
        val heads = listOf(longTranslit, shortB, shortA)

        val hits = LexiconMatcher.rank(heads, "test")
        assertEquals(listOf("G10", "G20", "G30"), hits.map { it.strongs })
    }

    @Test fun shortQueryReturnsEmpty() {
        val heads = listOf(agape, checed)
        assertTrue(LexiconMatcher.rank(heads, "").isEmpty())
        assertTrue(LexiconMatcher.rank(heads, "a").isEmpty())
        assertTrue(LexiconMatcher.rank(heads, "  ").isEmpty())
        assertTrue(LexiconMatcher.rank(heads, " ē ").isEmpty())
    }

    @Test fun matchesLemma() {
        val heads = listOf(agape)
        val hits = LexiconMatcher.rank(heads, "αγαπη")
        assertEquals(listOf("G26"), hits.map { it.strongs })
    }
}
