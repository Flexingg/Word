package app.word.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioManifestTest {
    private val json = """
        [{"file":"John_1.opus","book":"John","chapter":1,"duration":270.635,"bytes":950279},
         {"file":"John_2.opus","book":"John","chapter":2,"duration":100.0,"bytes":50}]
    """.trimIndent()

    @Test fun parsesEntriesAndTotals() {
        val m = AudioManifest.parse(json)
        assertEquals(AudioEntry(270_635, 950_279), m.entry("John", 1))
        assertNull(m.entry("John", 3))
        assertEquals(AudioTotals(2, 370_635, 950_329), m.bookTotals("John"))
        assertEquals(2, m.totals().chapters)
    }

    @Test fun absentChapterHasNoAudioOnlyWhenManifestKnown() {
        val m = AudioManifest.parse(json)
        assertTrue(m.hasAudio("John", 1))
        assertFalse(m.hasAudio("Galatians", 1))
        assertTrue(AudioManifest.EMPTY.hasAudio("Galatians", 1))
    }

    @Test fun malformedOrEmptyInputGivesEmptyManifest() {
        assertTrue(AudioManifest.parse("[]").isEmpty)
        assertTrue(AudioManifest.parse("not json").isEmpty)
    }
}
