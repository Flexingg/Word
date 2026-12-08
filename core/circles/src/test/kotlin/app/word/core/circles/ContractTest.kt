package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractTest {
    @Test fun newCircleHasCreatorAsSoleOwnerAndMember() {
        val m = Contract.newCircle("  Us  ", CircleKind.COUPLE, "u1")
        assertEquals("Us", m["name"])
        assertEquals("couple", m["kind"])
        assertEquals(listOf("u1"), m["owners"])
        assertEquals(listOf("u1"), m["members"])
        assertEquals(ServerTime, m["created"])
        assertEquals(ServerTime, m["updated"])
    }

    @Test fun circleNameIsTrimmedToTheCap() {
        val m = Contract.newCircle("x".repeat(100), CircleKind.GROUP, "u1")
        assertEquals(60, (m["name"] as String).length)
    }

    @Test fun circleRoundTrips() {
        val c = Contract.circleFromMap("c1", mapOf("name" to "Family", "kind" to "group", "owners" to listOf("a"), "members" to listOf("a", "b"), "created" to 5L, "updated" to 6L))
        assertEquals(Circle("c1", "Family", CircleKind.GROUP, listOf("a"), listOf("a", "b"), 5L, 6L), c)
        assertTrue(c.isOwner("a")); assertFalse(c.isOwner("b")); assertFalse(c.isOwner(null))
    }

    @Test fun unknownKindFallsBackToGroup() {
        assertEquals(CircleKind.GROUP, Contract.circleFromMap("c", mapOf("kind" to "weird"))!!.kind)
    }

    @Test fun memberMapMatchesTheContract() {
        val m = Contract.memberToMap(Member("u", "Sarah", null, Shares(), null, token = "tok"))
        assertEquals(setOf("displayName", "photoUrl", "shares", "joined", "token"), m.keys)
        assertEquals(mapOf("progress" to true, "highlights" to false, "memory" to false), m["shares"])
        assertEquals(ServerTime, m["joined"])
        assertFalse(Contract.memberToMap(Member("u", "S", null, Shares(), null)).containsKey("token"))
    }

    @Test fun everythingPresetTurnsAllOn() {
        assertEquals(Shares(true, true, true), Shares.EVERYTHING)
        assertEquals(mapOf("progress" to true, "highlights" to true, "memory" to true), Contract.sharesToMap(Shares.EVERYTHING))
    }

    @Test fun sharesDefaultWhenMissing() {
        assertEquals(Shares(), Contract.sharesFromMap(null))
        assertEquals(Shares(false, true, false), Contract.sharesFromMap(mapOf("progress" to false, "highlights" to true)))
    }

    @Test fun memberRoundTrips() {
        val m = Contract.memberFromMap("u", mapOf("displayName" to "A", "photoUrl" to "http://x", "shares" to mapOf("progress" to false), "joined" to 9L, "token" to "t"))
        assertEquals(Member("u", "A", "http://x", Shares(false, false, false), 9L, "t"), m)
    }

    @Test fun inviteMapAndParse() {
        val m = Contract.inviteToMap("u1", 1000L, "Us", "Randall")
        assertEquals(setOf("createdBy", "expires", "created", "circleName", "inviterName"), m.keys)
        val inv = Contract.inviteFromMap("tok", mapOf("createdBy" to "u1", "expires" to 1000L, "circleName" to "Us", "inviterName" to "R"))
        assertEquals("Us", inv.circleName)
        assertTrue(inv.isExpired(1000L)); assertFalse(inv.isExpired(999L))
    }

    @Test fun inviteDaysAreClamped() {
        assertEquals(1, Contract.clampInviteDays(0))
        assertEquals(7, Contract.clampInviteDays(7))
        assertEquals(30, Contract.clampInviteDays(365))
    }

    @Test fun joinUpdateIsExactlyWhatTheContractAllows() {
        val u = Contract.joinCircleUpdate("me", "tok")
        assertEquals(setOf("members", "lastJoin", "updated"), u.keys)
        assertEquals(ArrayUnion(listOf("me")), u["members"])
        assertEquals(mapOf("uid" to "me", "token" to "tok"), u["lastJoin"])
        assertEquals(ServerTime, u["updated"])
    }

    @Test fun progressMapsBothWays() {
        val m = Contract.progressToMap(ProgressSummary(12, true, "John 3", null, null))
        assertEquals(12, m["streak"]); assertEquals(true, m["todayDone"]); assertEquals("John 3", m["todayLabel"])
        assertNull(m["planName"]); assertNull(m["planDay"]); assertEquals(ServerTime, m["updated"])
        val p = Contract.progressFromMap("u", mapOf("streak" to 3L, "todayDone" to false, "todayLabel" to "", "planName" to "Bible in a year", "planDay" to 12L, "updated" to 4L))
        assertEquals(MemberProgress("u", 3, false, "", "Bible in a year", 12, 4L), p)
    }

    @Test fun newPrayerFields() {
        val m = Contract.newPrayer(" Heal Mom ", "  ", "u", "Sarah", false, "personal-1")
        assertEquals("Heal Mom", m["text"])
        assertNull(m["forWhom"])
        assertEquals("u", m["author"]); assertEquals(0, m["prayedCount"]); assertEquals(emptyMap<String, String>(), m["prayedBy"])
        assertEquals("personal-1", m["sourceId"])
        assertFalse(Contract.newPrayer("t", null, "u", "S", true, null).containsKey("sourceId"))
    }

    @Test fun prayerTextIsCapped() {
        assertEquals(2000, (Contract.newPrayer("a".repeat(5000), null, "u", "S", false, null)["text"] as String).length)
        assertEquals(1000, (Contract.prayerAnswered("p".repeat(2000))["praise"] as String).length)
    }

    @Test fun iPrayedWritesOnlyTheOwnKeyAndIncrements() {
        val m = Contract.prayerPrayed("me", "2026-12-08")
        assertEquals(mapOf("prayedBy.me" to "2026-12-08", "prayedCount" to Increment(1), "updated" to ServerTime), m)
    }

    @Test fun answeredTouchesOnlyAnsweredAndPraise() {
        val m = Contract.prayerAnswered("  God provided ")
        assertEquals(setOf("answered", "praise", "updated"), m.keys)
        assertEquals("God provided", m["praise"])
        assertNull(Contract.prayerAnswered("   ")["praise"])
    }

    @Test fun prayerRoundTripsAndToleratesMissingFields() {
        val p = Contract.prayerFromMap(
            "p1",
            mapOf("text" to "T", "author" to "a", "authorName" to "A", "private" to true, "answered" to 8L, "praise" to "yes",
                "prayedBy" to mapOf("a" to "2026-12-01", "b" to "2026-12-02"), "prayedCount" to 3L, "sourceId" to "s", "created" to 1L, "updated" to 2L),
        )
        assertTrue(p.isAnswered); assertTrue(p.isPrivate); assertEquals(3, p.prayedCount); assertEquals("2026-12-02", p.prayedBy["b"])
        val bare = Contract.prayerFromMap("p2", mapOf("text" to "x"))
        assertFalse(bare.isAnswered); assertEquals(0, bare.prayedCount)
    }

    @Test fun activityMapsBothWays() {
        val m = Contract.activityToMap(ActivityType.PRAYER_UPDATE, "u", "Sarah", "circles/c/prayers/p", "S: posted")
        assertEquals("prayerUpdate", m["type"]); assertEquals("circles/c/prayers/p", m["ref"]); assertEquals(ServerTime, m["at"])
        assertEquals(emptyMap<String, String>(), m["reactions"])
        assertFalse(Contract.activityToMap(ActivityType.JOINED, "u", "S", null, "x").containsKey("ref"))
        val a = Contract.activityFromMap("c", "a1", mapOf("type" to "answered", "uid" to "u", "name" to "S", "summary" to "x", "reactions" to mapOf("u2" to "amen"), "at" to 7L))
        assertEquals(ActivityType.ANSWERED, a.type); assertEquals("amen", a.reactions["u2"]); assertEquals("c", a.circleId)
        assertNull(Contract.activityFromMap("c", "a2", mapOf("type" to "future-type")).type)
    }

    @Test fun activitySummaryIsCapped() {
        assertEquals(200, (Contract.activityToMap(ActivityType.NOTE, "u", "S", null, "z".repeat(900))["summary"] as String).length)
    }

    @Test fun activityTextSnippets() {
        assertEquals("Sarah joined the circle", ActivityText.joined("Sarah"))
        assertTrue(ActivityText.prayer("Sarah", "a\n\nb  c").contains("a b c"))
        assertTrue(ActivityText.prayer("S", "x".repeat(300)).length < 200)
        assertTrue(ActivityText.answered("S", "x".repeat(300)).length < 200)
    }

    @Test fun personalPrayerShareText() {
        assertEquals("Mom\n\nSurgery Tuesday", PrayerShare.text("Mom", "Surgery Tuesday"))
        assertEquals("Mom", PrayerShare.text("Mom", ""))
        assertEquals("Only details", PrayerShare.text(" ", "Only details"))
        assertEquals(2000, PrayerShare.text("t", "d".repeat(5000)).length)
    }
}
