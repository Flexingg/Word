package app.word.core.model.habit

/** A gentle moment of celebration. Each fires once; the ids are stored when achieved. */
data class Milestone(val id: String, val title: String, val message: String) {
    companion object {
        const val FIRST_CHAPTER = "first_chapter"
        const val FIRST_BOOK = "first_book"
        const val OLD_TESTAMENT = "old_testament"
        const val NEW_TESTAMENT = "new_testament"
        const val WHOLE_BIBLE = "whole_bible"
        fun streak(days: Int) = "streak_$days"

        val STREAK_DAYS = listOf(7, 30, 100, 365)

        val ALL: List<Milestone> = listOf(
            Milestone(FIRST_CHAPTER, "First chapter", "You finished your first chapter. Every journey starts with one."),
            Milestone(FIRST_BOOK, "First book complete", "A whole book of the Bible, read or heard. Well done."),
            Milestone(OLD_TESTAMENT, "Old Testament complete", "All 929 chapters of the Old Testament. What a journey."),
            Milestone(NEW_TESTAMENT, "New Testament complete", "All 260 chapters of the New Testament. Beautiful."),
            Milestone(WHOLE_BIBLE, "The whole Bible", "Every chapter, cover to cover. Thanks be to God."),
            Milestone(streak(7), "7 days in the Word", "A full week, one day after another."),
            Milestone(streak(30), "30 days in the Word", "A month of showing up. That is a real rhythm."),
            Milestone(streak(100), "100 days in the Word", "A hundred days. The habit is yours now."),
            Milestone(streak(365), "A year in the Word", "365 days. Quietly, faithfully, all year."),
        )

        fun byId(id: String): Milestone? = ALL.firstOrNull { it.id == id }
    }
}

object MilestoneDetector {
    /**
     * Milestones reached by the current [coverage] and [longestStreak] that are not in [achieved] yet.
     * "Completed" means every chapter was read or listened.
     */
    fun newlyAchieved(coverage: Coverage, longestStreak: Int, achieved: Set<String>): List<Milestone> {
        val reached = LinkedHashSet<String>()
        if (coverage.whole.any >= 1) reached += Milestone.FIRST_CHAPTER
        if (coverage.books.any { it.totals.complete }) reached += Milestone.FIRST_BOOK
        if (coverage.oldTestament.complete) reached += Milestone.OLD_TESTAMENT
        if (coverage.newTestament.complete) reached += Milestone.NEW_TESTAMENT
        if (coverage.whole.complete) reached += Milestone.WHOLE_BIBLE
        for (d in Milestone.STREAK_DAYS) if (longestStreak >= d) reached += Milestone.streak(d)
        return Milestone.ALL.filter { it.id in reached && it.id !in achieved }
    }
}
