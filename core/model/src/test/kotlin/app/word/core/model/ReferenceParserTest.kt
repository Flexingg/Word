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
    @Test fun chapterRangeKeepsChapter() = assertEquals(BibleRef(43, 3), parser.parse("john 3-4"))
    @Test fun notAReference() {
        assertNull(parser.parse("love"))
        assertNull(parser.parse("for god so loved"))
        assertNull(parser.parse(""))
        assertNull(parser.parse("3:16"))
        assertNull(parser.parse("G26"))
    }
    @Test fun zeroChapterRejected() = assertNull(parser.parse("john 0"))
}
