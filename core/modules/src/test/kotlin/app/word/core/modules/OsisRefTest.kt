package app.word.core.modules

import app.word.core.model.VerseId
import app.word.core.modules.osis.OsisRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OsisRefTest {
    private fun v(b: Int, c: Int, v: Int) = VerseId.of(b, c, v)

    @Test fun singleVerseAndRanges() {
        assertEquals(v(43, 3, 16) to v(43, 3, 16), OsisRef.parse("John.3.16"))
        assertEquals(v(1, 1, 1) to v(1, 1, 5), OsisRef.parse("Gen.1.1-Gen.1.5"))
        assertEquals(v(1, 1, 1) to v(1, 1, 5), OsisRef.parse("Gen.1.1-5"))
        assertEquals(v(1, 1, 31) to v(1, 2, 3), OsisRef.parse("Gen.1.31-2.3"))
    }

    @Test fun chaptersAndBooksCoverTheirIntroductionToo() {
        assertEquals(v(19, 23, 0) to v(19, 23, 999), OsisRef.parse("Ps.23"))
        assertEquals(v(19, 1, 0) to v(19, 3, 999), OsisRef.parse("Ps.1-Ps.3"))
        assertEquals(v(1, 0, 0) to v(1, 999, 999), OsisRef.parse("Gen"))
    }

    @Test fun listsSpanFirstToLastAndSuffixesAreIgnored() {
        assertEquals(v(40, 5, 3) to v(40, 5, 9), OsisRef.parse("Matt.5.9 Matt.5.3!b"))
        assertNull(OsisRef.parse("Tob.1.1"))
        assertNull(OsisRef.parse(""))
    }
}
