package app.word.core.data

import app.word.core.model.memory.CardState
import app.word.core.model.memory.FsrsCard
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryQueueTest {
    private fun card(id: String, due: Long, state: CardState = CardState.REVIEW, created: Long = 0) =
        MemoryCard(id, 1, 1, created, created, FsrsCard(due = due, state = state), 0)

    @Test fun dueCardsComeMostOverdueFirstThenCappedNewCardsInAddedOrder() {
        val cards = listOf(
            card("future", due = 500), card("late", due = 50), card("early", due = 10),
            card("n2", due = 0, state = CardState.NEW, created = 2), card("n1", due = 0, state = CardState.NEW, created = 1),
            card("n3", due = 0, state = CardState.NEW, created = 3),
        )
        assertEquals(listOf("early", "late", "n1", "n2"), MemoryQueue.build(cards, now = 100, newAllowance = 2).map { it.id })
        assertEquals(listOf("early", "late"), MemoryQueue.build(cards, now = 100, newAllowance = 0).map { it.id })
    }

    @Test fun snoozedNewCardsWaitWithoutTakingAnAllowanceSlot() {
        val cards = listOf(card("later", 200, CardState.NEW), card("now", 90, CardState.NEW))
        assertEquals(listOf("now"), MemoryQueue.build(cards, 100, 1).map { it.id })
        assertEquals(2, MemoryQueue.build(cards, 200, 2).size)
    }
}
