package app.word.feature.circles

import app.word.core.circles.Contract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CirclesUiLogicTest {
    @Test fun qrEncodesAnInviteLinkAsASquare() {
        val m = qrMatrix("https://word.cor925.com/j/AbCdEfGhIjKlMnOpQrSt/abcdefghijklmnopqrstuvwxyz012345")
        assertNotNull(m)
        assertTrue(m!!.size >= 21 && m.all { it.size == m.size })
        // The finder pattern: top-left module is dark.
        assertTrue(m[0][0])
    }

    @Test fun relativeTimes() {
        val now = 1_000_000_000_000L
        assertEquals("", relativeTime(null, now))
        assertEquals("just now", relativeTime(now - 5_000, now))
        assertEquals("5 min ago", relativeTime(now - 5 * 60_000, now))
        assertEquals("3 h ago", relativeTime(now - 3 * 3_600_000L, now))
        assertEquals("yesterday", relativeTime(now - 30 * 3_600_000L, now))
        assertEquals("4 d ago", relativeTime(now - 4 * 86_400_000L, now))
    }

    @Test fun progressLines() {
        assertEquals("Read John 3 today · 5-day streak", progressLine(5, true, "John 3"))
        assertEquals("Hasn't read yet today", progressLine(0, false, ""))
        assertEquals("Read today", progressLine(0, true, ""))
    }

    @Test fun prayedSummaryNamesTodaysPrayers() {
        val p = Contract.prayerFromMap("p", mapOf("prayedBy" to mapOf("a" to "2026-12-08", "b" to "2026-12-01"), "prayedCount" to 3L))
        assertEquals("Prayed today by Sarah · 3 prayers", prayedSummary(p, mapOf("a" to "Sarah", "b" to "Mom"), "2026-12-08"))
        assertEquals("", prayedSummary(Contract.prayerFromMap("q", mapOf("text" to "x")), emptyMap(), "2026-12-08"))
        assertNull(null)
    }
}
