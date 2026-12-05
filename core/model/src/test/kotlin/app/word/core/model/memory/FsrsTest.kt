package app.word.core.model.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsTest {
    private val fsrs = Fsrs()
    private val t0 = 1_767_258_000_000L // 2026-01-01T09:00:00Z
    private val minute = 60_000L

    private fun newCard() = FsrsCard(due = t0)

    @Test fun firstReviewsUseTheLearningStepsThenGraduate() {
        val first = fsrs.review(newCard(), ReviewRating.GOOD, t0)
        assertEquals(CardState.LEARNING, first.state)
        assertEquals(t0 + 10 * minute, first.due) // 1 min step done, next is 10 min
        val second = fsrs.review(first, ReviewRating.GOOD, first.due)
        assertEquals(CardState.REVIEW, second.state)
        assertEquals(2 * DAY_MS, second.due - first.due)
    }

    @Test fun againRestartsTheLearningSteps() {
        val first = fsrs.review(newCard(), ReviewRating.GOOD, t0)
        val again = fsrs.review(first, ReviewRating.AGAIN, first.due)
        assertEquals(CardState.LEARNING, again.state)
        assertEquals(minute, again.due - first.due)
    }

    @Test fun easyGraduatesAtOnce() {
        val easy = fsrs.review(newCard(), ReviewRating.EASY, t0)
        assertEquals(CardState.REVIEW, easy.state)
        assertEquals(8, (easy.due - t0) / DAY_MS) // S0(easy) = 8.2956 days
    }

    @Test fun hardOnTheFirstStepWaitsBetweenTheTwoSteps() {
        val hard = fsrs.review(newCard(), ReviewRating.HARD, t0)
        assertEquals(CardState.LEARNING, hard.state)
        assertEquals(0, hard.step)
        assertEquals(t0 + (1 * minute + 10 * minute) / 2, hard.due)
    }

    @Test fun initialValuesMatchThePublishedWeights() {
        val expected = mapOf(ReviewRating.AGAIN to 0.212, ReviewRating.HARD to 1.2931, ReviewRating.GOOD to 2.3065, ReviewRating.EASY to 8.2956)
        for ((rating, s) in expected) assertEquals(s, fsrs.review(newCard(), rating, t0).stability, 1e-9)
        assertEquals(2.1181, fsrs.review(newCard(), ReviewRating.GOOD, t0).difficulty, 1e-3)
        assertEquals(1.0, fsrs.review(newCard(), ReviewRating.EASY, t0).difficulty, 1e-9)
    }

    /**
     * A review history replayed at each due time. The expected stabilities and intervals were worked out independently
     * from the FSRS-6 formulas (see [Fsrs]) with the default weights and 90% retention.
     */
    @Test fun replayOfAKnownSequenceGivesTheReferenceIntervals() {
        var card = newCard()
        var now = t0
        fun review(rating: ReviewRating): FsrsCard {
            card = fsrs.review(card, rating, now)
            now = card.due
            return card
        }

        review(ReviewRating.GOOD)
        review(ReviewRating.GOOD)
        assertEquals(CardState.REVIEW, card.state)
        val intervals = ArrayList<Long>()
        intervals += (card.due - card.lastReview!!) / DAY_MS
        repeat(4) {
            review(ReviewRating.GOOD)
            intervals += (card.due - card.lastReview!!) / DAY_MS
        }
        assertEquals(listOf(2L, 11L, 46L, 163L, 498L), intervals)
        assertTrue("intervals only grow while every review is Good", intervals.zipWithNext().all { (a, b) -> b > a })
        assertEquals(497.88, card.stability, 0.01)
        assertEquals(2.084, card.difficulty, 0.001)

        // Forgetting drops the card to relearning and shrinks its stability sharply, but not to zero.
        review(ReviewRating.AGAIN)
        assertEquals(CardState.RELEARNING, card.state)
        assertEquals(1, card.lapses)
        assertEquals(6.89, card.stability, 0.01)
        assertEquals(10 * minute, card.due - card.lastReview!!)
        review(ReviewRating.GOOD)
        assertEquals(CardState.REVIEW, card.state)
        assertEquals(7L, (card.due - card.lastReview!!) / DAY_MS)

        val afterHard = review(ReviewRating.GOOD).let { (it.due - it.lastReview!!) / DAY_MS }
        assertEquals(17L, afterHard)
        review(ReviewRating.HARD)
        assertEquals(29L, (card.due - card.lastReview!!) / DAY_MS)
        review(ReviewRating.EASY)
        assertEquals(76L, (card.due - card.lastReview!!) / DAY_MS)
        assertEquals(11, card.reps)
    }

    @Test fun harderGradesNeverScheduleLaterThanEasierOnes() {
        var card = fsrs.review(fsrs.review(newCard(), ReviewRating.GOOD, t0), ReviewRating.GOOD, t0 + 10 * minute)
        var now = card.due
        repeat(6) {
            val p = fsrs.preview(card, now)
            val due = ReviewRating.entries.map { p.getValue(it).due }
            assertTrue("$due", due.zipWithNext().all { (a, b) -> a <= b })
            card = p.getValue(ReviewRating.GOOD)
            now = card.due
        }
    }

    @Test fun reviewingEarlyGrowsStabilityLessThanOnTime() {
        val base = fsrs.review(fsrs.review(newCard(), ReviewRating.GOOD, t0), ReviewRating.GOOD, t0 + 10 * minute)
        val early = fsrs.review(base, ReviewRating.GOOD, base.lastReview!! + DAY_MS)
        val onTime = fsrs.review(base, ReviewRating.GOOD, base.due)
        assertTrue(early.stability < onTime.stability)
    }

    @Test fun retrievabilityIsNinetyPercentAtTheStabilityInDays() {
        val card = fsrs.review(fsrs.review(newCard(), ReviewRating.GOOD, t0), ReviewRating.GOOD, t0 + 10 * minute)
        val days = 11L
        val r = fsrs.retrievability(card.copy(stability = days.toDouble()), card.lastReview!! + days * DAY_MS)
        assertEquals(0.9, r, 1e-9)
        assertEquals(0.0, fsrs.retrievability(newCard(), t0), 0.0)
    }

    @Test fun sameDayReviewsUseTheShortTermFormula() {
        val review = fsrs.review(fsrs.review(fsrs.review(newCard(), ReviewRating.EASY, t0), ReviewRating.GOOD, t0 + 1_000), ReviewRating.GOOD, t0 + 2_000)
        // Good the same day never lowers stability
        assertTrue(review.stability >= 8.2956)
    }

    @Test fun intervalsAreCappedAndNeverBelowOneDay() {
        assertEquals(1, fsrs.intervalDays(0.001))
        assertEquals(36_500, fsrs.intervalDays(1e9))
    }
}
