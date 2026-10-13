package app.word.core.media

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VerseLoopTest {
    private val ref = ChapterRef(43, 3)
    private fun loop(repeats: Int) = VerseLoopState(ref, 16, 17, 1_000, 9_000, repeats)

    @Test fun finiteLoopEndsAfterRequestedPasses() {
        var l: VerseLoopState? = loop(3)
        assertEquals(1, l!!.pass)
        l = l.afterPass(); assertNotNull(l); assertEquals(2, l!!.pass)
        l = l.afterPass(); assertNotNull(l); assertEquals(3, l!!.pass)
        assertNull(l!!.afterPass())
    }

    @Test fun infiniteLoopNeverEnds() {
        var l: VerseLoopState? = loop(0)
        repeat(50) { l = l!!.afterPass() }
        assertNotNull(l)
        assertTrue(l!!.infinite)
    }

    @Test fun labelsAndRangeIdentity() {
        assertEquals("vv. 16-17", loop(0).verseLabel)
        assertEquals("v. 16", loop(0).copy(lastVerse = 16).verseLabel)
        assertTrue(loop(3).sameRange(loop(3).afterPass()))
        assertFalse(loop(3).sameRange(loop(3).copy(startMs = 2)))
        assertFalse(loop(3).sameRange(null))
    }

    @Test fun cacheKeysAreVersioned() {
        assertEquals("word://audio/43/3#v${AudioCacheKeys.VERSION}", AudioCacheKeys.forRef(ref))
        assertTrue(AudioCacheKeys.isCurrent(AudioCacheKeys.forRef(ref)))
        assertFalse(AudioCacheKeys.isCurrent(ref.mediaId))
    }
}
