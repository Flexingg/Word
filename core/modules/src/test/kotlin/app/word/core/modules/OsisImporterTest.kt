package app.word.core.modules

import app.word.core.modules.Fixtures.v
import app.word.core.modules.osis.OsisImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner

/** Runs on Robolectric because the importer streams with Android's XmlPullParser. */
@RunWith(RobolectricTestRunner::class)
class OsisImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun import(name: String, xml: String): CollectingSink {
        val f = tmp.newFile(name).also { it.writeText(xml) }
        val sink = CollectingSink()
        val importer = OsisImporter()
        val source = ImportSource(f, name)
        assertTrue(importer.accepts(source))
        importer.import(source, sink, Progress.NONE)
        return sink
    }

    private val header = """<?xml version="1.0" encoding="UTF-8"?>
<osis xmlns="http://www.bibletechnologies.net/2003/OSIS/namespace"><osisText osisIDWork="TestWork" xml:lang="en" osisRefWork="Bible">
<header><work osisWork="TestWork"><title>Test Work</title><rights>Public Domain, free to share</rights><language type="OSIS">en</language></work></header>"""

    @Test fun bibleWithContainerAndMilestoneVerses() {
        val sink = import(
            "bible.xml",
            """$header
<div type="book" osisID="Gen"><chapter osisID="Gen.1">
<title>Heading dropped</title>
<verse osisID="Gen.1.1">In the beginning <w lemma="x">God</w> created.<note>note</note></verse>
<verse sID="Gen.1.2" osisID="Gen.1.2"/>The earth was <seg>void</seg>.<verse eID="Gen.1.2"/>
<lg><l><verse osisID="Gen.1.3">Let there be light</verse></l></lg>
</chapter></div></osisText></osis>""",
        )
        val meta = sink.meta!!
        assertEquals(ModuleType.BIBLE, meta.type)
        assertEquals("Test Work", meta.name)
        assertEquals("testwork", meta.id)
        assertEquals("en", meta.language)
        assertTrue(meta.about.contains("Public Domain"))
        assertEquals(3, sink.entries.size)
        assertEquals("In the beginning God created.", StyledText.plain(sink.textAt(v(1, 1, 1))!!))
        assertEquals("The earth was void.", StyledText.plain(sink.textAt(v(1, 1, 2))!!))
        assertEquals("Let there be light", StyledText.plain(sink.textAt(v(1, 1, 3))!!))
    }

    @Test fun commentarySectionsKeyedByAnnotateRef() {
        val sink = import(
            "comm.osis",
            """$header
<div type="book" osisID="Gen">
<div type="section" annotateRef="Gen.1.1-Gen.1.2" annotateType="commentary"><title>Creation</title><p>God made <hi type="italic">everything</hi>.</p><p>Second thought.</p></div>
<div type="section" annotateRef="Gen.2"><p>Chapter two, whole.</p></div>
</div></osisText></osis>""",
        )
        assertEquals(ModuleType.COMMENTARY, sink.meta!!.type)
        assertEquals(2, sink.entries.size)
        val first = sink.entries[0]
        assertEquals(v(1, 1, 1), first.start)
        assertEquals(v(1, 1, 2), first.end)
        assertEquals(listOf("Creation", "God made everything.", "Second thought."), StyledText.blocks(first.text).map { it.text })
        assertEquals(v(1, 2, 0), sink.entries[1].start)
        assertEquals(v(1, 2, 999), sink.entries[1].end)
    }

    @Test fun nestedDivsStayInsideTheirEntry() {
        val sink = import(
            "nested.xml",
            """$header<div annotateRef="John.3.16"><div type="paragraph">Inner text.</div><p>After.</p></div><div annotateRef="John.3.17">Next.</div></osisText></osis>""",
        )
        assertEquals(2, sink.entries.size)
        assertEquals(listOf("Inner text.", "After."), StyledText.blocks(sink.entries[0].text).map { it.text })
    }

    @Test fun filesWithoutVersesAreRefused() {
        val f = tmp.newFile("empty.xml").also { it.writeText("$header<div>Nothing keyed</div></osisText></osis>") }
        try {
            OsisImporter().import(ImportSource(f, "empty.xml"), CollectingSink(), Progress.NONE)
            throw AssertionError("expected refusal")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("No verses"))
        }
    }

    @Test fun brokenXmlGivesAReadableError() {
        val f = tmp.newFile("bad.xml").also { it.writeText("<osis><osisText><verse osisID=\"Gen.1.1\">oops</osisText>") }
        try {
            OsisImporter().import(ImportSource(f, "bad.xml"), CollectingSink(), Progress.NONE)
            throw AssertionError("expected refusal")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("XML"))
        }
    }
}
