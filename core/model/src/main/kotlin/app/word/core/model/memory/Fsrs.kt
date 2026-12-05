package app.word.core.model.memory

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong

/** How well a card was recalled; [value] is the 1-4 grade the FSRS formulas use. */
enum class ReviewRating(val value: Int) {
    AGAIN(1), HARD(2), GOOD(3), EASY(4);

    companion object {
        fun of(value: Int): ReviewRating? = entries.firstOrNull { it.value == value }
    }
}

enum class CardState(val id: Int) {
    NEW(0), LEARNING(1), REVIEW(2), RELEARNING(3);

    companion object {
        fun of(id: Int): CardState = entries.firstOrNull { it.id == id } ?: NEW
    }
}

/**
 * The scheduling state of one card. Times are epoch milliseconds, [stability] is in days, [difficulty] is 1..10.
 * A [CardState.NEW] card has no memory yet (stability 0).
 */
data class FsrsCard(
    val due: Long,
    val state: CardState = CardState.NEW,
    /** Index into the learning or relearning steps while the card is in one of those states. */
    val step: Int = 0,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val lastReview: Long? = null,
    val reps: Int = 0,
    val lapses: Int = 0,
) {
    /** Whole days since the last review as of [now], never negative; null for a card that was never reviewed. */
    fun elapsedDays(now: Long): Long? = lastReview?.let { ((now - it) / DAY_MS).coerceAtLeast(0) }
}

const val DAY_MS = 86_400_000L
private const val MINUTE_MS = 60_000L

/**
 * Tunables of [Fsrs]. The defaults are the published FSRS-6 parameters.
 *
 * @param weights the 21 model weights w0..w20
 * @param learningSteps delays of a new card's first reviews before it graduates to day-scale scheduling
 * @param relearningSteps delays after forgetting a graduated card
 */
data class FsrsParameters(
    val weights: List<Double> = DEFAULT_WEIGHTS,
    val desiredRetention: Double = 0.9,
    val learningSteps: List<Long> = listOf(1 * MINUTE_MS, 10 * MINUTE_MS),
    val relearningSteps: List<Long> = listOf(10 * MINUTE_MS),
    val maximumIntervalDays: Int = 36_500,
) {
    init {
        require(weights.size == DEFAULT_WEIGHTS.size) { "FSRS-6 takes ${DEFAULT_WEIGHTS.size} weights" }
        require(desiredRetention in 0.7..0.99) { "desired retention out of range" }
    }

    companion object {
        /** Default FSRS-6 weights, as shipped by py-fsrs 6.x (`DEFAULT_PARAMETERS`) and the Anki FSRS defaults. */
        val DEFAULT_WEIGHTS = listOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
    }
}

/**
 * FSRS-6, the Free Spaced Repetition Scheduler, as pure Kotlin: no clocks, no randomness, no storage.
 *
 * Algorithm: Jarrett Ye et al., "FSRS" (https://github.com/open-spaced-repetition/free-spaced-repetition-scheduler,
 * model description at https://github.com/open-spaced-repetition/fsrs4anki/wiki/The-Algorithm). The formulas, default
 * weights and step handling follow the MIT-licensed reference implementation py-fsrs 6.x (`fsrs/scheduler.py`),
 * except that interval fuzzing is left out so a button's previewed interval is exactly what pressing it schedules.
 *
 * - forgetting curve R(t, S) = (1 + F * t / S)^-w20, where F = 0.9^(-1/w20) - 1 so that R(S, S) = 0.9
 * - next interval = S / F * (r^(-1/w20) - 1) for desired retention r, in whole days, at least 1
 * - reviews less than a day after the previous one change stability by the short-term formula (w17..w19)
 *
 * Review of a [CardState.NEW] card starts the learning steps; a card graduates to [CardState.REVIEW] after the last
 * step (or on Easy), and a forgotten review card goes through the relearning steps.
 */
class Fsrs(val parameters: FsrsParameters = FsrsParameters()) {
    private val w = parameters.weights
    private val decay = -w[20]
    private val factor = 0.9.pow(1 / decay) - 1

    /** Probability of recalling [card] at [now] (0 for a card without memory). */
    fun retrievability(card: FsrsCard, now: Long): Double {
        if (card.stability <= 0.0 || card.lastReview == null) return 0.0
        return retrievability(card.elapsedDays(now) ?: 0, card.stability)
    }

    private fun retrievability(elapsedDays: Long, stability: Double) = (1 + factor * elapsedDays / stability).pow(decay)

