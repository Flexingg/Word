package app.word.core.markdown

import app.word.core.model.VerseId

/** Human reference labels and Obsidian-style wikilinks for verse id ranges. */
object RefText {
    /** "John 11", "John 11:35", "John 11:35-37", "John 11:50-12:3" or "John 21:25 - Acts 1:3". Verse 0 means chapter. */
    fun label(start: Int, end: Int?, bookName: (Int) -> String): String {
        val s = VerseId(start)
        val e = VerseId(end ?: start)
        val sName = bookName(s.book)
        if (s.verse == 0) return "$sName ${s.chapter}"
        return when {
            e.value <= s.value -> "$sName ${s.chapter}:${s.verse}"
            e.book == s.book && e.chapter == s.chapter -> "$sName ${s.chapter}:${s.verse}-${e.verse}"
            e.book == s.book -> "$sName ${s.chapter}:${s.verse}-${e.chapter}:${e.verse}"
            else -> "$sName ${s.chapter}:${s.verse} - ${bookName(e.book)} ${e.chapter}:${e.verse}"
        }
    }

    /** `[[John 11#35]]`, `[[John 11#35]]–[[John 11#37]]` for ranges, `[[John 11]]` for a chapter. */
    fun wikilink(start: Int, end: Int?, bookName: (Int) -> String): String {
        val s = VerseId(start)
        if (s.verse == 0) return "[[${bookName(s.book)} ${s.chapter}]]"
        val first = single(s, bookName)
        val e = VerseId(end ?: start)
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
