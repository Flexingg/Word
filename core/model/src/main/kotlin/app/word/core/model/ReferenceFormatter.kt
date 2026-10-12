package app.word.core.model

/** Formats references for display, copy and share. */
object ReferenceFormatter {
    /** "John 3:16", "John 3:16-18" or "John 3" (when [verseStart] is null). */
    fun format(bookName: String, chapter: Int, verseStart: Int? = null, verseEnd: Int? = null): String = when {
        verseStart == null -> "$bookName $chapter"
        verseEnd == null || verseEnd <= verseStart -> "$bookName $chapter:$verseStart"
        else -> "$bookName $chapter:$verseStart-$verseEnd"
    }

    /** Collapses verse numbers of a single chapter to "16-18, 20". */
    fun verseList(verses: Collection<Int>): String {
        val sorted = verses.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = ArrayList<String>()
        var start = sorted[0]
        var prev = start
        fun flush() { parts += if (start == prev) "$start" else "$start-$prev" }
        for (v in sorted.drop(1)) {
            if (v == prev + 1) prev = v else { flush(); start = v; prev = v }
        }
        flush()
        return parts.joinToString(", ")
    }

    /**
     * Reference for an arbitrary selection of verse ids (any chapters/books), e.g.
     * "John 3:16-18, 20; Romans 8:28". [bookName] maps book id to display name.
     */
    fun formatSelection(ids: Collection<VerseId>, bookName: (Int) -> String): String =
        ids.distinct().sortedBy { it.value }
            .groupBy { it.book to it.chapter }
            .entries.joinToString("; ") { (key, list) ->
                "${bookName(key.first)} ${key.second}:${verseList(list.map { it.verse })}"
            }
}

/** Strong's code helper: "g26" / "H2617a" -> canonical code, otherwise null. */
object StrongsCode {
    private val RE = Regex("^([GgHh])\\s?(\\d{1,4})([a-z]?)$")
    fun parse(input: String): String? {
        val m = RE.matchEntire(input.trim()) ?: return null
        return m.groupValues[1].uppercase() + m.groupValues[2].toInt() + m.groupValues[3]
    }
}
