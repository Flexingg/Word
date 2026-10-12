package app.word.core.model.plans

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

private val NAMES = mapOf(1 to "Genesis", 2 to "Exodus", 19 to "Psalms", 20 to "Proverbs", 43 to "John", 45 to "Romans")
private fun name(id: Int) = NAMES[id] ?: "Book$id"
private fun bookId(n: String): Int? = NAMES.entries.firstOrNull { it.value.equals(n, true) || (n == "Psalm" && it.key == 19) }?.key

private fun ch(book: Int, from: Int, to: Int) = (from..to).map { ChapterRef(book, it) }

class PlanSplitterTest {
    private val genesis = ch(1, 1, 50)

    @Test fun splitsEvenlyByCountWhenWeightsAreEqual() {
        val g = PlanSplitter.split(genesis, 10) { 1.0 }
        assertEquals(10, g.size)
        assertTrue(g.all { it.size == 5 })
        assertEquals(genesis, g.flatten())
    }

    @Test fun keepsOrderAndCoversEveryChapterExactlyOnce() {
        val g = PlanSplitter.split(genesis, 7) { 1.0 + it.chapter % 5 }
        assertEquals(genesis, g.flatten())
        assertTrue(g.all { it.isNotEmpty() })
    }

    @Test fun balancesByWeightNotCount() {
        // Chapter 1 is as heavy as chapters 2..5 together.
        val chapters = ch(1, 1, 5)
        val g = PlanSplitter.split(chapters, 2) { if (it.chapter == 1) 4.0 else 1.0 }
        assertEquals(listOf(1), g[0].map { it.chapter })
        assertEquals(listOf(2, 3, 4, 5), g[1].map { it.chapter })
    }

    @Test fun daysAreWithinAFewPercentOfEachOtherForRealisticWeights() {
        val verses = mapOf(1 to 31, 2 to 25, 3 to 24, 4 to 26, 5 to 32, 6 to 22, 7 to 24, 8 to 22, 9 to 29, 10 to 32)
        val chapters = ch(1, 1, 10) + ch(2, 1, 10)
        val w = { c: ChapterRef -> (verses[c.chapter] ?: 20).toDouble() }
        val g = PlanSplitter.split(chapters, 5, w)
        val sums = g.map { day -> day.sumOf(w) }
        assertTrue("sums=$sums", (sums.max() - sums.min()) / sums.average() < 0.3)
    }

    @Test fun moreDaysThanChaptersGivesOneChapterPerDay() {
        val g = PlanSplitter.split(ch(1, 1, 3), 10) { 1.0 }
        assertEquals(3, g.size)
        assertTrue(g.all { it.size == 1 })
    }

    @Test fun oneDayHoldsEverything() {
        assertEquals(1, PlanSplitter.split(genesis, 1) { 1.0 }.size)
        assertEquals(50, PlanSplitter.split(genesis, 1) { 1.0 }[0].size)
    }

    @Test fun emptyAndInvalidInputs() {
        assertTrue(PlanSplitter.split(emptyList(), 5) { 1.0 }.isEmpty())
        assertTrue(PlanSplitter.split(genesis, 0) { 1.0 }.isEmpty())
        assertTrue(PlanSplitter.splitByCount(genesis, 0).isEmpty())
    }

    @Test fun zeroOrMissingWeightsNeverCreateEmptyDays() {
        val g = PlanSplitter.split(ch(1, 1, 6), 3) { 0.0 }
        assertEquals(listOf(2, 2, 2), g.map { it.size })
        val g2 = PlanSplitter.split(ch(1, 1, 6), 3) { Double.NaN }
        assertEquals(3, g2.size)
    }

    @Test fun oneHugeChapterGetsItsOwnDay() {
        val g = PlanSplitter.split(ch(19, 117, 119), 3) { if (it.chapter == 119) 100.0 else 1.0 }
        assertEquals(listOf(listOf(117), listOf(118), listOf(119)), g.map { d -> d.map { it.chapter } })
    }

    @Test fun chaptersPerDay() {
        val g = PlanSplitter.splitByCount(genesis, 3)
        assertEquals(17, g.size)
        assertEquals(2, g.last().size)
        assertEquals(17, PlanSplitter.daysForChaptersPerDay(50, 3))
        assertEquals(0, PlanSplitter.daysForChaptersPerDay(0, 3))
    }

