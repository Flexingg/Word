package app.word.feature.memory

import app.word.core.data.MemoryCard
import app.word.core.model.memory.ReviewRating

/** What a review session has done so far, for the summary at the end. */
data class SessionSummary(
    val reviewed: Int = 0,
    val byRating: Map<ReviewRating, Int> = emptyMap(),
    val newCards: Int = 0,
    val startedAt: Long = 0,
    val endedAt: Long = 0,
) {
    /** Share of reviews that were remembered (anything but Again), 0..1. */
    val recalled: Float get() = if (reviewed == 0) 0f else 1f - (byRating[ReviewRating.AGAIN] ?: 0).toFloat() / reviewed

    val minutes: Int get() = ((endedAt - startedAt) / 60_000).toInt()

    fun plus(rating: ReviewRating, wasNew: Boolean, now: Long) = copy(
        reviewed = reviewed + 1,
        byRating = byRating + (rating to ((byRating[rating] ?: 0) + 1)),
        newCards = newCards + if (wasNew) 1 else 0,
        endedAt = now,
    )
}

/**
 * The cards still to show in one sitting. A graded card that comes due again within [LEARN_AHEAD_MS] (a learning step)
 * goes back into the queue behind the cards that are due before it, so a missed verse returns within the session.
 */
class ReviewQueue(cards: List<MemoryCard>) {
    private val queue = ArrayDeque(cards)

    fun snapshot() = queue.toList()

    val current: MemoryCard? get() = queue.firstOrNull()
    val remaining: Int get() = queue.size

    /** Drops the current card without grading it (its catechism or item is gone). */
    fun skip() { queue.removeFirstOrNull() }

    /** Drops the current card, and re-queues [updated] when it falls due again soon. */
    fun answered(updated: MemoryCard, now: Long) {
        queue.removeFirstOrNull()
        if (updated.schedule.due <= now + LEARN_AHEAD_MS) {
            val at = queue.indexOfFirst { it.isNew || it.schedule.due > updated.schedule.due }
            queue.add(if (at < 0) queue.size else at, updated)
        }
    }

    companion object {
        const val LEARN_AHEAD_MS = 20 * 60_000L
    }
}
