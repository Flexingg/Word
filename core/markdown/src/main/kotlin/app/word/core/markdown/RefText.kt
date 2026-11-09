package app.word.core.markdown

import app.word.core.model.VerseId

/** Human reference labels and Obsidian-style wikilinks for verse id ranges. */
object RefText {
    /**
     * "John 11", "John 11:35", "John 11:35-37", "John 11:50-12:3", "John 21:25 - Acts 1:3" or, for whole chapters,
     * "Genesis 1-9". Verse 0 means chapter; an end verse of [VerseId.END_OF_CHAPTER] means "to the end of that chapter".
     */
    fun label(start: Int, end: Int?, bookName: (Int) -> String): String {
        val s = VerseId(start)
        val e = VerseId(end ?: start)
        val sName = bookName(s.book)
        if (s.verse == 0) {
            return when {
                e.value <= s.value || (e.book == s.book && e.chapter == s.chapter) -> "$sName ${s.chapter}"
                e.book == s.book -> "$sName ${s.chapter}-${e.chapter}"
                else -> "$sName ${s.chapter} - ${bookName(e.book)} ${e.chapter}"
            }
        }
        return when {
            e.value <= s.value -> "$sName ${s.chapter}:${s.verse}"
            e.book == s.book && e.chapter == s.chapter -> "$sName ${s.chapter}:${s.verse}-${e.verse}"
            e.book == s.book -> "$sName ${s.chapter}:${s.verse}-${e.chapter}:${e.verse}"
            else -> "$sName ${s.chapter}:${s.verse} - ${bookName(e.book)} ${e.chapter}:${e.verse}"
        }
    }

    /**
     * `[[John 11#35]]`, `[[John 11#35]]–[[John 11#37]]` for ranges, `[[John 11]]` for a chapter and
     * `[[Genesis 1]]–[[Genesis 9]]` for a run of chapters.
     */
    fun wikilink(start: Int, end: Int?, bookName: (Int) -> String): String {
        val s = VerseId(start)
        val e = VerseId(end ?: start)
        if (s.verse == 0) {
            val first = "[[${bookName(s.book)} ${s.chapter}]]"
            return if (e.value <= s.value || (e.book == s.book && e.chapter == s.chapter)) first
            else "$first–[[${bookName(e.book)} ${e.chapter}]]"
        }
        val first = single(s, bookName)
        return if (e.value <= s.value) first else "$first–${single(e, bookName)}"
    }

    fun single(id: VerseId, bookName: (Int) -> String): String =
        if (id.verse == 0) "[[${bookName(id.book)} ${id.chapter}]]" else "[[${bookName(id.book)} ${id.chapter}#${id.verse}]]"

    /** Verse text for a quote: single verse plain, several as "[35] text [36] text" ("[11:50]" across chapters). */
    fun quoteText(verses: List<Pair<Int, String>>, truncated: Boolean = false): String {
        if (verses.isEmpty()) return ""
        val body = if (verses.size == 1) verses[0].second.trim() else {
            val multiChapter = verses.map { VerseId(it.first).chapter }.distinct().size > 1
            verses.joinToString(" ") { (id, text) ->
                val v = VerseId(id)
                val tag = if (multiChapter) "${v.chapter}:${v.verse}" else "${v.verse}"
                "[$tag] ${text.trim()}"
            }
        }
        return if (truncated) "$body …" else body
    }
}
