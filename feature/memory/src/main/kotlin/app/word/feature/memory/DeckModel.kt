package app.word.feature.memory

import app.word.core.data.MemoryCard
import app.word.core.data.MemoryVerse
import app.word.core.model.memory.CardState

/** A card with the reference and text it shows. */
data class DeckItem(val card: MemoryCard, val reference: String, val text: String) {
    constructor(card: MemoryCard, verse: MemoryVerse) : this(card, verse.reference, verse.text)
}

enum class DeckFilter(val label: String) {
    ALL("All"), DUE("Due"), NEW("New"), LEARNING("Learning"), MATURE("Mature");

    fun matches(card: MemoryCard, now: Long): Boolean = when (this) {
        ALL -> true
        DUE -> !card.isNew && card.isDue(now)
        NEW -> card.isNew
        LEARNING -> !card.isNew && !card.isMature
        MATURE -> card.isMature
    }
}

object Deck {
    /** The items passing [filter] whose reference or text contains every word of [query] (ignoring case). */
    fun visible(items: List<DeckItem>, filter: DeckFilter, query: String, now: Long): List<DeckItem> {
        val words = query.lowercase().split(' ', '\t').filter { it.isNotBlank() }
        return items.filter { item ->
            filter.matches(item.card, now) && words.all { w ->
                item.reference.lowercase().contains(w) || item.text.lowercase().contains(w)
            }
        }
    }

    /** "New", "Due now", "Due in 3d", with the learning state spelled out for cards still in steps. */
    fun status(card: MemoryCard, now: Long): String = when {
        card.isNew -> "New"
        card.isDue(now) -> if (card.schedule.state == CardState.REVIEW) "Due now" else "Due now (${stateName(card.schedule.state)})"
        else -> "Due in " + IntervalFormat.format(card.schedule.due - now)
    }

    private fun stateName(state: CardState) = if (state == CardState.RELEARNING) "relearning" else "learning"

    /** Counts for the deck header. */
    data class Counts(val total: Int, val due: Int, val new: Int, val mature: Int)

    fun counts(cards: List<MemoryCard>, now: Long) = Counts(
        total = cards.size,
        due = cards.count { DeckFilter.DUE.matches(it, now) },
        new = cards.count { it.isNew },
        mature = cards.count { it.isMature },
    )
}
