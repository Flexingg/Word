package app.word.core.circles

/** What the app computes locally before it is written to `circles/{cid}/progress/{uid}` (without the timestamp). */
data class ProgressSummary(
    val streak: Int,
    val todayDone: Boolean,
    val todayLabel: String,
    val planName: String?,
    val planDay: Int?,
    /** Circle catechism id to memorized count, set only for a circle where the member shares their memory work. */
    val catechisms: Map<String, Int>? = null,
)

/** Plain inputs for [buildProgressSummary], so it can be tested without the database. */
data class ProgressInputs(
    val streak: Int,
    val todayDone: Boolean,
    /** Display names of the chapters read or listened to today, in the order they happened ("John 3"). */
    val todayChapters: List<String>,
    /** The active plan the user is on today, if any. */
    val planName: String?,
    val planDay: Int?,
    /** Whether the active plan's reading for today is complete. */
    val planDayDone: Boolean,
)

/**
 * Today's label: the chapter read ("John 3", "John 3 +2" for several), else "Plan day N" once that day is done, else
 * empty. Everything is trimmed to the contract caps.
 */
fun buildProgressSummary(i: ProgressInputs): ProgressSummary {
    val chapters = i.todayChapters.distinct()
    val label = when {
        chapters.size == 1 -> chapters[0]
        chapters.size > 1 -> "${chapters[0]} +${chapters.size - 1}"
        i.planDayDone && i.planDay != null -> "Plan day ${i.planDay}"
        else -> ""
    }
    return ProgressSummary(
        streak = i.streak.coerceAtLeast(0),
        todayDone = i.todayDone,
        todayLabel = label.take(Caps.TODAY_LABEL),
        planName = i.planName?.trim()?.takeIf { it.isNotEmpty() }?.take(Caps.PLAN_NAME),
        planDay = i.planDay?.takeIf { i.planName != null && it >= 1 },
    )
}
