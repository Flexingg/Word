package app.word.core.circles

/** Copies a personal prayer into a circle (P4): the circle request is text plus who it is for, linked back by `sourceId`. */
object PrayerShare {
    /** Title, then the details under it; capped to the contract's 2000 characters. */
    fun text(title: String, details: String): String {
        val t = title.trim()
        val d = details.trim()
        val joined = if (d.isEmpty()) t else if (t.isEmpty()) d else "$t\n\n$d"
        return joined.take(Caps.PRAYER_TEXT)
    }
}

/** One-line activity summaries (the contract renders `summary` as is, so the web shows exactly this). */
object ActivityText {
    private fun snippet(s: String, max: Int = 80): String {
        val one = s.trim().replace(Regex("\\s+"), " ")
        return if (one.length <= max) one else one.take(max - 1).trimEnd() + "…"
    }

    fun joined(name: String) = "$name joined the circle"
    fun prayer(name: String, text: String) = "$name added a prayer request: ${snippet(text)}"
    fun prayerUpdate(name: String, prayerText: String) = "$name posted an update on \"${snippet(prayerText, 50)}\""
    fun catechismShared(name: String, title: String) = "$name shared the ${snippet(title, 100)}"
    fun catechismUpdated(name: String, title: String) = "$name updated the ${snippet(title, 100)}"
    fun catechismOfWeek(name: String, number: Int, question: String) = "$name set the question of the week: Q$number. ${snippet(question, 100)}"
    fun answered(name: String, prayerText: String) = "Answered prayer: \"${snippet(prayerText, 60)}\" (marked by $name)"
}
