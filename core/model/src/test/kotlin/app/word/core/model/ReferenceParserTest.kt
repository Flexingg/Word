package app.word.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReferenceParserTest {
    private fun book(id: Int, name: String, abbrev: String, vararg aliases: String) =
        Book(id, abbrev, name, abbrev, if (id <= 39) Testament.OT else Testament.NT, 1, aliases.toList())

    private val books = listOf(
        book(19, "Psalms", "Ps", "Ps", "Psalm", "Psa"),
        book(22, "Song of Solomon", "Song", "Song", "Song of Songs", "SoS"),
        book(43, "John", "John", "John", "Jn", "Jhn"),
        book(45, "Romans", "Rom", "Rom", "Ro"),
        book(46, "1 Corinthians", "1 Cor", "1Cor", "1 Cor", "1Co", "First Corinthians", "I Corinthians"),
        book(62, "1 John", "1 Jn", "1John", "1 Jn", "1Jn"),
        book(50, "Philippians", "Php", "Phil", "Php"),
        book(57, "Philemon", "Phm", "Phlm", "Phm"),
    )
    private val parser = ReferenceParser(ReferenceParser.aliasMap(books))

    @Test fun verse() = assertEquals(BibleRef(43, 3, 16), parser.parse("John 3:16"))
    @Test fun alias() = assertEquals(BibleRef(43, 3, 16), parser.parse("jn 3:16"))
    @Test fun range() = assertEquals(BibleRef(43, 3, 16, 18), parser.parse("jn 3:16-18"))
    @Test fun rangeSpacedAndEnDash() = assertEquals(BibleRef(43, 3, 16, 18), parser.parse("John 3:16 – 18"))
    @Test fun numberedBookChapter() = assertEquals(BibleRef(46, 13), parser.parse("1 Cor 13"))
    @Test fun compact() = assertEquals(BibleRef(46, 13, 4), parser.parse("1co13:4"))
    @Test fun psalm() = assertEquals(BibleRef(19, 23), parser.parse("Ps 23"))
    @Test fun spaceSeparated() = assertEquals(BibleRef(45, 8, 28), parser.parse("rom 8 28"))
    @Test fun multiWordBook() = assertEquals(BibleRef(22, 2, 1), parser.parse("Song of Songs 2:1"))
    @Test fun roman() = assertEquals(BibleRef(46, 13), parser.parse("I Corinthians 13"))
    @Test fun ordinalWord() = assertEquals(BibleRef(62, 1, 9), parser.parse("first john 1:9"))
    @Test fun dots() = assertEquals(BibleRef(46, 13, 1), parser.parse("1 Cor. 13.1"))
    @Test fun bookOnlyIsChapterOne() = assertEquals(BibleRef(43, 1), parser.parse("John"))
    @Test fun uniquePrefixWithChapter() = assertEquals(BibleRef(45, 8), parser.parse("roma 8"))
    @Test fun ambiguousPrefixRejected() = assertNull(parser.parse("phi 2"))
    @Test fun caseAndWhitespace() = assertEquals(BibleRef(43, 3, 16), parser.parse("  JOHN   3 : 16 "))
    @Test fun reversedRangeDropsEnd() = assertEquals(BibleRef(43, 3, 16), parser.parse("john 3:16-10"))
    @Test fun chapterRange() = assertEquals(BibleRef(43, 3, endChapter = 4), parser.parse("john 3-4"))
    @Test fun notAReference() {
        assertNull(parser.parse("love"))
        assertNull(parser.parse("for god so loved"))
        assertNull(parser.parse(""))
        assertNull(parser.parse("3:16"))
        assertNull(parser.parse("G26"))
    }
    @Test fun zeroChapterRejected() = assertNull(parser.parse("john 0"))

    private fun scan(t: String) = parser.findReferences(t).map { (r, ref) -> t.substring(r) to ref }

    @Test fun scanFindsSeveral() {
        val t = "See John 3:16, Jn 3:16-18 and 1 Cor 13 today."
        assertEquals(
            listOf("John 3:16" to BibleRef(43, 3, 16), "Jn 3:16-18" to BibleRef(43, 3, 16, 18), "1 Cor 13" to BibleRef(46, 13)),
            scan(t),
        )
    }
    @Test fun scanRangeIndices() {
        val t = "x John 3:16-18!"
        val (range, ref) = parser.findReferences(t).single()
        assertEquals(2..13, range)
        assertEquals(BibleRef(43, 3, 16, 18), ref)
    }
    @Test fun scanMultiWordBookAndNumberedJohn() {
        assertEquals(listOf("Song of Songs 2:1" to BibleRef(22, 2, 1)), scan("Read Song of Songs 2:1 now"))
        assertEquals(listOf("1 John 3:16" to BibleRef(62, 3, 16)), scan("as in 1 John 3:16"))
    }
    @Test fun scanIgnoresPlainNumbersAndUnknownWords() {
        assertEquals(emptyList<Any>(), scan("I have 3 apples and Tuesday 5 pm, 10:30 meeting"))
        assertEquals(emptyList<Any>(), scan("in 3 days"))
    }
    @Test fun scanHandlesPunctuationAndDots() {
        assertEquals(listOf("(John 3:16" .drop(1) to BibleRef(43, 3, 16)), scan("(John 3:16)"))
        assertEquals(listOf("Jn. 3:16" to BibleRef(43, 3, 16)), scan("Jn. 3:16."))
    }
    @Test fun scanReversedRangeAndZeroSkipped() {
        assertEquals(listOf("John 3:16" to BibleRef(43, 3, 16)), scan("John 3:16-10").map { "John 3:16" to it.second })
        assertEquals(emptyList<Any>(), scan("John 0"))
    }
    @Test fun wikilinks() {
        assertEquals(BibleRef(43, 3, 16), parser.parseWikilink("John 3#16"))
        assertEquals(BibleRef(43, 3, 16, 18), parser.parseWikilink("John 3#16-18"))
        assertEquals(BibleRef(43, 3), parser.parseWikilink("John 3"))
        assertEquals(BibleRef(46, 13, 4), parser.parseWikilink("1 Cor 13#4"))
        assertNull(parser.parseWikilink("G26"))
        assertNull(parser.parseWikilink("My note"))
        assertNull(parser.parseWikilink("John#16"))
    }

    // ----- ranges across chapters ("Genesis 1-9") ----------------------------------------------------------------

    @Test fun chapterRangeSpelledSeveralWays() {
        val expected = BibleRef(19, 23, endChapter = 25)
        assertEquals(expected, parser.parse("Psalm 23-25"))
        assertEquals(expected, parser.parse("ps 23 - 25"))
        assertEquals(expected, parser.parse("Psalms 23\u201325"))
        assertEquals(expected, parser.parse("Psalm 23\u201425"))
    }
    @Test fun reversedOrEqualChapterRangeKeepsFirstChapter() {
        assertEquals(BibleRef(19, 25), parser.parse("Psalm 25-23"))
        assertEquals(BibleRef(19, 23), parser.parse("Psalm 23-23"))
    }
    @Test fun verseRangeAcrossChapters() {
        assertEquals(BibleRef(43, 3, 16, 2, endChapter = 4), parser.parse("John 3:16-4:2"))
        assertEquals(BibleRef(43, 3, 16, 2, endChapter = 4), parser.parse("jn 3:16 \u2013 4:2"))
    }
    @Test fun crossChapterWithBackwardsChapterFallsBackToSameChapter() {
        assertEquals(BibleRef(43, 3, 16), parser.parse("John 3:16-2:5"))
    }
    @Test fun rangeIds() {
        val r = parser.parse("Psalm 23-25")!!
        assertEquals(VerseId.of(19, 23, 1), r.startId)
        assertEquals(VerseId.of(19, 25, VerseId.END_OF_CHAPTER), r.endId)
        assertEquals(3, r.chapterCount)
        assertEquals(true, r.spansChapters)
        val v = parser.parse("John 3:16-4:2")!!
        assertEquals(VerseId.of(43, 3, 16), v.startId)
        assertEquals(VerseId.of(43, 4, 2), v.endId)
        assertEquals(VerseId.of(43, 3, 18), parser.parse("John 3:16-18")!!.endId)
        assertNull(parser.parse("John 3:16")!!.endId)
        assertNull(parser.parse("John 3")!!.endId)
        assertEquals(1, parser.parse("John 3")!!.chapterCount)
    }
    @Test fun scanFindsChapterRangesAndCrossChapterVerses() {
        val t = "Read Psalm 23-25, then John 3:16-4:2 and 1 Cor 13 for tonight."
        assertEquals(
            listOf(
                "Psalm 23-25" to BibleRef(19, 23, endChapter = 25),
                "John 3:16-4:2" to BibleRef(43, 3, 16, 2, endChapter = 4),
                "1 Cor 13" to BibleRef(46, 13),
            ),
            scan(t),
        )
    }
    @Test fun scanDoesNotSwallowAFollowingNumberAsARange() {
        // A plain "Psalm 23" followed by a separate number must stay a single chapter.
        assertEquals(listOf("Psalm 23" to BibleRef(19, 23)), scan("Psalm 23 and 25 sheep"))
        assertEquals(listOf("John 3:16-18" to BibleRef(43, 3, 16, 18)), scan("John 3:16-18"))
    }
    @Test fun scanReversedChapterRangeKeepsFirstChapter() {
        assertEquals(listOf("Psalm 25" to BibleRef(19, 25)), scan("Psalm 25-23"))
    }
    @Test fun wikilinkOfChapterRange() {
        assertEquals(BibleRef(19, 23, endChapter = 25), parser.parseWikilink("Psalm 23-25"))
    }
}
