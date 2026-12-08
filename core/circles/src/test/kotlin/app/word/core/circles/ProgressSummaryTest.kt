package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressSummaryTest {
    private fun inputs(chapters: List<String> = emptyList(), plan: String? = null, day: Int? = null, planDone: Boolean = false, streak: Int = 4, done: Boolean = false) =
        ProgressInputs(streak, done, chapters, plan, day, planDone)

    @Test fun oneChapterIsTheLabel() {
        val s = buildProgressSummary(inputs(listOf("John 3"), done = true))
        assertEquals("John 3", s.todayLabel); assertEquals(4, s.streak); assertEquals(true, s.todayDone)
    }

    @Test fun severalChaptersCountTheRest() {
        assertEquals("John 3 +2", buildProgressSummary(inputs(listOf("John 3", "John 4", "John 5"))).todayLabel)
        assertEquals("John 3", buildProgressSummary(inputs(listOf("John 3", "John 3"))).todayLabel)
    }

    @Test fun planDayLabelWhenNothingElseAndDayIsDone() {
        assertEquals("Plan day 12", buildProgressSummary(inputs(plan = "Gospels", day = 12, planDone = true)).todayLabel)
        assertEquals("", buildProgressSummary(inputs(plan = "Gospels", day = 12, planDone = false)).todayLabel)
    }

    @Test fun planFieldsOnlyWithAPlan() {
        val s = buildProgressSummary(inputs(plan = "Gospels", day = 12))
        assertEquals("Gospels", s.planName); assertEquals(12, s.planDay)
        val none = buildProgressSummary(inputs(day = 3))
        assertNull(none.planName); assertNull(none.planDay)
    }

    @Test fun capsAndNegativeStreak() {
        val s = buildProgressSummary(inputs(listOf("x".repeat(200)), plan = "p".repeat(200), day = 1, streak = -2))
        assertEquals(80, s.todayLabel.length); assertEquals(80, s.planName!!.length); assertEquals(0, s.streak)
    }

    @Test fun blankPlanNameIsNull() {
        assertNull(buildProgressSummary(inputs(plan = "  ", day = 2)).planName)
    }
}
