package app.word.core.markdown

import app.word.core.model.NoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteImporterTest {
    private val t0 = 1_791_799_200_000L

    private fun note(
        kind: NoteKind = NoteKind.VERSE,
        title: String = "Jesus wept",
        body: String = "Shortest verse.",
        s: Int? = 43011035,
        e: Int? = 43011035,
        tags: List<String> = listOf("grief", "john"),
        day: String? = null,
        planId: String? = null,
        planDay: Int? = null,
    ) = ExportNote("1f0c2a9e-aaaa-bbbb-cccc-1234567890ab", kind, title, body, s, e, tags, t0, t0 + 60_000, day, planId, planDay)

    private fun roundTrip(n: ExportNote): ImportedNote = NoteImporter.parse(NoteExporter.render(n, TestCtx))

    private fun assertRoundTrips(n: ExportNote) {
        val p = roundTrip(n)
        assertEquals(ImportedNote.normalizeBody(n.body), p.body)
        assertEquals(n.id, p.id)
        assertEquals(n.kind, p.kind)
        assertEquals(NoteExporter.displayTitle(n, TestCtx), p.title)
        assertEquals(t0, p.created)
        assertEquals(t0 + 60_000, p.updated)
        assertEquals(n.tags, p.tags)
        assertTrue("same content as itself", p.sameContentAs(n, TestCtx))
    }

    @Test fun everyKindRoundTrips() {
        assertRoundTrips(note())
        assertRoundTrips(note(kind = NoteKind.VERSE, s = 43011035, e = 43011037, body = "A range."))
        assertRoundTrips(note(kind = NoteKind.CHAPTER, title = "", s = 43011000, e = 43011000))
        assertRoundTrips(note(kind = NoteKind.CHAPTER, title = "", s = 43011000, e = 43012999, body = "Two chapters."))
        assertRoundTrips(note(kind = NoteKind.FREE, title = "Ideas", s = null, e = null, body = "Plain."))
        assertRoundTrips(note(kind = NoteKind.DAY, title = "Journal", s = null, e = null, day = "2026-11-09"))
        assertRoundTrips(note(kind = NoteKind.PLAN, title = "Day 5", s = null, e = null, day = "2026-11-09", planId = "bible-in-a-year", planDay = 5))
    }

    @Test fun datedFieldsRoundTrip() {
        val p = roundTrip(note(kind = NoteKind.PLAN, s = null, e = null, day = "2026-11-09", planId = "bible-in-a-year", planDay = 5))
        assertEquals("2026-11-09", p.day)
        assertEquals("bible-in-a-year", p.planId)
        assertEquals(5, p.planDay)
    }

    @Test fun awkwardBodiesRoundTrip() {
        val bodies = listOf(
            "",
            "# Starts with a heading\n\nand more",
            "> starts with a quote\n> second line",
            "> [[John 3:16]]\n\nstarts like a quote block",
            "---\nnot: frontmatter\n---\ntext",
            "Unicode: Ελληνικά, עברית, 日本語, émoji 🙏\n\n- list\n- items",
            "See [[John 3:16]] and [[Other note|alias]] with #tag and #theme/grace",
            "```kotlin\n# not a heading\n> not a quote\nval x = 1\n```\n\nafter code",
            "line one\n\n\n\nline five after blank lines",
            "  indented first line\n\ttabbed",
            "Ends with spaces   \nand a hash #",
            "# a\n# b\n> c",
        )
        for (kind in listOf(NoteKind.VERSE, NoteKind.FREE, NoteKind.CHAPTER)) for (b in bodies) {
            val anchored = kind != NoteKind.FREE
            val n = note(kind = kind, body = b, s = if (anchored) 43011035 else null, e = if (anchored) 43011035 else null,
                title = if (kind == NoteKind.CHAPTER) "" else "Title")
            assertRoundTrips(n)
        }
    }

    @Test fun windowsLineEndingsInTheBodyAreNormalised() {
        val p = roundTrip(note(kind = NoteKind.FREE, s = null, e = null, body = "a\r\nb\r\n"))
        assertEquals("a\nb", p.body)
    }

    @Test fun trickyTitlesAndTagsRoundTrip() {
        assertRoundTrips(note(title = "Learning C#", tags = listOf("grief")))
        assertRoundTrips(note(title = "Colon: quote \"inside\" and \\ backslash", tags = emptyList()))
        assertRoundTrips(note(title = "Two\nlines", tags = listOf("a b", "ünï", "x/y")))
        assertRoundTrips(note(title = "Ends with ##", tags = listOf("t")))
    }

    @Test fun titleFallingBackToTheReferenceIsNotARealTitle() {
        val n = note(kind = NoteKind.VERSE, title = "")
        val p = roundTrip(n)
        assertEquals("John 11:35", p.title)
        assertTrue(p.sameContentAs(n, TestCtx))
    }

    @Test fun inlineTagsAreAddedToFrontMatterTags() {
        val p = NoteImporter.parse("---\ntags: [a]\n---\n\nBody with #b and #A and #theme/grace\n")
        assertEquals(listOf("a", "b", "theme/grace"), p.allTags())
    }

    // ----- hand-written files ------------------------------------------------------------------------------

    @Test fun plainFileWithoutFrontMatter() {
        val p = NoteImporter.parse("Just some text\nwith lines\n")
        assertFalse(p.hasFrontMatter)
        assertNull(p.id)
        assertNull(p.title)
        assertEquals("Just some text\nwith lines", p.body)
    }

    @Test fun firstHeadingBecomesTheTitleWhenThereIsNoTitleKey() {
        val p = NoteImporter.parse("# My idea\n\nBody\n\n# Second heading\n")
        assertEquals("My idea", p.title)
        assertEquals("Body\n\n# Second heading", p.body)
    }

    @Test fun headingDifferentFromTheTitleKeyStaysInTheBody() {
        val p = NoteImporter.parse("---\ntitle: Real\n---\n# Other\ntext\n")
        assertEquals("Real", p.title)
        assertEquals("# Other\ntext", p.body)
    }

    @Test fun missingIdAndDatesAreTolerated() {
        val p = NoteImporter.parse("---\ntitle: Hi\n---\nBody")
        assertNull(p.id); assertNull(p.created); assertNull(p.updated); assertNull(p.kind)
        assertEquals("Body", p.body)
    }

    @Test fun bomAndWindowsLineEndings() {
        val p = NoteImporter.parse("﻿---\r\nid: abc\r\ntitle: T\r\ntags:\r\n  - one\r\n  - two\r\n---\r\n\r\n# T\r\n\r\nline1\r\nline2\r\n")
        assertEquals("abc", p.id)
        assertEquals("T", p.title)
        assertEquals(listOf("one", "two"), p.tags)
        assertEquals("line1\nline2", p.body)
    }

    @Test fun tagFormats() {
        fun tags(fm: String) = NoteImporter.parse("---\n$fm\n---\nx").tags
        assertEquals(listOf("a", "b c"), tags("tags: [a, \"b c\"]"))
        assertEquals(listOf("a", "b"), tags("tags: [a, b]"))
        assertEquals(listOf("a", "b"), tags("tags: [#a, 'b']"))
        assertEquals(listOf("a", "b"), tags("tags:\n- a\n- b"))
        assertEquals(listOf("a", "b"), tags("tags: a, b"))
        assertEquals(listOf("solo"), tags("tags: solo"))
        assertEquals(emptyList<String>(), tags("tags: []"))
        assertEquals(emptyList<String>(), tags("tags:"))
    }

    @Test fun unknownKeysAreKeptAndAliasesTolerated() {
        val p = NoteImporter.parse("---\naliases:\n  - Alt name\n  - Other\ncssclass: wide\nid: x1\n---\nbody")
        assertEquals(listOf("Alt name", "Other"), p.extra["aliases"])
        assertEquals(listOf("wide"), p.extra["cssclass"])
        assertEquals("x1", p.id)
    }

    @Test fun datesInSeveralShapes() {
        assertEquals(t0, NoteImporter.parse("---\ncreated: 2026-10-12T10:00:00Z\n---\n").created)
        assertEquals(t0, NoteImporter.parse("---\ncreated: 2026-10-12 10:00\n---\n").created)
        assertEquals(t0 - 10 * 3600_000, NoteImporter.parse("---\ncreated: 2026-10-12\n---\n").created)
        assertNull(NoteImporter.parse("---\ncreated: yesterday\n---\n").created)
    }

    @Test fun unterminatedFrontMatterIsJustText() {
        val p = NoteImporter.parse("---\ntitle: nope\nno closing line")
        assertFalse(p.hasFrontMatter)
        assertTrue(p.body.startsWith("---"))
    }

    @Test fun generatedAggregatesAreRecognised() {
        val highlights = VaultExporter.highlightsFile(43, listOf(ExportHighlight(43003016, 43003016, "yellow")), TestCtx)
        assertTrue(NoteImporter.parse(highlights).isGenerated)
        assertFalse(roundTrip(note()).isGenerated)
    }

    // ----- writing the id back -----------------------------------------------------------------------------

    @Test fun withIdAddsFrontMatterToAPlainFile() {
        val out = NoteImporter.withId("Hello\n", "abc")
        assertEquals("---\nid: \"abc\"\n---\n\nHello\n", out)
        assertEquals("abc", NoteImporter.parse(out).id)
        assertEquals("Hello", NoteImporter.parse(out).body)
    }

    @Test fun withIdInsertsIntoExistingFrontMatterAndKeepsTheRest() {
        val src = "---\ntitle: T\ntags: [a]\n---\n\nbody\n"
        val out = NoteImporter.withId(src, "abc")
        assertEquals("---\nid: \"abc\"\ntitle: T\ntags: [a]\n---\n\nbody\n", out)
    }

    @Test fun withIdReplacesAnExistingId() {
        val out = NoteImporter.withId("---\nid: old\ntitle: T\n---\nbody", "new")
        assertEquals("---\nid: \"new\"\ntitle: T\n---\nbody", out)
        assertEquals("new", NoteImporter.parse(out).id)
    }

    @Test fun withIdKeepsWindowsLineEndingsAndBom() {
        val out = NoteImporter.withId("﻿---\r\ntitle: T\r\n---\r\nbody\r\n", "abc")
        assertEquals("﻿---\r\nid: \"abc\"\r\ntitle: T\r\n---\r\nbody\r\n", out)
        assertEquals("abc", NoteImporter.parse(out).id)
    }

    @Test fun withIdIsStableForExportedFiles() {
        val md = NoteExporter.render(note(), TestCtx)
        assertEquals(md, NoteImporter.withId(md, "1f0c2a9e-aaaa-bbbb-cccc-1234567890ab"))
    }

    @Test fun sameContentDetectsEdits() {
        val n = note()
        val edited = NoteExporter.render(n.copy(body = "Changed."), TestCtx)
        assertFalse(NoteImporter.parse(edited).sameContentAs(n, TestCtx))
        val retitled = NoteExporter.render(n.copy(title = "Other"), TestCtx)
        assertFalse(NoteImporter.parse(retitled).sameContentAs(n, TestCtx))
        val retagged = NoteExporter.render(n.copy(tags = listOf("grief")), TestCtx)
        assertFalse(NoteImporter.parse(retagged).sameContentAs(n, TestCtx))
    }
}
