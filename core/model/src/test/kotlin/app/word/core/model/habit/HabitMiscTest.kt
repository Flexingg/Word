package app.word.core.model.habit

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class VerseOfDayTest {
    private val list = (1..365).map { "Ref $it" }

    @Test fun sameDateSameVerse() {
        val d = LocalDate.of(2026, 10, 12)
        assertEquals(VerseOfDay.pick(list, d), VerseOfDay.pick(list, d))
        assertEquals(VerseOfDay.index(d, 365), VerseOfDay.index(LocalDate.of(2026, 10, 12), 365))
    }

    @Test fun consecutiveDaysCycleThroughTheWholeList() {
        val start = LocalDate.of(2026, 1, 1)
        val seen = (0 until 365).map { VerseOfDay.pick(list, start.plusDays(it.toLong())) }.toSet()
        assertEquals(365, seen.size)
        assertNotEquals(VerseOfDay.pick(list, start), VerseOfDay.pick(list, start.plusDays(1)))
        assertEquals(VerseOfDay.pick(list, start), VerseOfDay.pick(list, start.plusDays(365)))
    }

    @Test fun worksBeforeTheEpoch() {
        val i = VerseOfDay.index(LocalDate.of(1960, 5, 5), 365)
        assertTrue(i in 0..364)
    }

    @Test fun parsesListIgnoringCommentsAndBlanks() {
        assertEquals(listOf("John 3:16", "Psalm 23"), VerseOfDay.parseList("# c\n\nJohn 3:16\n  Psalm 23  \n"))
    }
}

class ReminderTimeLearnerTest {
    private val zone = ZoneId.of("UTC")
    private val now = LocalDateTime.of(2026, 10, 12, 12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun at(daysAgo: Int, h: Int, m: Int) =
        LocalDateTime.of(2026, 10, 12, h, m).minusDays(daysAgo.toLong()).atZone(zone).toInstant().toEpochMilli()

    @Test fun fallsBackWithoutEnoughData() {
        val r = ReminderTimeLearner.learn(listOf(at(1, 6, 0), at(2, 6, 0)), zone, now)
        assertFalse(r.learned); assertEquals(LocalTime.of(7, 30), r.time)
        assertEquals(LocalTime.of(7, 30), ReminderTimeLearner.learn(emptyList(), zone, now).time)
    }

    @Test fun learnsTheMedianOfFirstSessionPerDay() {
        val starts = listOf(at(1, 20, 0), at(1, 6, 47), at(2, 6, 50), at(3, 7, 10), at(4, 7, 5), at(5, 6, 55))
        val r = ReminderTimeLearner.learn(starts, zone, now)
        assertTrue(r.learned)
        assertEquals(LocalTime.of(6, 55), r.time)
    }

    @Test fun ignoresSessionsOlderThanTheWindow() {
        val old = listOf(at(30, 5, 45), at(31, 5, 45), at(32, 5, 45))
        assertFalse(ReminderTimeLearner.learn(old, zone, now).learned)
    }

    @Test fun nightOwlIsClampedToEvening() {
        val late = listOf(at(1, 23, 40), at(2, 23, 50), at(3, 23, 30))
        assertEquals(LocalTime.of(21, 30), ReminderTimeLearner.learn(late, zone, now).time)
    }

    @Test fun earlyBirdIsClamped() {
        val early = listOf(at(1, 3, 10), at(2, 3, 20), at(3, 3, 30))
        assertEquals(LocalTime.of(5, 30), ReminderTimeLearner.learn(early, zone, now).time)
    }

    @Test fun usesLocalTimeNotUtc() {
        val ny = ZoneId.of("America/New_York")
        val starts = (1..4).map { LocalDateTime.of(2026, 10, 12 - it, 7, 0).atZone(ny).toInstant().toEpochMilli() }
        assertEquals(LocalTime.of(7, 0), ReminderTimeLearner.learn(starts, ny, now).time)
    }
}

class ReminderCopyTest {
    @Test fun gentleCopyMentionsTheTarget() {
        val m = ReminderCopy.message(LocalDate.of(2026, 10, 12), "John 11", 0)
        assertTrue(m.body.contains("John 11"))
        val any = (0 until 8).map { ReminderCopy.message(LocalDate.of(2026, 10, 12).plusDays(it.toLong()), null, 0) }
        assertTrue(any.none { it.body.contains("miss", ignoreCase = true) || it.body.contains("streak", ignoreCase = true) })
    }

    @Test fun weeklySummaryText() {
        val w = WeeklySummary(30, 18, 4, 3, 45, 3)
        assertEquals("You spent 48 min in the Word this week, 3 chapters in Romans.", ReminderCopy.weekly(w, "Romans")!!.body)
        assertNull(ReminderCopy.weekly(WeeklySummary(0, 0, 0, 0, null, 0), null))
    }
}

class MilestoneTest {
    private val books = listOf(BookInfo(1, "Genesis", 2, false), BookInfo(40, "Matthew", 1, true))
    private fun cov(vararg ids: Int) = StatsCalculator.coverage(ids.map { ChapterProgressRow(it, 1L, null) }, books)

    @Test fun firstChapter() {
        val m = MilestoneDetector.newlyAchieved(cov(1001), 0, emptySet())
        assertEquals(listOf(Milestone.FIRST_CHAPTER), m.map { it.id })
    }

