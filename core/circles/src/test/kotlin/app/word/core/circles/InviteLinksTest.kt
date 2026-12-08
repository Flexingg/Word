package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class InviteLinksTest {
    private val cid = "AbCdEfGhIjKlMnOpQrSt"
    private val token = "abcdefghijklmnopqrstuvwxyz012345"

    @Test fun buildsTheContractLink() {
        assertEquals("https://word.cor925.com/j/$cid/$token", InviteLinks.build(cid, token))
    }

    @Test fun parsesTheLinkBack() {
        assertEquals(InviteLinks.Parsed(cid, token), InviteLinks.parse(InviteLinks.build(cid, token)))
    }

    @Test fun parsesPastedMessagesAndVariants() {
        assertEquals(InviteLinks.Parsed(cid, token), InviteLinks.parse("Join us! https://word.cor925.com/j/$cid/$token/ thanks"))
        assertEquals(InviteLinks.Parsed(cid, token), InviteLinks.parse("word.cor925.com/j/$cid/$token?utm=x#frag"))
        assertEquals(InviteLinks.Parsed(cid, token), InviteLinks.parse("HTTP://WORD.COR925.COM/j/$cid/$token"))
    }

    @Test fun rejectsOtherHostsAndMalformedLinks() {
        assertNull(InviteLinks.parse(null))
        assertNull(InviteLinks.parse(""))
        assertNull(InviteLinks.parse("https://example.com/j/$cid/$token"))
        assertNull(InviteLinks.parse("https://word.cor925.com/j/$cid"))
        assertNull(InviteLinks.parse("https://word.cor925.com/j/$cid/short"))
        assertNull(InviteLinks.parse("https://word.cor925.com/j/bad!/$token"))
        assertNull(InviteLinks.parse("https://word.cor925.com/x/$cid/$token"))
    }

    @Test fun fromPathValidates() {
        assertEquals(InviteLinks.Parsed(cid, token), InviteLinks.fromPath(cid, token))
        assertNull(InviteLinks.fromPath(null, token))
        assertNull(InviteLinks.fromPath(cid, "x"))
    }

    @Test fun tokensAre32UrlSafeCharacters() {
        val t = InviteLinks.newToken()
        assertEquals(32, t.length)
        assertTrue(t.all { it.isLetterOrDigit() && it.code < 128 })
    }

    @Test fun tokensDiffer() {
        assertNotEquals(InviteLinks.newToken(), InviteLinks.newToken())
        assertEquals(InviteLinks.newToken(Random(1)), InviteLinks.newToken(Random(1)))
    }

    @Test fun aGeneratedLinkParses() {
        val t = InviteLinks.newToken()
        assertEquals(InviteLinks.Parsed(cid, t), InviteLinks.parse(InviteLinks.build(cid, t)))
    }
}
