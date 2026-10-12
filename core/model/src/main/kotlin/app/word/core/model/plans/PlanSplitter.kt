package app.word.core.model.plans

import app.word.core.model.ChapterRef

enum class Balance { VERSES, MINUTES }

/** Splits an ordered chapter list into consecutive daily groups of about equal weight. */
object PlanSplitter {
    /**
     * Splits [chapters] (kept in order) into [days] non-empty groups whose total [weight] is as even as possible:
     * each boundary is placed where the running total comes closest to its ideal share. If there are fewer
     * chapters than days, one chapter per day is used (so fewer groups are returned). Zero or negative weights
     * count as 1 so a missing duration never creates an empty day.
     */
    fun split(chapters: List<ChapterRef>, days: Int, weight: (ChapterRef) -> Double): List<List<ChapterRef>> {
        if (chapters.isEmpty() || days <= 0) return emptyList()
        val n = chapters.size
        val d = minOf(days, n)
        val w = chapters.map { weight(it).takeIf { x -> x > 0 && x.isFinite() } ?: 1.0 }
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + w[i]
        val total = prefix[n]
        val cuts = IntArray(d + 1)
        cuts[d] = n
        for (k in 1 until d) {
            val target = total * k / d
            val lo = cuts[k - 1] + 1
            val hi = n - (d - k)
            var best = lo
            var bestErr = Double.MAX_VALUE
            for (c in lo..hi) {
                val err = kotlin.math.abs(prefix[c] - target)
                if (err < bestErr - 1e-9) { bestErr = err; best = c }
            }
            cuts[k] = best
        }
        return (0 until d).map { chapters.subList(cuts[it], cuts[it + 1]).toList() }
    }

    /** [perDay] chapters per day (the last day gets the remainder). */
    fun splitByCount(chapters: List<ChapterRef>, perDay: Int): List<List<ChapterRef>> {
        if (chapters.isEmpty() || perDay <= 0) return emptyList()
        return chapters.chunked(perDay)
    }

    fun daysForChaptersPerDay(chapterCount: Int, perDay: Int): Int =
        if (chapterCount <= 0 || perDay <= 0) 0 else (chapterCount + perDay - 1) / perDay

    /** Days between the start and end dates, inclusive. */
    fun daysBetween(start: java.time.LocalDate, end: java.time.LocalDate): Int =
        (java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1).toInt().coerceAtLeast(0)

    /** Builds a [Plan] from daily groups. */
    fun toPlan(
        id: String,
        name: String,
        description: String,
        icon: String,
        groups: List<List<ChapterRef>>,
        bookName: (Int) -> String,
        custom: Boolean = true,
    ): Plan = Plan(
        id, name, description, icon,
        groups.mapIndexed { i, g -> PlanDay(i + 1, PlanReferences.sections(g, bookName)) },
        custom = custom,
    )
}

/** Weights for [PlanSplitter]: verse counts or listening minutes with a verse-based fallback. */
object PlanWeights {
    /**
     * Minutes weight of a chapter: its audio duration, or (when the manifest lacks it) its verse count times
     * [msPerVerse], the average from chapters that do have audio, so both kinds mix sensibly.
     */
    fun minutes(verses: Int, durationMs: Long?, msPerVerse: Double): Double =
        if (durationMs != null && durationMs > 0) durationMs / 60_000.0 else verses * msPerVerse / 60_000.0

    fun averageMsPerVerse(samples: List<Pair<Int, Long>>): Double {
        val v = samples.sumOf { it.first.toLong() }
        val ms = samples.sumOf { it.second }
        return if (v <= 0 || ms <= 0) DEFAULT_MS_PER_VERSE else ms.toDouble() / v
    }

    /** About 9 seconds per verse of spoken text. */
    const val DEFAULT_MS_PER_VERSE = 9_000.0
}
