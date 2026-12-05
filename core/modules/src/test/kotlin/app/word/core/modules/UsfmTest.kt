package app.word.core.modules

import app.word.core.modules.Fixtures.v
import app.word.core.modules.usfm.UsfmImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UsfmTest {
    @get:Rule val tmp = TemporaryFolder()

    private val gen = """
\id GEN World English Bible (WEB)
\ide UTF-8
\h Genesis
\toc1 The First Book of Moses
\mt1 Genesis
\c 1
\s1 The Beginning
\p
\v 1 \w In|strong="H8064"\w* the \w beginning|strong="H7225"\w*, \nd God\nd*\f + \fr 1:1 \ft A footnote with \+wh Elohim\+wh*.\f* created the heavens and the earth.
\v 2 The earth was \add formless\add* and empty.
\q1
\v 3 First line
\q2 second line
\p
\v 4-5 Bridged verses.
\c 2
\p
\v 1 Chapter two.
""".trimStart()

    private fun parse(text: String): List<ModuleEntry> {
        val out = ArrayList<ModuleEntry>()
        UsfmImporter().let { _ -> app.word.core.modules.usfm.UsfmParser { s, e, t -> out += ModuleEntry(s, e, t) }.parse(text) }
        return out
    }

    @Test fun versesFootnotesAndWordAttributes() {
        val entries = parse(gen)
        assertEquals(5, entries.size)
        assertEquals("In the beginning, God created the heavens and the earth.", StyledText.plain(entries[0].text))
        val styles = StyledText.blocks(entries[0].text)[0].spans.map { it.style }
        assertEquals(listOf(Style.SMALL_CAPS), styles)
        assertEquals("The earth was formless and empty.", StyledText.plain(entries[1].text))
        assertEquals(v(1, 2, 1), entries.last().start)
    }

    @Test fun poetryAndBridges() {
        val entries = parse(gen)
        val third = StyledText.blocks(entries[2].text)
        assertEquals(listOf("First line", "second line"), third.map { it.text })
        assertEquals(BlockKind.POETRY, third[1].kind)
        assertEquals(v(1, 1, 4), entries[3].start)
        assertEquals(v(1, 1, 5), entries[3].end)
    }

    @Test fun unknownBooksAreSkipped() {
        val entries = parse("\\id GLO Glossary\n\\c 1\n\\p\n\\v 1 not scripture\n\\id MAT\n\\c 5\n\\v 3 Blessed.")
        assertEquals(1, entries.size)
        assertEquals(v(40, 5, 3), entries[0].start)
    }

    @Test fun zipOfBooksImportsWithNameLanguageAndLicense() {
        val zip = Fixtures.zip(
            tmp.newFolder(), "engtest_usfm.zip",
            mapOf(
                "02-GENengtest.usfm" to gen.toByteArray(),
                "41-MATengtest.usfm" to "\\id MAT 41-MAT-test.sfm Test Bible\n\\c 5\n\\p\n\\v 3 Blessed are the poor in spirit.".toByteArray(),
                "copr.htm" to "<html><head><style>p{}</style></head><body><h1>Test Bible</h1><p>Public Domain.</p></body></html>".toByteArray(),
            ),
        )
        val sink = CollectingSink()
        val source = ImportSource(zip, zip.name)
        val importer = UsfmImporter()
        assertTrue(importer.accepts(source))
        importer.import(source, sink, Progress.NONE)
        val meta = sink.meta!!
        assertEquals("World English Bible (WEB)", meta.name)
        assertEquals("engtest", meta.id)
        assertEquals("eng", meta.language)
        assertTrue(meta.about.contains("Public Domain."))
        assertEquals(6, sink.entries.size)
        assertEquals("Blessed are the poor in spirit.", StyledText.plain(sink.textAt(v(40, 5, 3))!!))
    }

    @Test fun nameIgnoresFileNamesInTheIdLine() {
        assertEquals("World English Bible (WEB)", UsfmImporter.bibleNameOf("\\id MAT 40-MAT-web.sfm World English Bible (WEB) \n"))
        assertEquals("Berean", UsfmImporter.bibleNameOf("﻿\\id GEN Berean\n"))
        // ebible.org zips start with front matter (\\id FRT Preface ...), which must not name the module.
        assertEquals(null, UsfmImporter.bibleNameOf("\\id FRT Preface to the World English Bible\n"))
        assertEquals(null, UsfmImporter.bibleNameOf("\\id XXA Extra\n"))
    }

    @Test fun nonUsfmTextIsRefused() {
        val f = tmp.newFile("notes.usfm").also { it.writeText("just some words") }
        try {
            UsfmImporter().import(ImportSource(f, f.name), CollectingSink(), Progress.NONE)
            throw AssertionError("expected refusal")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("No verses"))
        }
    }
}
