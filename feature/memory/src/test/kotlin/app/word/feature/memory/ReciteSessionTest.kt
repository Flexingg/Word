package app.word.feature.memory

import app.word.core.data.CatechismItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReciteSessionTest {
    private val items = listOf(CatechismItem("c", 3, "Q3?", "A3"), CatechismItem("a", 1, "Q1?", "A1"), CatechismItem("b", 2, "Q2?", "A2"))

    @Test fun goesThroughTheQuestionsInNumberOrder() {
        var s = ReciteSession.of(items)
        assertEquals(listOf(1, 2, 3), s.items.map { it.number })
        assertEquals("a", s.current!!.id)
        s = s.reveal().mark(true)
        assertEquals("b", s.current!!.id); assertFalse(s.revealed)
        s = s.reveal().mark(false).reveal().mark(true)
        assertTrue(s.finished); assertNull(s.current)
        assertEquals(listOf("a", "c"), s.right); assertEquals(listOf("b"), s.missed); assertEquals(3, s.answered)
    }

    @Test fun anAnswerCannotBeMarkedBeforeItIsShown() {
        val s = ReciteSession.of(items)
        assertEquals(s, s.mark(true))
        assertEquals(0, s.mark(false).answered)
    }

    @Test fun markingOrRevealingAfterTheEndDoesNothing() {
        val done = ReciteSession.of(items.take(1)).reveal().mark(true)
        assertEquals(done, done.reveal()); assertEquals(done, done.mark(false))
    }

    @Test fun retryMissedRunsOnlyThoseQuestions() {
        var s = ReciteSession.of(items)
        s = s.reveal().mark(false).reveal().mark(true).reveal().mark(false)
        val again = s.retryMissed()
        assertEquals(listOf(1, 3), again.items.map { it.number }); assertEquals(0, again.index)
        assertTrue(ReciteSession.of(items).reveal().mark(true).retryMissed().items.isEmpty())
    }

    @Test fun canStartFromAQuestion() {
        assertEquals(listOf(2, 3), ReciteSession.of(items, fromNumber = 2).items.map { it.number })
    }
}
