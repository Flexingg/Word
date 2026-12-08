package app.word.feature.memory

import app.word.core.data.CatechismItem

/**
 * Recite mode: the questions of a catechism in order, one at a time. Reveal the answer, then mark yourself right or
 * wrong. Immutable, so the screen's state can hold it; [mark] returns the next state.
 */
data class ReciteSession(
    val items: List<CatechismItem>,
    val index: Int = 0,
    val revealed: Boolean = false,
    val right: List<String> = emptyList(),
    val missed: List<String> = emptyList(),
) {
    val current: CatechismItem? get() = items.getOrNull(index)
    val finished: Boolean get() = index >= items.size
    val answered: Int get() = right.size + missed.size

    fun reveal(): ReciteSession = if (finished) this else copy(revealed = true)

    /** Records the current question as right or wrong and moves on. Does nothing before the answer is shown or after the end. */
    fun mark(isRight: Boolean): ReciteSession {
        val item = current ?: return this
        if (!revealed) return this
        return copy(
            index = index + 1, revealed = false,
            right = if (isRight) right + item.id else right,
            missed = if (isRight) missed else missed + item.id,
        )
    }

    /** A new run over only the questions answered wrong this time. */
    fun retryMissed(): ReciteSession = ReciteSession(items.filter { it.id in missed })

    companion object {
        /** A run over [items] in number order, optionally starting at question [fromNumber]. */
        fun of(items: List<CatechismItem>, fromNumber: Int? = null): ReciteSession =
            ReciteSession(items.sortedBy { it.number }.filter { fromNumber == null || it.number >= fromNumber })
    }
}