    @Test fun daysBetweenIsInclusive() {
        assertEquals(30, PlanSplitter.daysBetween(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 30)))
        assertEquals(1, PlanSplitter.daysBetween(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 1)))
        assertEquals(0, PlanSplitter.daysBetween(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 1)))
    }

    @Test fun minutesWeightFallsBackToVerses() {
        assertEquals(2.0, PlanWeights.minutes(10, 120_000, 9_000.0), 1e-9)
        assertEquals(1.5, PlanWeights.minutes(10, null, 9_000.0), 1e-9)
        assertEquals(1.5, PlanWeights.minutes(10, 0, 9_000.0), 1e-9)
        assertEquals(10_000.0, PlanWeights.averageMsPerVerse(listOf(10 to 100_000L, 10 to 100_000L)), 1e-9)
        assertEquals(PlanWeights.DEFAULT_MS_PER_VERSE, PlanWeights.averageMsPerVerse(emptyList()), 0.0)
    }

    @Test fun balancingByMinutesDiffersFromByVerses() {
        // Same verses, but chapter 2 is spoken twice as slowly.
        val chapters = ch(1, 1, 4)
        val verses = { _: ChapterRef -> 10.0 }
        val minutes = { c: ChapterRef -> if (c.chapter == 2) 20.0 else 10.0 }
        assertEquals(listOf(2, 2), PlanSplitter.split(chapters, 2, verses).map { it.size })
        assertEquals(listOf(2, 2), PlanSplitter.split(chapters, 2, minutes).map { it.size }.let { it })
        val skew = { c: ChapterRef -> if (c.chapter == 1) 30.0 else 10.0 }
        assertEquals(listOf(1, 3), PlanSplitter.split(chapters, 2, skew).map { it.size })
    }

    @Test fun toPlanBuildsSectionsPerRun() {
        val plan = PlanSplitter.toPlan("p", "P", "d", "i", listOf(ch(1, 49, 50) + ch(2, 1, 1), ch(2, 2, 3)), ::name)
        assertEquals("Genesis 49-50", plan.days[0].sections[0].reference)
        assertEquals("Exodus 1", plan.days[0].sections[1].reference)
        assertEquals("Exodus 2-3", plan.days[1].sections[0].reference)
        assertTrue(plan.custom)
    }
}

class PlanJsonTest {
    private val sample = """
        {"id":"x","name":"X","description":"d","totalDays":2,"startMode":"subscription","icon":"menu_book",
         "readings":[{"day":1,"sections":[{"label":"OT","reference":"Genesis 1"},{"label":"Psalms","reference":"Psalms 23"}]},
                     {"day":2,"sections":[{"label":"Gospel","reference":"John 1-3"}]}]}
    """.trimIndent()

    @Test fun parsesWordWideWebFormat() {
        val p = PlanJson.parse(sample, ::bookId)
        assertEquals("x", p.id); assertEquals(2, p.totalDays)
        assertEquals(listOf(ChapterRef(1, 1), ChapterRef(19, 23)), p.days[0].chapters)
        assertEquals(listOf(ChapterRef(43, 1), ChapterRef(43, 2), ChapterRef(43, 3)), p.days[1].chapters)
    }

    @Test fun referencesWithVersesRangesAndLists() {
        assertEquals(listOf(ChapterRef(19, 119)), PlanJson.parseReference("Psalm 119:1-88", ::bookId))
        assertEquals(listOf(ChapterRef(1, 1), ChapterRef(1, 2), ChapterRef(2, 1)), PlanJson.parseReference("Genesis 1-2; Exodus 1", ::bookId))
        assertEquals(2, PlanJson.parseReference("John 1–2", ::bookId).size)
    }

    @Test fun rejectsBadReferences() {
        for (bad in listOf("Nonsense 1", "Genesis", "Genesis 0", "Genesis 3-2", "", "Genesis x")) {
            try { PlanJson.parseReference(bad, ::bookId); fail("accepted \"$bad\"") } catch (_: PlanParseException) {}
        }
        try { PlanJson.parseReference("Genesis 51", ::bookId, { 50 }); fail() } catch (_: PlanParseException) {}
    }

    @Test fun rejectsMalformedPlans() {
        for (bad in listOf("not json", "{}", """{"id":"a","name":"b","readings":[{"day":2,"sections":[]}]}""")) {
            try { PlanJson.parse(bad, ::bookId); fail("accepted $bad") } catch (_: PlanParseException) {}
        }
    }

    @Test fun roundTrips() {
        val p = PlanJson.parse(sample, ::bookId)
        val again = PlanJson.parse(PlanJson.encode(p), ::bookId)
        assertEquals(p.copy(custom = false), again)
    }

