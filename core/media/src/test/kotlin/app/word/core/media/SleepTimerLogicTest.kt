package app.word.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerLogicTest {
    @Test fun offByDefault() {
        val t = SleepTimerLogic()
        assertEquals(SleepTimerState.Off, t.state(0))
        assertEquals(1f, t.volume(0), 0f)
        assertFalse(t.isExpired(0))
    }

    @Test fun countdownRemainsAndExpires() {
        val t = SleepTimerLogic()
        t.startMinutes(15, nowMs = 1_000)
        assertEquals(SleepTimerState.Countdown(900_000, 900_000), t.state(1_000))
        assertEquals(SleepTimerState.Countdown(900_000, 600_000), t.state(301_000))
        assertFalse(t.isExpired(900_999))
        assertTrue(t.isExpired(901_000))
    }

    @Test fun fadesOverLastTenSeconds() {
        val t = SleepTimerLogic()
        t.startMinutes(1, nowMs = 0)
        assertEquals(1f, t.volume(50_000), 0f)
        assertEquals(1f, t.volume(50_000 - 1), 0f)
        assertEquals(0.5f, t.volume(55_000), 0.001f)
        assertEquals(0.1f, t.volume(59_000), 0.001f)
        assertEquals(0f, t.volume(60_000), 0f)
    }

    @Test fun customMinutesAreClamped() {
        val t = SleepTimerLogic()
        t.startMinutes(0, 0)
        assertEquals(60_000L, (t.state(0) as SleepTimerState.Countdown).totalMs)
        t.startMinutes(100_000, 0)
        assertEquals(600 * 60_000L, (t.state(0) as SleepTimerState.Countdown).totalMs)
    }

    @Test fun endOfChapterStopsOnceThenClears() {
        val t = SleepTimerLogic()
        t.startEndOfChapter()
        assertEquals(SleepTimerState.EndOfChapter, t.state(0))
        assertEquals(1f, t.volume(0), 0f)
        assertFalse(t.isExpired(Long.MAX_VALUE))
        assertTrue(t.onChapterEnded())
        assertEquals(SleepTimerState.Off, t.state(0))
        assertFalse(t.onChapterEnded())
    }

    @Test fun cancelAndRestart() {
        val t = SleepTimerLogic()
        t.startMinutes(30, 0)
        t.cancel()
        assertEquals(SleepTimerState.Off, t.state(10))
        t.startEndOfChapter()
        t.startMinutes(45, 0)
        assertTrue(t.state(0) is SleepTimerState.Countdown)
        assertFalse(t.onChapterEnded())
    }
}
