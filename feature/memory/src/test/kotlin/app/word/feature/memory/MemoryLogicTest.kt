package app.word.feature.memory

import app.word.core.data.MemoryCard
import app.word.core.model.memory.CardState
import app.word.core.model.memory.DAY_MS
import app.word.core.model.memory.FsrsCard
import app.word.core.model.memory.ReviewRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryLogicTest {
    private val now = 1_000_000_000L
    private val minute = 60_000L

    private fun card(id: String, due: Long, state: CardState = CardState.REVIEW, stability: Double = 5.0) =
        MemoryCard(id, 1, 1, 0, 0, FsrsCard(due = due, state = state, stability = stability), 0)

    private fun item(card: MemoryCard, ref: String, text: String) = DeckItem(card, ref, text)

    @Test fun intervalsReadLikeAnki() {
        assertEquals("<1m", IntervalFormat.format(30_000))
        assertEquals("1m", IntervalFormat.format(minute))
        assertEquals("10m", IntervalFormat.format(10 * minute))
        assertEquals("3h", IntervalFormat.format(3 * 60 * minute + 5))
        assertEquals("1d", IntervalFormat.format(DAY_MS))
        assertEquals("3d", IntervalFormat.format(3 * DAY_MS))
        assertEquals("29d", IntervalFormat.format(29 * DAY_MS))
        assertEquals("1.3mo", IntervalFormat.format(40 * DAY_MS))
        assertEquals("2mo", IntervalFormat.format(61 * DAY_MS))
        assertEquals("1y", IntervalFormat.format(365 * DAY_MS))
        assertEquals("1.5y", IntervalFormat.format(550 * DAY_MS))
        assertEquals("<1m", IntervalFormat.format(-5))
    }

    @Test fun filtersSortCardsIntoDueNewLearningAndMature() {
        val due = card("due", now - 1)
        val later = card("later", now + DAY_MS)
        val fresh = card("fresh", now - 1, CardState.NEW, 0.0)
        val learning = card("learning", now + 5 * minute, CardState.LEARNING, 1.0)
        val mature = card("mature", now + 30 * DAY_MS, stability = 40.0)
        val all = listOf(due, later, fresh, learning, mature)
        fun ids(f: DeckFilter) = all.filter { f.matches(it, now) }.map { it.id }
        assertEquals(listOf("due", "fresh", "learning", "mature", "later").sorted(), ids(DeckFilter.ALL).sorted())
        assertEquals(listOf("due"), ids(DeckFilter.DUE))
        assertEquals(listOf("fresh"), ids(DeckFilter.NEW))
        assertEquals(listOf("due", "later", "learning"), ids(DeckFilter.LEARNING))
        assertEquals(listOf("mature"), ids(DeckFilter.MATURE))
        assertEquals(Deck.Counts(total = 5, due = 1, new = 1, mature = 1), Deck.counts(all, now))
    }

    @Test fun searchMatchesReferenceAndTextWordsInAnyOrder() {
        val items = listOf(
            item(card("a", now), "John 3:16", "For God so loved the world"),
            item(card("b", now), "Psalm 23:1", "The Lord is my shepherd"),
        )
        fun ids(q: String) = Deck.visible(items, DeckFilter.ALL, q, now).map { it.card.id }
        assertEquals(listOf("a", "b"), ids(""))
        assertEquals(listOf("a"), ids("john"))
        assertEquals(listOf("b"), ids("SHEPHERD lord"))
        assertEquals(listOf("a"), ids("loved john"))
        assertEquals(emptyList<String>(), ids("mercy"))
        assertEquals(listOf("a"), Deck.visible(items, DeckFilter.DUE, "world", now).map { it.card.id })
    }

    @Test fun statusSaysWhenACardIsDue() {
        assertEquals("New", Deck.status(card("n", now, CardState.NEW, 0.0), now))
        assertEquals("Due now", Deck.status(card("d", now - 5), now))
        assertEquals("Due now (learning)", Deck.status(card("l", now - 5, CardState.LEARNING), now))
        assertEquals("Due in 3d", Deck.status(card("f", now + 3 * DAY_MS), now))
    }

    @Test fun sessionQueueBringsALapsedCardBackBehindEarlierDueOnes() {
        val a = card("a", now - 3 * minute); val b = card("b", now - 2 * minute); val n = card("n", now, CardState.NEW, 0.0)
        val queue = ReviewQueue(listOf(a, b, n))
        assertEquals("a", queue.current!!.id)
        // "a" was graded Again and is due again in 1 minute: it returns after "b" but before the new card.
        queue.answered(a.copy(schedule = a.schedule.copy(due = now + minute)), now)
        assertEquals(listOf("b", "a", "n"), generateSequence { queue.current?.also { c -> queue.answered(c.copy(schedule = c.schedule.copy(due = now + DAY_MS)), now) } }.map { it.id }.toList())
    }

    @Test fun aCardDueTomorrowLeavesTheSession() {
        val a = card("a", now - minute)
        val queue = ReviewQueue(listOf(a))
        queue.answered(a.copy(schedule = a.schedule.copy(due = now + 2 * DAY_MS)), now)
        assertNull(queue.current)
        assertEquals(0, queue.remaining)
    }

    @Test fun summaryCountsRecallAndNewCards() {
        var s = SessionSummary(startedAt = now, endedAt = now)
        s = s.plus(ReviewRating.GOOD, wasNew = true, now = now + 2 * minute)
        s = s.plus(ReviewRating.AGAIN, wasNew = false, now = now + 3 * minute)
        s = s.plus(ReviewRating.EASY, wasNew = false, now = now + 5 * minute)
        s = s.plus(ReviewRating.GOOD, wasNew = false, now = now + 5 * minute)
        assertEquals(4, s.reviewed); assertEquals(1, s.newCards); assertEquals(0.75f, s.recalled, 1e-6f)
        assertEquals(2, s.byRating[ReviewRating.GOOD]); assertEquals(5, s.minutes)
        assertEquals(0f, SessionSummary().recalled, 0f)
    }

    @Test fun recallKeepsLaterWordsAligned() {
        val result = compareRecall("In the beginning, God", "in beginning GOD")
        assertEquals(listOf(true, false, true, true), result.map { it.correct })
        assertEquals("the", result[1].expected)
        assertEquals(null, compareRecall("one two", "one extra two")[1].expected)
        assertEquals(1, compareRecall("faith hope", "faith love").count { !it.correct })
    }
}