    @Test fun firstBookAndNewTestament() {
        val m = MilestoneDetector.newlyAchieved(cov(40001), 0, emptySet()).map { it.id }
        assertTrue(Milestone.FIRST_BOOK in m && Milestone.NEW_TESTAMENT in m && Milestone.OLD_TESTAMENT !in m)
    }

    @Test fun wholeBibleAndFiringOnlyOnce() {
        val all = MilestoneDetector.newlyAchieved(cov(1001, 1002, 40001), 0, emptySet())
        assertTrue(all.any { it.id == Milestone.WHOLE_BIBLE })
        val again = MilestoneDetector.newlyAchieved(cov(1001, 1002, 40001), 0, all.map { it.id }.toSet())
        assertTrue(again.isEmpty())
    }

    @Test fun streakMilestones() {
        val m = MilestoneDetector.newlyAchieved(cov(), 31, emptySet()).map { it.id }
        assertEquals(listOf("streak_7", "streak_30"), m)
        assertTrue(MilestoneDetector.newlyAchieved(cov(), 365, emptySet()).any { it.id == "streak_365" })
    }
}

class ReadingTrackerTest {
    private val ref = ChapterRef(43, 11)
    private val meta = ReadingTracker.ChapterMeta(verseCount = 10, wordCount = 460) // 2 minutes at 230 wpm
    private fun vis(a: Int, b: Int) = listOf(ReadingTracker.Visible(43, 11, a, b))
    private val lookup: (ChapterRef) -> ReadingTracker.ChapterMeta? = { if (it == ref) meta else null }

    private fun run(t: ReadingTracker, from: Long, seconds: Int, v: List<ReadingTracker.Visible>): List<ChapterRef> {
        val read = ArrayList<ChapterRef>()
        for (i in 1..seconds) read += t.tick(from + i * 1000L, v, lookup).newlyRead
        return read
    }

    @Test fun halfTheEstimatedTimeOnAllVersesMarksRead() {
        val t = ReadingTracker()
        assertTrue(run(t, 0, 59, vis(1, 9)).isEmpty())
        assertEquals(listOf(ref), run(t, 59_000, 2, vis(1, 9))) // 60 s = 50% of 120 s
    }

    @Test fun readOnlyOnce() {
        val t = ReadingTracker()
        assertEquals(1, run(t, 0, 200, vis(1, 10)).size)
    }

    @Test fun skimmingPastWithoutSeeingVersesNeverCounts() {
        val t = ReadingTracker()
        assertTrue(run(t, 0, 300, vis(1, 3)).isEmpty())
    }

    @Test fun reachingTheEndWithTwentySecondsAndAQuarterOfTheTimeCounts() {
        val t = ReadingTracker(ReadingTracker.Config(endDwellFraction = 0.1))
        run(t, 0, 5, vis(1, 8))
        val read = run(t, 5_000, 20, vis(5, 10))
        assertEquals(listOf(ref), read) // 25 s total, last verse reached, 10% of 120 s = 12 s
    }

    @Test fun fastFlickToTheEndDoesNotCount() {
        val t = ReadingTracker()
        run(t, 0, 3, vis(1, 5))
        assertTrue(run(t, 3_000, 5, vis(6, 10)).isEmpty())
    }

    @Test fun tinyChapterNeedsAtLeastTenSeconds() {
        val t = ReadingTracker()
        val tiny = ReadingTracker.ChapterMeta(2, 30)
        val reads = (1..12).flatMap { t.tick(it * 1000L, listOf(ReadingTracker.Visible(19, 117, 1, 2)), { tiny }).newlyRead }
        assertEquals(listOf(ChapterRef(19, 117)), reads)
    }

    @Test fun sessionAccumulatesSecondsAndVerseRange() {
        val t = ReadingTracker()
        run(t, 0, 30, vis(1, 5))
        val u = t.tick(31_000, vis(4, 7), lookup)
        val s = u.session!!
        assertEquals(31, s.seconds)
        assertEquals(43011001, s.verseStart)
        assertEquals(43011007, s.verseEnd)
        assertEquals(1_000, s.startMs - 0 + 0) // first tick at 1 s
    }

    @Test fun longGapStartsANewSession() {
        val t = ReadingTracker()
        run(t, 0, 10, vis(1, 5))
        val u = t.tick(10_000 + 6 * 60_000L, vis(1, 5), lookup)
        assertNotNull(u.closed)
        assertEquals(10, u.closed!!.seconds)
        assertEquals(1, u.session!!.seconds)
        assertEquals(10_000 + 6 * 60_000L, u.session!!.startMs)
    }

    @Test fun shortPauseKeepsTheSessionButDoesNotCountTheGap() {
        val t = ReadingTracker()
        run(t, 0, 10, vis(1, 5))
        val u = t.tick(10_000 + 60_000L, vis(1, 5), lookup) // resumed after 60 s paused
        assertNull(u.closed)
        assertEquals(11, u.session!!.seconds)
    }

    @Test fun endSessionReturnsTheSnapshot() {
        val t = ReadingTracker()
        run(t, 0, 5, vis(1, 5))
        assertEquals(5, t.endSession()!!.seconds)
        assertNull(t.current())
    }
}
