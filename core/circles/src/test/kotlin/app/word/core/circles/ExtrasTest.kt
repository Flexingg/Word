package app.word.core.circles

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtrasTest {
    @Test fun ids() {
        assertEquals("journal-2026-12-08", Extras.journalId("2026-12-08"))
        assertEquals("meeting-s1-2026-12-08", Extras.meetingId("s1", "2026-12-08"))
        assertEquals("u_12", Extras.reflectionId("u", 12))
    }

    @Test fun planDayEncodesWholeChapters() {
        val s = Extras.encodeDay(listOf(ChapterRef(1, 1), ChapterRef(40, 1)))
        assertEquals("1001001-1001999;40001001-40001999", s)
        assertEquals(listOf(VerseRange(1001001, 1001999), VerseRange(40001001, 40001999)), Extras.decodeDay(s))
        assertEquals(listOf(ChapterRef(1, 1), ChapterRef(40, 1)), Extras.dayChapters(s))
        assertTrue(Extras.decodeDay("junk;;").isEmpty())
    }

    @Test fun standings() {
        assertEquals(Extras.Standing.Finished, Extras.standing(10, 12, 10))
        assertEquals(Extras.Standing.NotStarted, Extras.standing(0, 0, 10))
        assertEquals(Extras.Standing.CaughtUp, Extras.standing(3, 3, 10))
        assertEquals(Extras.Standing.Behind(2), Extras.standing(1, 3, 10))
        assertEquals("1 day behind", Extras.standingLabel(Extras.Standing.Behind(1)))
        assertEquals("Caught up", Extras.standingLabel(Extras.Standing.CaughtUp))
    }

    @Test fun followLivenessAndTarget() {
        val f = FollowState("u", "Randall", VerseRange(43003001, 43003999), 43003016, 1_000L)
        assertTrue(Extras.followLive(f, 1_000L + 3_600_000))
        assertFalse(Extras.followLive(f, 1_000L + 3 * 3_600_000))
        assertFalse(Extras.followLive(null, 0))
        assertEquals(Triple(43, 3, 16), Extras.followTarget(f))
        assertEquals(Triple(43, 3, 1), Extras.followTarget(f.copy(verse = null)))
    }

    @Test fun layerItemsAreCappedAndRoundTrip() {
        val items = Extras.layerItems(listOf(Triple(1001001, 1001003, "yellow"), Triple(43003016, 43003016, "blue")))
        assertEquals(mapOf("1001001-1001003" to "yellow", "43003016-43003016" to "blue"), items)
        assertEquals(VerseRange(43003016, 43003016) to "blue", Extras.parseLayerItems(items).last())
        assertEquals(3000, Extras.layerItems((1..4000).map { Triple(it, it, "red") }).size)
    }

    @Test fun marginNotesAreTrimmed() {
        val m = Extras.layerMargin(mapOf(43003016 to "x".repeat(500), 43003017 to "  ", 1 to " ok "))
        assertEquals(280, m["43003016"]!!.length)
        assertNull(m["43003017"])
        assertEquals("ok", m["1"])
    }

    @Test fun personColorsAreStablePerMemberOrder() {
        val members = listOf("a", "b", "c")
        assertEquals("yellow", Extras.personColor("a", members))
        assertEquals("blue", Extras.personColor("c", members))
        assertEquals("yellow", Extras.personColor("zz", members))
    }

    @Test fun rangeLabels() {
        val name = { b: Int -> if (b == 43) "John" else "Romans" }
        assertEquals("John 3", Extras.rangeLabel(VerseRange(43003001, 43003999), name))
        assertEquals("John 3:16", Extras.rangeLabel(VerseRange(43003016, 43003016), name))
        assertEquals("John 3:16-18", Extras.rangeLabel(VerseRange(43003016, 43003018), name))
        assertEquals("John 3-4", Extras.rangeLabel(VerseRange(43003001, 43004999), name))
        assertEquals("John 3:16-4:2", Extras.rangeLabel(VerseRange(43003016, 43004002), name))
    }

    @Test fun chaptersOfARange() {
        assertEquals(listOf(ChapterRef(45, 1), ChapterRef(45, 2)), Extras.chaptersOf(VerseRange(45001001, 45002999)))
        assertEquals(listOf(ChapterRef(45, 1)), Extras.chaptersOf(VerseRange(45001001, 46001001)))
    }

    @Test fun typedPassagesBecomeRanges() {
        assertEquals(VerseRange(45001001, 45001999), Extras.refToRange(app.word.core.model.BibleRef(45, 1)))
        assertEquals(VerseRange(45001001, 45002999), Extras.refToRange(app.word.core.model.BibleRef(45, 1, endChapter = 2)))
        assertEquals(VerseRange(43003016, 43003018), Extras.refToRange(app.word.core.model.BibleRef(43, 3, 16, 18)))
        assertEquals(VerseRange(43003016, 43003016), Extras.refToRange(app.word.core.model.BibleRef(43, 3, 16)))
        assertEquals(VerseRange(43003016, 43004002), Extras.refToRange(app.word.core.model.BibleRef(43, 3, 16, 2, 4)))
    }

    @Test fun dayLabelsCollapseConsecutiveChapters() {
        val day = Extras.encodeDay(listOf(ChapterRef(1, 1), ChapterRef(1, 2), ChapterRef(1, 3), ChapterRef(40, 1)))
        assertEquals("Genesis 1-3, Matthew 1", Extras.dayLabel(day) { if (it == 1) "Genesis" else "Matthew" })
    }

    @Test fun planDayNumbers() {
        val d = java.time.LocalDate.parse("2026-12-10")
        assertEquals(1, Extras.planDayNumber("2026-12-10", d))
        assertEquals(4, Extras.planDayNumber("2026-12-07", d))
        assertEquals(0, Extras.planDayNumber("2026-12-11", d))
        assertEquals(0, Extras.planDayNumber("bad", d))
    }

    @Test fun noticesAreAboutOthersOnly() {
        val c = Circle("c1", "Family", CircleKind.GROUP, listOf("me"), listOf("me", "you"), null, null)
        fun act(id: String, type: ActivityType, uid: String, ref: String? = null) = Activity(id, "c1", type, uid, "Sarah", ref, "text", emptyMap(), 5L)
        val changes = CircleChanges(
            listOf(
                act("1", ActivityType.PRAYER, "you", "circles/c1/prayers/p9"), act("2", ActivityType.PRAYER, "me"), act("3", ActivityType.VERSE, "you"),
                act("4", ActivityType.JOINED, "you"), act("5", ActivityType.NOTE, "you", "circles/c1/notes/n1"), act("6", ActivityType.FOLLOW, "you", "circles/c1/studies/s1"),
                act("7", ActivityType.NOTE, "me", "circles/c1/notes/n2"),
            ),
        )
        val n = NoticeBuilder.build(c, "me", changes, 50L)
        assertEquals(setOf("a-c1-1", "a-c1-3", "a-c1-5", "a-c1-6"), n.map { it.key }.toSet())
        assertEquals("word://circle-prayer/c1/p9", n.first { it.key == "a-c1-1" }.link)
        assertEquals("word://circle-note/c1/n1", n.first { it.key == "a-c1-5" }.link)
        assertEquals("word://circle-study/c1/s1", n.first { it.key == "a-c1-6" }.link)
        assertEquals("word://circle/c1", n.first { it.key == "a-c1-3" }.link)
    }

    @Test fun movingAQuestionPicksAnOrderBetweenItsNewNeighbours() {
        val orders = listOf(10.0, 20.0, 30.0, 40.0)
        assertEquals(null, Extras.moveOrder(orders, 0, up = true))
        assertEquals(9.0, Extras.moveOrder(orders, 1, up = true))       // to the top: before the first
        assertEquals(15.0, Extras.moveOrder(orders, 2, up = true))      // between 10 and 20
        assertEquals(35.0, Extras.moveOrder(orders, 1, up = false))     // between 30 and 40
        assertEquals(41.0, Extras.moveOrder(orders, 2, up = false))     // to the bottom: after the last
        assertEquals(null, Extras.moveOrder(orders, 3, up = false))
        assertEquals(null, Extras.moveOrder(orders, 9, up = true))
    }

    @Test fun bookLayerItemsAndFollowBookTarget() {
        val items = Extras.bookLayerItems(listOf(Triple(0, 1, 3) to "yellow", Triple(2, 4, 4) to "blue"))
        assertEquals(mapOf("0:1-3" to "yellow", "2:4-4" to "blue"), items)
        assertEquals(
            listOf(Extras.BookLayerSpan(0, 1, 3, "yellow"), Extras.BookLayerSpan(2, 4, 4, "blue")),
            Extras.parseBookLayerItems(items),
        )
        val bf = FollowState("u", "A", null, null, 1L, bookId = "mere", section = 3, block = 7)
        assertEquals(Triple("mere", 3, 7), Extras.followBookTarget(bf))
        assertNull(Extras.followBookTarget(FollowState("u", "A", VerseRange(1, 2), null, 1L)))
    }
}
