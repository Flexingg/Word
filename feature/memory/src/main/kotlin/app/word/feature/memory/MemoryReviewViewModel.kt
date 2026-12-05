package app.word.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.MemoryCard
import app.word.core.data.MemoryRepository
import app.word.core.model.memory.ClozePart
import app.word.core.model.memory.ProgressiveCloze
import app.word.core.model.memory.ReviewRating
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The card on screen: its verse with blanks for the card's stage, what the learner has uncovered, and the buttons. */
data class ReviewCardUi(
    val card: MemoryCard,
    val reference: String,
    val parts: List<ClozePart>,
    /** Indices into [parts] the learner tapped open. */
    val revealed: Set<Int> = emptySet(),
    val allRevealed: Boolean = false,
    /** Next interval under each grade button, e.g. "10m", "3d". */
    val intervals: Map<ReviewRating, String> = emptyMap(),
) {
    val hasBlanks: Boolean get() = parts.any { it.hidden }
    fun isCovered(index: Int): Boolean = parts[index].hidden && !allRevealed && index !in revealed
}

data class ReviewUiState(
    val loading: Boolean = true,
    val card: ReviewCardUi? = null,
    val remaining: Int = 0,
    /** Set when the queue ran out after at least one review. */
    val summary: SessionSummary? = null,
    /** Nothing was due when the session opened. */
    val nothingDue: Boolean = false,
    val deckSize: Int = 0,
    /** When the next card falls due, e.g. "3h", if nothing is due now. */
    val nextDueIn: String? = null,
)

@HiltViewModel
class MemoryReviewViewModel @Inject constructor(
    private val repo: MemoryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private var queue = ReviewQueue(emptyList())
    private var summary = SessionSummary()
    private var grading = false

    init { start() }

    /** Begins a fresh session with whatever is due now. */
    fun start() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            queue = ReviewQueue(repo.queue(now))
            summary = SessionSummary(startedAt = now, endedAt = now)
            showNext()
        }
    }

    fun reveal(index: Int) = update { it.copy(revealed = it.revealed + index) }

    fun revealAll() = update { it.copy(allRevealed = true) }

    private fun update(change: (ReviewCardUi) -> ReviewCardUi) =
        _state.update { s -> s.card?.let { s.copy(card = change(it)) } ?: s }

    fun grade(rating: ReviewRating) {
        val shown = _state.value.card ?: return
        if (grading) return
        grading = true
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val updated = repo.review(shown.card, rating, now)
                summary = summary.plus(rating, wasNew = shown.card.isNew, now = now)
                queue.answered(updated, now)
                showNext()
            } finally {
                grading = false
            }
        }
    }

    private suspend fun showNext() {
        val card = queue.current
        if (card == null) {
            val cards = repo.cards.first()
            val now = System.currentTimeMillis()
            val next = cards.filter { !it.isNew }.minOfOrNull { it.schedule.due }
            _state.value = ReviewUiState(
                loading = false,
                summary = summary.takeIf { it.reviewed > 0 },
                nothingDue = summary.reviewed == 0,
                deckSize = cards.size,
                nextDueIn = next?.let { IntervalFormat.format(it - now) },
            )
            return
        }
        val verse = repo.verse(card)
        val now = System.currentTimeMillis()
        _state.value = ReviewUiState(
            loading = false,
            remaining = queue.remaining,
            card = ReviewCardUi(
                card = card,
                reference = verse.reference,
                parts = ProgressiveCloze.render(verse.text, card.clozeStage, seed = card.id),
                intervals = repo.preview(card, now).mapValues { (_, next) -> IntervalFormat.format(next.due - now) },
            ),
        )
    }
}
