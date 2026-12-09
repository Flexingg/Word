package app.word.core.markdown

import app.word.core.model.NoteKind
import app.word.core.model.StandardBibleAliases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMarkdownTest {
    private val emptyCtx = object : ExportContext {
        override fun bookName(book: Int): String = StandardBibleAliases.bookName(book)
        override fun verses(start: Int, end: Int, limit: Int): List<Pair<Int, String>> = emptyList()
    }

    @Test
    fun `parses and indexes book wikilinks without creating topics`() {
        val note = WikiNote(
            id = "n1",
            title = "Study",
            body = "Compare [[book:confessions/0:3-4|Confessions ¶3–4]] and [[Grace]].",
            tags = emptyList(),
            updated = 10L,
        )
        val links = WikiSyntax.links(note.body, StandardBibleAliases.parser)
        assertEquals(2, links.size)
        val bookLink = links[0]
        assertTrue(bookLink.isBook)
        assertEquals(WikiSyntax.BookWikiRef("confessions", 0, 3, 4), bookLink.bookRef)
        assertEquals("Confessions ¶3–4", bookLink.label)

        val spans = MarkdownDoc.spans(note.body, StandardBibleAliases.parser)
        val wikiBook = spans.filterIsInstance<MdSpan.Wiki>().first()
        assertEquals(WikiSyntax.BookWikiRef("confessions", 0, 3, 4), wikiBook.bookRef)
        assertNull(wikiBook.ref)

        val idx = WikiIndex.build(listOf(note), StandardBibleAliases.parser)
        assertEquals(listOf("grace"), idx.topics.map { it.key })
        assertEquals(1, idx.notesLinkingToBook("confessions").size)
        val rewritten = WikiSyntax.renameLinks(note.body, "book:confessions/0:3-4", "Other", StandardBibleAliases.parser)
        assertEquals(0, rewritten.count)
    }

    @Test
    fun `NoteExporter and NoteImporter round-trip NoteKind BOOK frontmatter and quote`() {
        val exp = ExportNote(
            id = "bn-1",
            kind = NoteKind.BOOK,
            title = "My reflection",
            body = "Deep thought here.",
            anchorStart = null,
            anchorEnd = null,
            tags = listOf("theology"),
            created = 1_700_000_000_000L,
            updated = 1_700_000_005_000L,
            bookId = "confessions",
            bookTitle = "Confessions",
            bookSection = 2,
            bookStart = 5,
            bookEnd = 6,
            bookQuote = "Our heart is restless.",
        )
        val rendered = NoteExporter.render(exp, emptyCtx)
        assertTrue(rendered.contains("kind: book"))
        assertTrue(rendered.contains("book_id: \"confessions\""))
        assertTrue(rendered.contains("> [[book:confessions/2:5-6|Confessions · Section 3 ¶5–6]]"))

        val parsed = NoteImporter.parse(rendered)
        assertEquals(NoteKind.BOOK, parsed.kind)
        assertEquals("confessions", parsed.bookId)
        assertEquals("Confessions", parsed.bookTitle)
        assertEquals(2, parsed.bookSection)
        assertEquals(5, parsed.bookStart)
        assertEquals(6, parsed.bookEnd)
        assertEquals("Our heart is restless.", parsed.bookQuote)
        assertEquals("Deep thought here.", parsed.body)
        assertNotNull(parsed.id)
    }
}