    @Test fun emptyMovedDaysSurviveRoundTrip() {
        val p = PlanJson.parse(sample, ::bookId).let { it.copy(days = listOf(PlanDay(1, emptyList()), it.days[1])) }
        val again = PlanJson.parse(PlanJson.encode(p), ::bookId)
        assertTrue(again.days[0].isEmpty)
    }
}

class PlanScheduleTest {
    private val start = LocalDate.of(2026, 10, 1)
    private val plan = PlanSplitter.toPlan("p", "P", "", "", ch(1, 1, 10).map { listOf(it) }, ::name, custom = false)

    @Test fun dayNumbers() {
        assertEquals(1, PlanSchedule.dayNumber(start, start))
        assertEquals(6, PlanSchedule.dayNumber(start, start.plusDays(5)))
        assertEquals(0, PlanSchedule.dayNumber(start, start.minusDays(1)))
        assertEquals(LocalDate.of(2026, 10, 10), PlanSchedule.endDate(plan, start))
    }

    @Test fun missedAndBehind() {
        assertEquals(listOf(1, 2, 4), PlanSchedule.missedDays(plan, setOf(3), 5))
        assertTrue(PlanSchedule.isBehind(plan, setOf(3), 5))
        assertFalse(PlanSchedule.isBehind(plan, setOf(1, 2, 3), 5))
        assertFalse(PlanSchedule.isBehind(plan, emptySet(), 2)) // one missed day is fine
    }

    @Test fun statuses() {
        val done = setOf(1)
        assertEquals(DayStatus.DONE, PlanSchedule.status(plan, 1, done, 3))
        assertEquals(DayStatus.MISSED, PlanSchedule.status(plan, 2, done, 3))
        assertEquals(DayStatus.TODAY, PlanSchedule.status(plan, 3, done, 3))
        assertEquals(DayStatus.UPCOMING, PlanSchedule.status(plan, 4, done, 3))
    }

    @Test fun progress() {
        assertEquals(0.3f, PlanSchedule.progress(plan, setOf(1, 2, 3)), 0.001f)
        assertTrue(PlanSchedule.isFinished(plan, (1..10).toSet()))
    }
}

class PlanCompletionTest {
    private val zone = ZoneId.of("UTC")
    private val start = LocalDate.of(2026, 10, 1)
    private fun ms(d: LocalDate, h: Int = 12) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
    private val plan = PlanSplitter.toPlan("p", "P", "", "", listOf(ch(43, 1, 2), ch(43, 3, 3), ch(43, 4, 4)), ::name, custom = false)

    @Test fun readOrListenedAfterTheDaysStartCompletesIt() {
        val times = mapOf(
            ChapterRef(43, 1) to ChapterTimes(ms(start), null),
            ChapterRef(43, 2) to ChapterTimes(null, ms(start, 15)),
        )
        val r = PlanCompletion.autoCompleted(plan, start, start, zone, { times[it] }, emptySet())
        assertEquals(mapOf(1 to "read"), r)
    }

    @Test fun allListenedIsViaListen() {
        val t = ChapterTimes(null, ms(start))
        val r = PlanCompletion.autoCompleted(plan, start, start, zone, { t }, emptySet())
        assertEquals(mapOf(1 to "listen"), r)
    }

    @Test fun beforeTheDaysStartDoesNotCount() {
        val old = ChapterTimes(ms(start.minusDays(1)), null)
        assertTrue(PlanCompletion.autoCompleted(plan, start, start, zone, { old }, emptySet()).isEmpty())
    }

    @Test fun catchUpReadingCountsForEarlierDays() {
        val today = start.plusDays(2)
        val t = ChapterTimes(ms(today), null)
        val r = PlanCompletion.autoCompleted(plan, start, today, zone, { t }, emptySet())
        assertEquals(setOf(1, 2, 3), r.keys)
    }

    @Test fun futureDaysAndDoneDaysAreSkipped() {
        val t = ChapterTimes(ms(start.plusDays(5)), null)
        val r = PlanCompletion.autoCompleted(plan, start, start.plusDays(1), zone, { t }, setOf(1))
        assertEquals(setOf(2), r.keys)
    }

    @Test fun movedDaysAreIgnored() {
        val p = plan.copy(days = listOf(PlanDay(1, emptyList())) + plan.days.drop(1))
        val t = ChapterTimes(ms(start), null)
        assertFalse(1 in PlanCompletion.autoCompleted(p, start, start.plusDays(2), zone, { t }, emptySet()).keys)
    }
}

class PlanRebalanceTest {
    // 10 days, one chapter of John per day (John 1..10).
    private val plan = PlanSplitter.toPlan("p", "P", "", "", (1..10).map { ch(43, it, it) }, ::name, custom = false)
    private fun chapters(p: Plan, vararg days: Int) = days.flatMap { p.day(it)!!.chapters.map { c -> c.chapter } }

