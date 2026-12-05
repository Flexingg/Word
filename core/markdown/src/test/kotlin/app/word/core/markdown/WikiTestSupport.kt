package app.word.core.markdown

import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament

internal object WikiTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, Testament.NT, 1, aliases.toList())

    val parser = ReferenceParser(
        ReferenceParser.aliasMap(listOf(book(43, "John", "Jn"), book(45, "Romans", "Rom"), book(19, "Psalms", "Psalm", "Ps"), book(1, "Genesis", "Gen"))),
    )
    val bookNames = mapOf(43 to "John", 45 to "Romans", 19 to "Psalms", 1 to "Genesis")

    fun note(id: String, title: String, body: String, tags: List<String> = emptyList(), updated: Long = 0) =
        WikiNote(id, title, body, tags, updated)
}
