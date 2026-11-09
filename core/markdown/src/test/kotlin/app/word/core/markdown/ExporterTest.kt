package app.word.core.markdown

import app.word.core.model.NoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExporterTest {
    // 2026-10-12T10:00:00Z
    private val t0 = 1_791_799_200_000L

    private fun note(
        id: String = "1f0c2a9e-aaaa-bbbb-cccc-1234567890ab",
        kind: NoteKind = NoteKind.VERSE,
        title: String = "Jesus wept",
        body: String = "Shortest verse, deepest grief.",
        s: Int? = 43011035,
        e: Int? = 43011035,
        tags: List<String> = listOf("grief", "john"),
    ) = ExportNote(id, kind, title, body, s, e, tags, t0, t0 + 60_000)

    @Test fun verseNoteFile() {
        val md = NoteExporter.render(note(), TestCtx)
        val expected = """
            ---
            id: "1f0c2a9e-aaaa-bbbb-cccc-1234567890ab"
            kind: verse
            title: "Jesus wept"
            created: 2026-10-12T10:00:00Z
            updated: 2026-10-12T10:01:00Z
            tags:
              - grief
              - john
            refs:
              - "John 11:35"
            ---

            # Jesus wept

            > [[John 11#35]]
            >
            > Jesus wept.

            Shortest verse, deepest grief.
            """.trimIndent() + "\n"
        assertEquals(expected, md)
    }

    @Test fun rangeUsesTwoWikilinksAndNumberedVerses() {
        val md = NoteExporter.render(note(e = 43011037), TestCtx)
        assertTrue(md, md.contains("> [[John 11#35]]–[[John 11#37]]\n"))
        assertTrue(md.contains("> [35] Jesus wept. [36] So the Jews said"))
        assertTrue(md.contains("  - \"John 11:35-37\""))
    }

    @Test fun crossChapterRange() {
        val md = NoteExporter.render(note(s = 43011037, e = 43012001), TestCtx)
        assertTrue(md.contains("[[John 11#37]]–[[John 12#1]]"))
        assertTrue(md.contains("[11:37] "))
        assertTrue(md.contains("[12:1] Six days"))
        assertTrue(md.contains("\"John 11:37-12:1\""))
    }

    @Test fun chapterNoteHasChapterLinkAndNoQuote() {
        val md = NoteExporter.render(note(kind = NoteKind.CHAPTER, title = "", s = 43011000, e = 43011000), TestCtx)
        assertTrue(md.contains("# John 11\n"))
        assertTrue(md.contains("> [[John 11]]\n"))
        assertFalse(md.contains("Jesus wept"))
        assertTrue(md.contains("kind: chapter"))
    }

    @Test fun chapterRangeNoteLinksEveryChapterAtOnce() {
        val md = NoteExporter.render(note(kind = NoteKind.CHAPTER, title = "", s = 43011000, e = 43012999), TestCtx)
        assertTrue(md, md.contains("# John 11-12\n"))
        assertTrue(md, md.contains("> [[John 11]]–[[John 12]]\n"))
        assertTrue(md.contains("  - \"John 11-12\""))
        assertFalse("a run of chapters has no verse quote", md.contains("Jesus wept"))
    }

    @Test fun dailyNoteCarriesItsDate() {
        val md = NoteExporter.render(
            ExportNote("d1", NoteKind.DAY, "Journal - Monday, November 9", "Quiet morning.", null, null, emptyList(), t0, t0, day = "2026-11-09"),
            TestCtx,
        )
        assertTrue(md, md.contains("kind: day\n"))
        assertTrue(md, md.contains("date: 2026-11-09\n"))
        assertFalse(md.contains("plan:"))
        assertTrue("no passage, so no quote block", md.contains("refs: []\n"))
    }

    @Test fun planDayNoteCarriesPlanAndDay() {
        val md = NoteExporter.render(
            ExportNote("p1", NoteKind.PLAN, "Bible in a Year - Day 5", "", null, null, emptyList(), t0, t0, day = "2026-11-09", planId = "bible-in-a-year", planDay = 5),
            TestCtx,
        )
        assertTrue(md, md.contains("kind: plan\n"))
        assertTrue(md, md.contains("date: 2026-11-09\nplan: \"bible-in-a-year\"\nplan_day: 5\ntags: []\n"))
    }

    @Test fun freeNoteHasNoAnchorOrRefs() {
        val md = NoteExporter.render(note(kind = NoteKind.FREE, s = null, e = null, tags = emptyList(), title = "Prayer list"), TestCtx)
        assertTrue(md.contains("tags: []\nrefs: []\n"))
        assertFalse(md.contains(">"))
        assertTrue(md.contains("# Prayer list\n\nShortest verse"))
    }

    @Test fun untitledFreeNote() {
        val md = NoteExporter.render(note(kind = NoteKind.FREE, s = null, e = null, title = "  "), TestCtx)
        assertTrue(md.contains("title: \"Untitled note\""))
        assertEquals("Notes/2026/untitled--1f0c2a9e.md", NoteExporter.relativePath(note(kind = NoteKind.FREE, s = null, e = null, title = ""), TestCtx))
    }

    @Test fun specialCharactersInTitleAndTags() {
        val n = note(title = "He said \"Why?\": a \\ test\nsecond line", tags = listOf("two words", "ok-tag", "a:b"))
        val md = NoteExporter.render(n, TestCtx)
        assertTrue(md, md.contains("title: \"He said \\\"Why?\\\": a \\\\ test\\nsecond line\""))
        assertTrue(md.contains("  - \"two words\"\n  - ok-tag\n  - \"a:b\"\n"))
        assertTrue(md.contains("# He said \"Why?\": a \\ test second line\n"))
    }

    @Test fun pathUsesYearSlugAndShortId() {
        assertEquals("Notes/2026/jesus-wept--1f0c2a9e.md", NoteExporter.relativePath(note(), TestCtx))
        // untitled anchored note falls back to the reference
        assertEquals("Notes/2026/john-11-35-37--1f0c2a9e.md", NoteExporter.relativePath(note(title = "", e = 43011037), TestCtx))
    }

    @Test fun hashChangesWithContent() {
        val a = NoteExporter.renderNote(note(), TestCtx)
        val b = NoteExporter.renderNote(note(body = "changed"), TestCtx)
        assertEquals(a.hash, NoteExporter.renderNote(note(), TestCtx).hash)
        assertFalse(a.hash == b.hash)
        assertEquals(64, a.hash.length)
    }

    @Test fun highlightsFile() {
        val md = VaultExporter.highlightsFile(
            43,
            listOf(
                ExportHighlight(43011035, 43011037, "blue"),
                ExportHighlight(43003016, 43003016, "yellow"),
                ExportHighlight(43003017, 43003017, "green"),
            ),
            TestCtx,
        )
        val expected = """
            ---
            generator: Word
            type: highlights
            book: "John"
            ---

            # John — Highlights

            ## John 3

            - **Yellow** — [[John 3#16]]: For God so loved the world that He gave His one and only Son.
            - **Green** — [[John 3#17]]: For God did not send His Son into the world to condemn the world.

            ## John 11

            - **Blue** — [[John 11#35]]–[[John 11#37]]: [35] Jesus wept. [36] So the Jews said, “See how He loved him!” [37] But some of them asked, “Could not the One who opened the eyes of the blind man have kept this man from dying?”
            """.trimIndent().replace("\\u2014", "—") + "\n"
        assertEquals(expected, md)
    }

    @Test fun bookmarksAndPaths() {
        val md = VaultExporter.bookmarksFile(listOf(ExportBookmark(43003016, "Gospel in a verse", t0)), TestCtx)
        assertTrue(md.contains("- [[John 3#16]] — **Gospel in a verse**: For God so loved"))
        assertEquals("Highlights/43 John.md", VaultExporter.highlightPath(43, TestCtx))
        assertEquals("Highlights/19 Psalms.md", VaultExporter.highlightPath(19, TestCtx))
    }

    @Test fun exportSetLayout() {
        val set = VaultExporter.build(
            listOf(note()),
            listOf(ExportHighlight(43003016, 43003016, "red")),
            listOf(ExportBookmark(43003016, "", t0)),
            TestCtx,
        )
        assertEquals(setOf("README.md", "Highlights/43 John.md", "Bookmarks.md"), set.aggregates.keys)
        assertEquals(4, set.allFiles().size)
        assertTrue(set.aggregates.getValue("README.md").contains("generator: Word"))
        val none = VaultExporter.build(emptyList(), emptyList(), emptyList(), TestCtx)
        assertEquals(setOf("README.md"), none.aggregates.keys)
    }

    @Test fun slugs() {
        assertEquals("jesus-wept", Slugs.slugify("Jesus wept!"))
        assertEquals("cafe-naive", Slugs.slugify("Café naïve"))
        assertEquals("a-b-c", Slugs.slugify("a / b \\ c"))
        assertEquals("note", Slugs.slugify("…—?!"))
        assertEquals("untitled", Slugs.slugify("", fallback = "untitled"))
        assertEquals("1-corinthians-13-4", Slugs.slugify("1 Corinthians 13:4"))
        val long = Slugs.slugify("word ".repeat(40))
        assertTrue(long.length <= 60 && !long.endsWith("-"))
        assertEquals("1f0c2a9e", Slugs.shortId("1f0c2a9e-aaaa"))
        assertEquals("43 John", Slugs.safeFileName("43 John"))
        assertEquals("a-b", Slugs.safeFileName("a/b"))
    }

    @Test fun zipContainsFilesUnderWordFolder() {
        val out = java.io.ByteArrayOutputStream()
        ZipWriter.write(out, mapOf("README.md" to "hi", "Notes/2026/x.md" to "body"))
        val names = ArrayList<String>()
        java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use { z ->
            generateSequence { z.nextEntry }.forEach { names += it.name }
        }
        assertEquals(listOf("Word/Notes/2026/x.md", "Word/README.md"), names)
    }
}