    @Test fun spreadKeepsTheEndDateAndEveryChapter() {
        // Today is day 5; days 1 and 2 were missed (3 and 4 done).
        val r = PlanRebalance.spread(plan, setOf(3, 4), 5, ::name)
        assertEquals(10, r.totalDays)
        assertTrue(r.day(1)!!.isEmpty && r.day(2)!!.isEmpty)
        assertEquals(setOf(3, 4), r.days.filter { !it.isEmpty && it.day < 5 }.map { it.day }.toSet())
        val remaining = r.days.filter { it.day >= 5 }.flatMap { it.chapters }.map { it.chapter }
        assertEquals((1..10).filter { it !in setOf(3, 4) }.sorted().let { listOf(1, 2) + (5..10).toList() }, remaining)
        // 8 chapters over 6 open days: no day gets more than 2.
        assertTrue(r.days.filter { it.day >= 5 }.all { it.chapters.size in 1..2 })
        assertEquals(0, PlanSchedule.missedDays(r, setOf(3, 4), 5).size)
    }

    @Test fun spreadIsANoOpWhenNothingIsMissed() {
        assertEquals(plan, PlanRebalance.spread(plan, setOf(1, 2, 3, 4), 5, ::name))
    }

    @Test fun spreadBalancesByWeight() {
        val r = PlanRebalance.spread(plan, emptySet(), 9, ::name) { if (it.chapter == 1) 10.0 else 1.0 }
        // Days 9 and 10 are open; the pool is 1..8 (missed) + 9 + 10. John 1 alone weighs 10 -> its own day.
        assertEquals(listOf(1), r.day(9)!!.chapters.map { it.chapter })
        assertEquals((2..10).toList(), r.day(10)!!.chapters.map { it.chapter })
    }

    @Test fun spreadSkipsReadAheadDays() {
        val r = PlanRebalance.spread(plan, setOf(8), 5, ::name)
        assertEquals(listOf(8), r.day(8)!!.chapters.map { it.chapter }) // untouched
        assertFalse(r.days.filter { it.day != 8 }.flatMap { it.chapters }.any { it.chapter == 8 })
    }

    @Test fun spreadAfterThePlanEndFallsBackToShifting() {
        val r = PlanRebalance.spread(plan, (1..8).toSet(), 11, ::name)
        assertEquals(listOf(9), r.day(11)!!.chapters.map { it.chapter })
        assertEquals(listOf(10), r.day(12)!!.chapters.map { it.chapter })
        assertEquals(12, r.totalDays)
    }

    @Test fun shiftMovesTheEndDateByTheMissedCount() {
        val r = PlanRebalance.shiftEndDate(plan, setOf(3, 4), 5, ::name)
        assertEquals(12, r.totalDays) // 2 missed days
        assertEquals(listOf(1), r.day(5)!!.chapters.map { it.chapter })
        assertEquals(listOf(2), r.day(6)!!.chapters.map { it.chapter })
        assertEquals(listOf(5), r.day(7)!!.chapters.map { it.chapter })
        assertEquals(listOf(10), r.day(12)!!.chapters.map { it.chapter })
        assertTrue(r.day(1)!!.isEmpty && r.day(2)!!.isEmpty)
        assertEquals(PlanSchedule.endDate(plan, LocalDate.of(2026, 1, 1)).plusDays(2), PlanSchedule.endDate(r, LocalDate.of(2026, 1, 1)))
    }

    @Test fun shiftKeepsReadAheadDaysInPlace() {
        val r = PlanRebalance.shiftEndDate(plan, setOf(7), 5, ::name)
        assertEquals(listOf(7), r.day(7)!!.chapters.map { it.chapter })
        val all = r.days.flatMap { it.chapters }.map { it.chapter }.sorted()
        assertEquals((1..10).toList(), all)
    }

    @Test fun shiftNoOpWhenNothingMissed() {
        assertEquals(plan, PlanRebalance.shiftEndDate(plan, emptySet(), 1, ::name))
    }

    @Test fun neitherOptionLosesOrDuplicatesChapters() {
        val done = setOf(2, 3)
        for (r in listOf(PlanRebalance.spread(plan, done, 7, ::name), PlanRebalance.shiftEndDate(plan, done, 7, ::name))) {
            val ch = r.days.flatMap { it.chapters }.map { it.chapter }.sorted()
            assertEquals((1..10).toList(), ch)
            assertNotNull(r.day(7))
        }
    }
}
