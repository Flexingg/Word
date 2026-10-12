package app.word.core.model.habit

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningTrackerTest {
    private val john11 = ChapterRef(43, 11)
    private val john12 = ChapterRef(43, 12)
    private val dur = 300_000L

    @Test fun countsOnlyTimeThatAudioWasPlaying() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(0, john11, true, 0, dur)
        t.onPosition(5_000, john11, 5_000, dur)
        t.onPosition(10_000, john11, 10_000, dur)
        t.onPlayingChanged(12_000, john11, false, 12_000, dur) // paused after 12 s
        t.onPosition(100_000, john11, 12_000, dur) // reports while paused add nothing
        t.onPlayingChanged(200_000, john11, true, 12_000, dur) // resumed 188 s later
        t.onPosition(205_000, john11, 17_000, dur)
        assertEquals(17, t.snapshot()!!.seconds)
    }

    @Test fun shortPauseKeepsOneSession() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(1_000, john11, true, 0, dur)
        t.onPlayingChanged(11_000, john11, false, 10_000, dur)
        t.onPlayingChanged(70_000, john11, true, 10_000, dur) // 59 s pause
        t.onPlayingChanged(80_000, john11, false, 20_000, dur)
        val s = t.snapshot()!!
        assertEquals(1_000L, s.startMs)
        assertEquals(20, s.seconds)
    }

    @Test fun longPauseStartsANewSession() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(1_000, john11, true, 0, dur)
        t.onPlayingChanged(11_000, john11, false, 10_000, dur)
        t.onPlayingChanged(11_000 + 6 * 60_000L, john11, true, 10_000, dur)
        t.onPlayingChanged(21_000 + 6 * 60_000L, john11, false, 20_000, dur)
        val s = t.snapshot()!!
        assertEquals(11_000L + 6 * 60_000L, s.startMs)
        assertEquals(10, s.seconds)
    }

    @Test fun sessionSpansChapters() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(0, john11, true, 0, dur)
        t.onPosition(5_000, john11, 5_000, dur)
        t.onChapterStop(john11, dur, dur)
        t.onChapterStart(john12, 0)
        t.onPosition(10_000, john12, 5_000, dur)
        val s = t.snapshot()!!
        assertEquals(john11, s.firstChapter); assertEquals(john12, s.lastChapter); assertEquals(10, s.seconds)
    }

    @Test fun nothingPlayedNoSession() {
        assertNull(ListeningTracker().snapshot())
        val t = ListeningTracker()
        t.onPlayingChanged(0, john11, true, 0, dur)
        t.onPlayingChanged(500, john11, false, 500, dur)
        assertNull(t.snapshot())
    }

    @Test fun anFrozenProcessGapIsNotCredited() {
        val t = ListeningTracker()
        t.onPlayingChanged(0, john11, true, 0, dur)
        t.onPosition(5_000, john11, 5_000, dur)
        t.onPosition(600_000, john11, 6_000, dur) // 10 minutes between reports
        assertEquals(5, t.snapshot()!!.seconds)
    }

    @Test fun listenedNeedsRealPlayNotJustASeek() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(0, john11, true, 0, dur)
        t.onPosition(1_000, john11, 1_000, dur)
        t.onPosition(2_000, john11, 280_000, dur) // seek to 93%
        assertFalse(t.shouldMarkListened(john11))
    }

    @Test fun listenedAfterPlayingThrough() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        t.onPlayingChanged(0, john11, true, 0, dur)
        var pos = 0L
        var now = 0L
        repeat(54) { now += 5_000; pos += 5_000; t.onPosition(now, john11, pos, dur) }
        assertTrue(t.shouldMarkListened(john11)) // 270 s of 300 s played
    }

    @Test fun resumingNearTheEndStillCounts() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 250_000)
        t.onPlayingChanged(0, john11, true, 250_000, dur)
        var pos = 250_000L
        var now = 0L
        repeat(8) { now += 5_000; pos += 5_000; t.onPosition(now, john11, pos, dur) } // 40 s = 13%
        assertTrue(t.shouldMarkListened(john11))
    }

    @Test fun unknownDurationGetsTheBenefitOfTheDoubt() {
        val t = ListeningTracker()
        t.onChapterStart(john11, 0)
        assertTrue(t.shouldMarkListened(john11))
    }
}
