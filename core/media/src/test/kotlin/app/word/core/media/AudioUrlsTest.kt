package app.word.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioUrlsTest {
    private val base = "https://pub-7ee87394d6934e9cad8cab2a142c6586.r2.dev/"
    private val config = AudioConfig(base, "opus", "mp3")

    @Test fun fileNamesReplaceSpaces() {
        assertEquals("1_Chronicles_10", AudioUrls.fileBase("1 Chronicles", 10))
        assertEquals("Song_of_Solomon_2.opus", AudioUrls.fileName("Song of Solomon", 2, "opus"))
        assertEquals("John_11.mp3", AudioUrls.fileName("John", 11, ".mp3"))
    }

    @Test fun urlJoinsBaseWithOrWithoutSlash() {
        val expected = base + "1_Chronicles_10.mp3"
        assertEquals(expected, AudioUrls.url(base, "1 Chronicles", 10, "mp3"))
        assertEquals(expected, AudioUrls.url(base.trimEnd('/'), "1 Chronicles", 10, "mp3"))
    }

    @Test fun candidatesPreferOpusThenMp3() {
        assertEquals(listOf(base + "John_11.opus", base + "John_11.mp3"), AudioUrls.candidates(config, "John", 11))
        // Same preferred and fallback extension collapses to one candidate.
        assertEquals(1, AudioUrls.candidates(AudioConfig(base, "mp3", "mp3"), "John", 11).size)
    }

    @Test fun fallbackDecision() {
        assertFalse(AudioUrls.shouldFallback(200, false))
        assertFalse(AudioUrls.shouldFallback(206, false))
        assertTrue(AudioUrls.shouldFallback(404, false))
        assertTrue(AudioUrls.shouldFallback(500, false))
        assertTrue(AudioUrls.shouldFallback(null, true))
    }

    private val cands = AudioUrls.candidates(config, "John", 11)

    @Test fun usesOpusWhenAvailable() {
        val r = AudioUrls.resolve(cands, config.extensions) { 200 }
        assertEquals(AudioResolution.Found(base + "John_11.opus", "opus"), r)
    }

    @Test fun fallsBackToMp3On404() {
        val r = AudioUrls.resolve(cands, config.extensions) { if (it.endsWith(".opus")) 404 else 200 }
        assertEquals(AudioResolution.Found(base + "John_11.mp3", "mp3"), r)
    }

    @Test fun fallsBackToMp3OnSourceError() {
        val r = AudioUrls.resolve(cands, config.extensions) { if (it.endsWith(".opus")) throw java.io.IOException() else 200 }
        assertEquals(AudioResolution.Found(base + "John_11.mp3", "mp3"), r)
    }

    @Test fun missingWhenAll404() {
        assertEquals(AudioResolution.Missing, AudioUrls.resolve(cands, config.extensions) { 404 })
    }

    @Test fun unreachableWhenOffline() {
        val r = AudioUrls.resolve(cands, config.extensions) { null }
        assertEquals(AudioResolution.Unreachable(base + "John_11.mp3"), r)
    }
}
