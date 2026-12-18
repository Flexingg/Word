package app.word.feature.memory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.CatechismRepository
import app.word.core.data.MemoryCard
import app.word.core.data.MemoryRepository
import app.word.core.model.ReferenceParser
import app.word.core.model.catechism.CatechismText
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
    /** For a catechism card: "Q1. What is the chief end of man?" ([reference] is then the catechism's title). */
    val front: String? = null,
) {
    val isCatechism: Boolean get() = front != null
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
    /** Catechisms that have cards, for the "review only this one" filter (id to title), and the one selected (null: all). */
    val filters: List<Pair<String, String>> = emptyList(),
    val filterId: String? = null,
)

@HiltViewModel
class MemoryReviewViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: MemoryRepository,
    private val catechisms: CatechismRepository,
    private val bible: BibleRepository,
) : ViewModel() {
    /** Review only this catechism's cards (null: verses and every catechism, the normal queue). */
    private var filterId: String? = handle["catechismId"]
    private var parser: ReferenceParser? = null

    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private var queue = ReviewQueue(emptyList())
    private var summary = SessionSummary()
    private var grading = false
    private data class Previous(val cards: List<MemoryCard>, val summary: SessionSummary, val at: Long)
    private var previous: Previous? = null
    val canUndo = MutableStateFlow(false)

    fun undo() {
        val last = previous ?: return
        if (grading) return
        grading = true
        viewModelScope.launch {
            try {
                if (repo.undo(last.cards.first(), last.at)) {
                    queue = ReviewQueue(last.cards)
                    summary = last.summary
                }
                previous = null
                canUndo.value = false
                showNext()
            } finally { grading = false }
        }
    }

    fun snooze() {
        val current = queue.current ?: return
        if (grading) return
        grading = true
        viewModelScope.launch {
            try {
                repo.snooze(current)
                previous = null
                canUndo.value = false
                queue.skip()
                showNext()
            } finally { grading = false }
        }
    }

    init { start() }

    /** Begins a fresh session with whatever is due now. */
    fun start() {
        if (grading) return
        previous = null
        canUndo.value = false
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            queue = ReviewQueue(repo.queue(now, filterId))
            summary = SessionSummary(startedAt = now, endedAt = now)
            showNext()
        }
    }

    /** Reviews only the cards of catechism [id], or everything again for null. */
    fun setFilter(id: String?) {
        if (grading || id == filterId) return
        filterId = id
        start()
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
                previous = Previous(queue.snapshot(), summary, now)
                canUndo.value = true
                summary = summary.plus(rating, wasNew = shown.card.isNew, now = now)
                queue.answered(updated, now)
                showNext()
            } finally {
                grading = false
            }
        }
    }

    /** Catechisms that have live cards, for the filter chips. */
    private suspend fun filterChoices(cards: List<MemoryCard>): List<Pair<String, String>> {
        val ids = cards.mapNotNull { it.catechismId }.distinct()
        return ids.mapNotNull { id -> catechisms.get(id)?.let { id to it.title } }.sortedBy { it.second.lowercase() }
    }

    private suspend fun showNext() {
        val all = repo.cards.first()
        val filters = filterChoices(all)
        // A stale filter (its catechism was deleted) falls back to everything.
        if (filterId != null && filters.none { it.first == filterId }) filterId = null
        var card = queue.current
        var face: Pair<app.word.core.data.Catechism, app.word.core.data.CatechismItem>? = null
        // A catechism card whose question was removed has nothing to show: leave it out.
        while (card != null && card.isCatechism) {
            face = catechisms.face(card)
            if (face != null) break
            queue.skip()
            card = queue.current
        }
        if (card == null) {
            val now = System.currentTimeMillis()
            val cards = all.filter { filterId == null || it.catechismId == filterId }
            val next = cards.filter { !it.isNew }.minOfOrNull { it.schedule.due }
            _state.value = ReviewUiState(
                loading = false,
                summary = summary.takeIf { it.reviewed > 0 },
                nothingDue = summary.reviewed == 0,
                deckSize = cards.size,
                nextDueIn = next?.let { IntervalFormat.format(it - now) },
                filters = filters, filterId = filterId,
            )
            return
        }
        val now = System.currentTimeMillis()
        val intervals = repo.preview(card, now).mapValues { (_, next) -> IntervalFormat.format(next.due - now) }
        val ui = if (face != null) {
            val (catechism, item) = face
            if (parser == null) parser = runCatching { bible.referenceParser() }.getOrNull()
            // Verse references in the answer stay visible as hints at every stage.
            ReviewCardUi(
                card = card, reference = catechism.title,
                parts = CatechismText.cloze(item.answerMd, card.clozeStage, seed = card.id, parser = parser),
                intervals = intervals, front = CatechismText.front(item.number, item.question),
            )
        } else {
            val verse = repo.verse(card)
            ReviewCardUi(card = card, reference = verse.reference, parts = ProgressiveCloze.render(verse.text, card.clozeStage, seed = card.id), intervals = intervals)
        }
        _state.value = ReviewUiState(loading = false, remaining = queue.remaining, card = ui, filters = filters, filterId = filterId)
    }
}
