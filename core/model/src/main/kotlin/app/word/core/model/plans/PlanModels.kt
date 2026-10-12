package app.word.core.model.plans

import app.word.core.model.ChapterRef
import java.time.LocalDate

/** One reading in a plan day, e.g. label "Old Testament", reference "Genesis 1-3". */
data class PlanSection(val label: String, val reference: String, val chapters: List<ChapterRef>)

data class PlanDay(val day: Int, val sections: List<PlanSection>) {
    val chapters: List<ChapterRef> get() = sections.flatMap { it.chapters }

    /** A day whose readings were moved elsewhere by a catch-up; it is never due. */
    val isEmpty: Boolean get() = sections.isEmpty()
}

data class Plan(
    val id: String,
    val name: String,
    val description: String,
    val icon: String,
    val days: List<PlanDay>,
    val startMode: String = "subscription",
    val custom: Boolean = false,
) {
    val totalDays: Int get() = days.size
    fun day(n: Int): PlanDay? = days.getOrNull(n - 1)?.takeIf { it.day == n } ?: days.firstOrNull { it.day == n }
    val allChapters: List<ChapterRef> get() = days.flatMap { it.chapters }
}

/** A subscription: plan + the date its day 1 falls on. */
data class PlanSubscription(val planId: String, val startDate: LocalDate)

/** What a day of a subscribed plan looks like right now. */
enum class DayStatus { DONE, TODAY, MISSED, UPCOMING, MOVED }
