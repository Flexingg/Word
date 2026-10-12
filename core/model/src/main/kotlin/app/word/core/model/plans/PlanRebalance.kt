package app.word.core.model.plans

import app.word.core.model.ChapterRef

/**
 * Catch-up options for a plan that fell behind. Both return a new [Plan]; days before today keep their numbers
 * (missed ones become empty "moved" days, so history and progress rows stay valid) and nothing is lost.
 */
object PlanRebalance {
    private fun dayOf(day: Int, chapters: List<ChapterRef>, bookName: (Int) -> String) =
        PlanDay(day, PlanReferences.sections(chapters, bookName))

    /**
     * "Spread missed readings over the remaining days": the chapters of missed days plus the chapters of the
     * not-yet-done days from [todayDay] on are redistributed, evenly by [weight], over those same open days. The
     * end date does not change. If no open day is left (the plan's end has passed), this falls back to
     * [shiftEndDate].
     */
    fun spread(
        plan: Plan,
        completed: Set<Int>,
        todayDay: Int,
        bookName: (Int) -> String,
        weight: (ChapterRef) -> Double = { 1.0 },
    ): Plan {
        val missed = PlanSchedule.missedDays(plan, completed, todayDay)
        if (missed.isEmpty()) return plan
        val open = plan.days.filter { it.day >= todayDay && it.day !in completed && !it.isEmpty }
        if (open.isEmpty()) return shiftEndDate(plan, completed, todayDay, bookName)
        val pool = missed.flatMap { plan.day(it)!!.chapters } + open.flatMap { it.chapters }
        val groups = PlanSplitter.split(pool, open.size, weight)
        val byDay = HashMap<Int, PlanDay>()
        open.forEachIndexed { i, d ->
            // If there are fewer chapters than open days, trailing open days become empty.
            byDay[d.day] = dayOf(d.day, groups.getOrElse(i) { emptyList() }, bookName)
        }
        return plan.copy(days = plan.days.map { d ->
            when {
                d.day in missed -> PlanDay(d.day, emptyList())
                else -> byDay[d.day] ?: d
            }
        })
    }

    /**
     * "Shift my end date": missed days are done first, starting on [todayDay], and every later day moves back by
     * as many days as needed. Days already completed ahead of time keep their place. The plan gets longer.
     */
    fun shiftEndDate(plan: Plan, completed: Set<Int>, todayDay: Int, bookName: (Int) -> String): Plan {
        val missed = PlanSchedule.missedDays(plan, completed, todayDay)
        if (missed.isEmpty()) return plan
        val queue = ArrayDeque<List<ChapterRef>>()
        missed.forEach { queue.addLast(plan.day(it)!!.chapters) }
        plan.days.filter { it.day >= todayDay && it.day !in completed && !it.isEmpty }.forEach { queue.addLast(it.chapters) }

        val keep = plan.days.filter { it.day < todayDay }.associateBy { it.day }.toMutableMap()
        missed.forEach { keep[it] = PlanDay(it, emptyList()) }
        val result = ArrayList<PlanDay>()
        for (d in plan.days.filter { it.day < todayDay }) result += keep.getValue(d.day)
        // Pad if todayDay is beyond the current plan end.
        var day = result.size + 1
        while (day < todayDay) { result += PlanDay(day, emptyList()); day++ }
        val future = plan.days.filter { it.day >= todayDay }.associateBy { it.day }
        day = todayDay
        while (queue.isNotEmpty() || day <= plan.totalDays) {
            val existing = future[day]
            if (existing != null && (day in completed)) {
                result += existing // read ahead: stays put
            } else if (queue.isNotEmpty()) {
                result += dayOf(day, queue.removeFirst(), bookName)
            } else {
                result += PlanDay(day, emptyList())
            }
            day++
        }
        // Trailing empty days add nothing; trim them (but never below the original length).
        while (result.size > plan.totalDays && result.last().isEmpty) result.removeAt(result.lastIndex)
        return plan.copy(days = result)
    }
}
