package app.word.core.markdown

import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Test

class RefTextTest {
    private val names = mapOf(1 to "Genesis", 2 to "Exodus", 19 to "Psalms", 43 to "John", 44 to "Acts")
    private val name: (Int) -> String = { names[it] ?: "?" }
    private fun id(b: Int, c: Int, v: Int) = VerseId.of(b, c, v).value
    private val end = VerseId.END_OF_CHAPTER

    @Test fun ordinaryReferencesAreUnchanged() {
        assertEquals("John 11", RefText.label(id(43, 11, 0), null, name))
        assertEquals("John 11", RefText.label(id(43, 11, 0), id(43, 11, 0), name))
        assertEquals("John 11:35", RefText.label(id(43, 11, 35), null, name))
        assertEquals("John 11:35-37", RefText.label(id(43, 11, 35), id(43, 11, 37), name))
        assertEquals("John 11:50-12:3", RefText.label(id(43, 11, 50), id(43, 12, 3), name))
        assertEquals("John 21:25 - Acts 1:3", RefText.label(id(43, 21, 25), id(44, 1, 3), name))
    }

    @Test fun wholeChapterRunsReadAsChapterRanges() {
        assertEquals("Genesis 1-9", RefText.label(id(1, 1, 0), id(1, 9, end), name))
        assertEquals("Psalms 23-25", RefText.label(id(19, 23, 0), id(19, 25, 0), name))
        assertEquals("Genesis 50 - Exodus 2", RefText.label(id(1, 50, 0), id(2, 2, end), name))
    }

    @Test fun aChapterRangeEndingInTheSameChapterIsJustThatChapter() {
        assertEquals("Genesis 3", RefText.label(id(1, 3, 0), id(1, 3, end), name))
    }

    @Test fun wikilinks() {
        assertEquals("[[John 11#35]]", RefText.wikilink(id(43, 11, 35), null, name))
        assertEquals("[[John 11#35]]–[[John 11#37]]", RefText.wikilink(id(43, 11, 35), id(43, 11, 37), name))
        assertEquals("[[John 11]]", RefText.wikilink(id(43, 11, 0), null, name))
        assertEquals("[[Genesis 1]]–[[Genesis 9]]", RefText.wikilink(id(1, 1, 0), id(1, 9, end), name))
        assertEquals("[[Genesis 3]]", RefText.wikilink(id(1, 3, 0), id(1, 3, end), name))
    }
}