    /** The card after being reviewed at [now] with [rating]. */
    fun review(card: FsrsCard, rating: ReviewRating, now: Long): FsrsCard {
        val grade = rating.value
        val elapsed = card.elapsedDays(now)
        var next = card.copy(lastReview = now, reps = card.reps + 1)

        // New and learning cards share the learning steps; a brand-new card simply has no memory to update yet.
        next = when {
            card.stability <= 0.0 -> next.copy(stability = w[grade - 1].coerceAtLeast(MIN_STABILITY), difficulty = initialDifficulty(grade))
            elapsed != null && elapsed < 1 -> next.copy(stability = shortTermStability(card.stability, grade), difficulty = nextDifficulty(card.difficulty, grade))
            else -> next.copy(
                stability = nextStability(card.difficulty, card.stability, retrievability(elapsed ?: 0, card.stability), grade),
                difficulty = nextDifficulty(card.difficulty, grade),
            )
        }

        return when (card.state) {
            CardState.NEW, CardState.LEARNING -> schedule(next, CardState.LEARNING, parameters.learningSteps, rating, now, card.step.takeIf { card.state == CardState.LEARNING } ?: 0)
            CardState.RELEARNING -> schedule(next, CardState.RELEARNING, parameters.relearningSteps, rating, now, card.step)
            CardState.REVIEW -> when {
                rating != ReviewRating.AGAIN -> graduate(next, now)
                parameters.relearningSteps.isEmpty() -> graduate(next.copy(lapses = card.lapses + 1), now)
                else -> next.copy(
                    state = CardState.RELEARNING, step = 0, lapses = card.lapses + 1,
                    due = now + parameters.relearningSteps[0],
                )
            }
        }
    }

    /** What each button would do right now, for showing the next interval on the buttons. */
    fun preview(card: FsrsCard, now: Long): Map<ReviewRating, FsrsCard> =
        ReviewRating.entries.associateWith { review(card, it, now) }

    // ----- steps ---------------------------------------------------------------------------------------------------

    private fun schedule(
        card: FsrsCard, state: CardState, steps: List<Long>, rating: ReviewRating, now: Long, step: Int,
    ): FsrsCard {
        if (steps.isEmpty() || (step >= steps.size && rating != ReviewRating.AGAIN)) return graduate(card, now)
        fun stay(newStep: Int, delay: Long) = card.copy(state = state, step = newStep, due = now + delay)
        return when (rating) {
            ReviewRating.AGAIN -> stay(0, steps[0])
            ReviewRating.HARD -> stay(
                step,
                when {
                    step == 0 && steps.size == 1 -> (steps[0] * 1.5).toLong()
                    step == 0 -> (steps[0] + steps[1]) / 2
                    else -> steps[step]
                },
            )
            ReviewRating.GOOD -> if (step + 1 >= steps.size) graduate(card, now) else stay(step + 1, steps[step + 1])
            ReviewRating.EASY -> graduate(card, now)
        }
    }

    private fun graduate(card: FsrsCard, now: Long) =
        card.copy(state = CardState.REVIEW, step = 0, due = now + intervalDays(card.stability) * DAY_MS)

    /** Whole days until retrievability falls to the desired retention (1 day at the least). */
    fun intervalDays(stability: Double): Long {
        val days = (stability / factor * (parameters.desiredRetention.pow(1 / decay) - 1)).roundToLong()
        return days.coerceIn(1, parameters.maximumIntervalDays.toLong())
    }

    // ----- the model -----------------------------------------------------------------------------------------------

    private fun initialDifficulty(grade: Int, clamp: Boolean = true): Double {
        val d = w[4] - exp(w[5] * (grade - 1)) + 1
        return if (clamp) d.coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY) else d
    }

    private fun nextDifficulty(difficulty: Double, grade: Int): Double {
        val delta = -w[6] * (grade - 3)
        val damped = difficulty + (10.0 - difficulty) * delta / 9.0
        // mean reversion towards the difficulty of an "Easy" first review
        return (w[7] * initialDifficulty(4, clamp = false) + (1 - w[7]) * damped).coerceIn(MIN_DIFFICULTY, MAX_DIFFICULTY)
    }

    private fun shortTermStability(stability: Double, grade: Int): Double {
        var increase = exp(w[17] * (grade - 3 + w[18])) * stability.pow(-w[19])
        if (grade >= ReviewRating.HARD.value) increase = increase.coerceAtLeast(1.0)
        return (stability * increase).coerceAtLeast(MIN_STABILITY)
    }

    private fun nextStability(difficulty: Double, stability: Double, retrievability: Double, grade: Int): Double {
        val next = if (grade == ReviewRating.AGAIN.value) {
            val longTerm = w[11] * difficulty.pow(-w[12]) * ((stability + 1).pow(w[13]) - 1) * exp((1 - retrievability) * w[14])
            minOf(longTerm, stability / exp(w[17] * w[18]))
        } else {
            val hardPenalty = if (grade == ReviewRating.HARD.value) w[15] else 1.0
            val easyBonus = if (grade == ReviewRating.EASY.value) w[16] else 1.0
            stability * (1 + exp(w[8]) * (11 - difficulty) * stability.pow(-w[9]) * (exp((1 - retrievability) * w[10]) - 1) * hardPenalty * easyBonus)
        }
        return next.coerceAtLeast(MIN_STABILITY)
    }

    private companion object {
        const val MIN_STABILITY = 0.001
        const val MIN_DIFFICULTY = 1.0
        const val MAX_DIFFICULTY = 10.0
    }
}
