package app.word.core.model.habit

import java.time.LocalDate

/** Picks the verse of the day deterministically from a curated list: same date, same verse, on every device. */
object VerseOfDay {
    fun index(date: LocalDate, size: Int): Int {
        require(size > 0) { "empty list" }
        return Math.floorMod(date.toEpochDay(), size.toLong()).toInt()
    }

    fun <T> pick(list: List<T>, date: LocalDate): T = list[index(date, list.size)]

    /** Parses the bundled resource: one reference per line, blank lines and `#` comments ignored. */
    fun parseList(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
}
