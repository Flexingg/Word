package app.word.core.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VerseTimingsTest {
    private val starts = intArrayOf(1000, 5000, 9000, 20000)

    @Test fun verseAtFindsContainingVerse() {
        assertNull(VerseTimings.verseAt(starts, 0))
        assertNull(VerseTimings.verseAt(starts, 999))
        assertEquals(1, VerseTimings.verseAt(starts, 1000))
        assertEquals(1, VerseTimings.verseAt(starts, 4999))
        assertEquals(2, VerseTimings.verseAt(starts, 5000))
        assertEquals(3, VerseTimings.verseAt(starts, 19_999))
        assertEquals(4, VerseTimings.verseAt(starts, 20_000))
        assertEquals(4, VerseTimings.verseAt(starts, 10_000_000))
        assertNull(VerseTimings.verseAt(intArrayOf(), 5))
    }

    @Test fun startOfIsOneBased() {
        assertEquals(1000L, VerseTimings.startOf(starts, 1))
        assertEquals(20000L, VerseTimings.startOf(starts, 4))
        assertNull(VerseTimings.startOf(starts, 5))
        assertNull(VerseTimings.startOf(starts, 0))
    }

    @Test fun parsesAndLooksUpByBookNameWithSpaces() {
        val t = VerseTimings.parse("""{"1_Chronicles_25":[10,20,30],"John_3":[5,15]}""")
        assertArrayEquals(intArrayOf(10, 20, 30), t.startsFor("1 Chronicles", 25))
        assertArrayEquals(intArrayOf(5, 15), t.startsFor("John", 3))
        assertNull(t.startsFor("Galatians", 1))
        assertEquals(2, t.size)
    }

    @Test fun malformedInputIsEmpty() {
        assertTrue(VerseTimings.parse("nope").isEmpty)
        assertTrue(VerseTimings.parse("[]").isEmpty)
        assertTrue(VerseTimings.parse("{}").isEmpty)
        assertTrue(VerseTimings.parse("""{"John_3":["x"]}""").isEmpty)
    }

    @Test fun committedTimingsAreSortedAndComplete() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "tools/audio/timings.json") }.firstOrNull { it.isFile } ?: return
        val t = VerseTimings.parse(file.readText())
        assertTrue(t.size > 1000)
        assertEquals(36, t.startsFor("John", 3)?.size)
        assertNull(t.startsFor("Galatians", 1))
        val john = t.startsFor("John", 3)!!
        assertTrue(john.toList() == john.sorted())
    }
}
