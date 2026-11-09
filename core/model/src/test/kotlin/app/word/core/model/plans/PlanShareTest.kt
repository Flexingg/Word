package app.word.core.model.plans

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Base64
import java.util.zip.GZIPOutputStream

class PlanShareTest {
    private val anna = PlanShare.Sender("dev-1234", "Anna")
    private val start = LocalDate.of(2026, 11, 1)

    private fun invite(custom: String? = null) =
        PlanShare.Invite(anna, "bible-in-a-year", "Bible in a Year", start, custom)

    private fun checkIn(done: Set<Int> = setOf(1, 2, 3, 5)) =
        PlanShare.CheckIn(anna, "bible-in-a-year", "Bible in a Year", start, 365, done, sentAt = 1_791_799_200_000L)

    /** A code whose payload is [json], to feed the decoder things the encoder would never produce. */
    private fun forge(json: String): String {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.toByteArray()) }
        return PlanShare.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    // ----- round trips ---------------------------------------------------------------------------------------------

    @Test fun inviteRoundTrips() {
        val code = PlanShare.encode(invite())!!
        assertTrue(code.startsWith("WORD1."))
        assertEquals(invite(), PlanShare.decode(code))
    }

    @Test fun checkInRoundTrips() {
        val code = PlanShare.encode(checkIn())!!
        assertEquals(checkIn(), PlanShare.decode(code))
    }

    @Test fun customPlanTravelsInsideTheInvite() {
        val plan = """{"id":"mine","name":"Mine","readings":[{"day":1,"sections":[{"label":"","reference":"John 1"}]}]}"""
        val got = PlanShare.decode(PlanShare.encode(invite(custom = plan))!!) as PlanShare.Invite
        assertEquals(plan, got.customPlanJson)
    }

    @Test fun aCodeIsSmallForABundledPlan() {
        assertTrue(PlanShare.encode(invite())!!.length < 300)
        // A full year of check-ins is still short because finished days are stored as ranges.
        assertTrue(PlanShare.encode(checkIn((1..300).toSet()))!!.length < 300)
    }

    // ----- finding the code in what people actually paste -------------------------------------------------------

    @Test fun decodesALinkAndAWholeChatMessage() {
        val code = PlanShare.encode(invite())!!
        assertEquals(invite(), PlanShare.decode(PlanShare.link(code)))
        val chat = PlanShare.inviteText(invite(), code, "Nov 1")
        assertEquals(invite(), PlanShare.decode(chat))
        assertEquals(invite(), PlanShare.decode("  hey!! \n$code\nthanks "))
    }

    @Test fun checkInTextMentionsWhoAndWhat() {
        val text = PlanShare.checkInText(checkIn(), PlanShare.encode(checkIn())!!, "12 of 365 days")
        assertTrue(text, text.startsWith("Anna's Bible in a Year check-in: 12 of 365 days"))
        assertEquals(checkIn(), PlanShare.decode(text))
        val nameless = PlanShare.checkInText(checkIn().copy(from = PlanShare.Sender("x", " ")), "WORD1.x", "ok")
        assertTrue(nameless, nameless.startsWith("My Bible in a Year check-in: ok"))
    }

    // ----- refusing what it should refuse ----------------------------------------------------------------------

    @Test fun garbageIsNotAMessage() {
        assertNull(PlanShare.decode(""))
        assertNull(PlanShare.decode("hello there"))
        assertNull(PlanShare.decode("WORD1."))
        assertNull(PlanShare.decode("WORD1.not-gzip-at-all"))
        assertNull(PlanShare.decode("WORD2.abc"))
    }

    @Test fun unknownVersionIsRefused() {
        assertNull(PlanShare.decode(forge("""{"v":2,"t":"invite","id":"a","p":"x","pn":"X","s":"2026-11-01"}""")))
        assertNull(PlanShare.decode(forge("""{"t":"invite","id":"a","p":"x","pn":"X","s":"2026-11-01"}""")))
    }

    @Test fun missingOrBadFieldsAreRefused() {
        val ok = """{"v":1,"t":"invite","id":"a","n":"Bo","p":"plan-1","pn":"Plan","s":"2026-11-01"}"""
        assertNotNull(PlanShare.decode(forge(ok)))
        assertNull(PlanShare.decode(forge(ok.replace("\"id\":\"a\",", ""))))
        assertNull(PlanShare.decode(forge(ok.replace("2026-11-01", "2026-13-45"))))
        assertNull(PlanShare.decode(forge(ok.replace("plan-1", "bad id/with spaces"))))
        assertNull(PlanShare.decode(forge(ok.replace("\"pn\":\"Plan\",", ""))))
        assertNull(PlanShare.decode(forge(ok.replace("invite", "mystery"))))
    }

    @Test fun checkInDaysMustFitThePlan() {
        fun ci(d: String, x: String, total: Int = 30) =
            forge("""{"v":1,"t":"checkin","id":"a","n":"Bo","p":"p","pn":"P","s":"2026-11-01","d":$total,"x":"$x","at":5}""")
        assertNotNull(PlanShare.decode(ci("", "1-3,5")))
        assertNull("day beyond the plan", PlanShare.decode(ci("", "1-31")))
        assertNull("zero day", PlanShare.decode(ci("", "0-3")))
        assertNull("backwards range", PlanShare.decode(ci("", "5-3")))
        assertNull("not numbers", PlanShare.decode(ci("", "a-b")))
        assertNull("absurd plan length", PlanShare.decode(ci("", "1", total = 100_000)))
        assertNull("no length", PlanShare.decode(forge("""{"v":1,"t":"checkin","id":"a","p":"p","pn":"P","s":"2026-11-01","x":"1","at":5}""")))
    }

    @Test fun aTinyCodeCannotExpandIntoMemory() {
        // ~2 MB of zeros gzips to a couple of KB; the decoder must stop at its size cap rather than inflate it.
        val bomb = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(ByteArray(2 * 1024 * 1024)) } }.toByteArray()
        val code = PlanShare.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bomb)
        assertTrue("the hostile code itself is small", code.length < 10_000)
        assertNull(PlanShare.decode(code))
    }

    @Test fun anOversizedInviteIsNotEncoded() {
        // Random-ish text does not compress, so a huge custom plan really is too big to send.
        val rnd = java.util.Random(7)
        val huge = buildString { repeat(60_000) { append(('a' + rnd.nextInt(26))) } }
        assertNull(PlanShare.encode(invite(custom = huge)))
    }

    @Test fun longNamesAreTrimmed() {
        val long = invite().copy(from = PlanShare.Sender("id", "N".repeat(200)), planName = "P".repeat(300))
        val got = PlanShare.decode(PlanShare.encode(long)!!) as PlanShare.Invite
        assertEquals(40, got.from.name.length)
        assertEquals(80, got.planName.length)
    }

    @Test fun aMissingNameBecomesAFriend() {
        val got = PlanShare.decode(forge("""{"v":1,"t":"invite","id":"a","p":"p","pn":"P","s":"2026-11-01"}""")) as PlanShare.Invite
        assertEquals("A friend", got.from.name)
    }

    // ----- day sets ----------------------------------------------------------------------------------------------

    @Test fun dayRanges() {
        assertEquals("", PlanShare.daysToRanges(emptySet()))
        assertEquals("1-3,5,8-9", PlanShare.daysToRanges(setOf(9, 1, 2, 3, 5, 8)))
        assertEquals("4", PlanShare.daysToRanges(setOf(4)))
        assertEquals("1-2", PlanShare.daysToRanges(setOf(0, -3, 1, 2, 2)))
        assertEquals(setOf(1, 2, 3, 5, 8, 9), PlanShare.rangesToDays("1-3,5,8-9", 365))
        assertEquals(emptySet<Int>(), PlanShare.rangesToDays("", 365))
        assertEquals(setOf(1, 2, 3), PlanShare.rangesToDays(" 1-2 , 3 ", 365))
        assertNull(PlanShare.rangesToDays("1-3,", 365))
    }

    // ----- how someone is doing ----------------------------------------------------------------------------------

    @Test fun standingBeforeTheStartDate() {
        val s = PlanShare.standing(start, 365, emptySet(), LocalDate.of(2026, 10, 30))
        assertFalse(s.started)
        assertEquals(0, s.missed)
        assertFalse(s.behind)
    }

    @Test fun standingOnTrackThenBehind() {
        // Day 5 is 5 November. Days 1-4 are before today.
        val today = LocalDate.of(2026, 11, 5)
        val onTrack = PlanShare.standing(start, 365, setOf(1, 2, 3, 4), today)
        assertEquals(5, onTrack.todayDay)
        assertEquals(0, onTrack.missed)
        assertFalse(onTrack.behind)

        val oneMissed = PlanShare.standing(start, 365, setOf(1, 2, 4), today)
        assertEquals(1, oneMissed.missed)
        assertFalse("one missed day is not yet behind", oneMissed.behind)

        val behind = PlanShare.standing(start, 365, setOf(1, 4), today)
        assertEquals(2, behind.missed)
        assertTrue(behind.behind)
    }

    @Test fun standingIgnoresDaysPastThePlanAndCountsFinished() {
        val s = PlanShare.standing(start, 3, setOf(1, 2, 3), LocalDate.of(2027, 6, 1))
        assertTrue(s.finished)
        assertEquals(0, s.missed)
        assertEquals(1f, s.progress, 0.0001f)
        val late = PlanShare.standing(start, 3, setOf(1), LocalDate.of(2027, 6, 1))
        assertEquals(2, late.missed)
        assertEquals(3, late.total)
    }

    @Test fun summaryWords() {
        val today = LocalDate.of(2026, 11, 5)
        assertEquals("4 of 365 days done, on track", PlanShare.summary(PlanShare.standing(start, 365, setOf(1, 2, 3, 4), today)))
        assertEquals("3 of 365 days done, 1 day behind", PlanShare.summary(PlanShare.standing(start, 365, setOf(1, 2, 4), today)))
        assertEquals("2 of 365 days done, 2 days behind", PlanShare.summary(PlanShare.standing(start, 365, setOf(1, 4), today)))
        assertEquals("0 of 365 days done - not started yet", PlanShare.summary(PlanShare.standing(start, 365, emptySet(), LocalDate.of(2026, 10, 1))))
        assertEquals("3 of 3 days done - finished!", PlanShare.summary(PlanShare.standing(start, 3, setOf(1, 2, 3), LocalDate.of(2027, 1, 1))))
    }
}
