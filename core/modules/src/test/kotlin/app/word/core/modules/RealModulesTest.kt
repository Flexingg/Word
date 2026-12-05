package app.word.core.modules

import app.word.core.modules.sword.SwordImporter
import app.word.core.modules.usfm.UsfmImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Manual check against real public-domain modules, skipped unless WORD_REAL_MODULES names a directory holding
 * KJV.zip and MHCC.zip (crosswire.org, rawzip) and engwebp_usfm.zip (ebible.org). Nothing is committed.
 */
class RealModulesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(name: String): File {
        val dir = System.getenv("WORD_REAL_MODULES")
        assumeTrue("WORD_REAL_MODULES not set", dir != null)
        val f = File(dir, name)
        assumeTrue("$name missing", f.isFile)
        return f
    }

    private fun run(importer: ModuleImporter, f: File): CollectingSink {
        val sink = CollectingSink()
        val source = ImportSource(f, f.name)
        assertTrue(importer.accepts(source))
        importer.import(source, sink, Progress.NONE)
        return sink
    }

    @Test fun kjvZText() {
        val sink = run(SwordImporter(tmp.newFolder()), file("KJV.zip"))
        println("KJV: ${sink.meta!!.name} ${sink.entries.size} entries; ${sink.textAt(app.word.core.model.VerseId.of(43, 3, 16))}")
        assertEquals(ModuleType.BIBLE, sink.meta!!.type)
        assertEquals(31102, sink.entries.size)
        val john316 = StyledText.plain(sink.textAt(app.word.core.model.VerseId.of(43, 3, 16))!!)
        assertTrue(john316, john316.startsWith("For God so loved the world"))
        assertTrue(StyledText.plain(sink.textAt(app.word.core.model.VerseId.of(1, 1, 1))!!).startsWith("In the beginning God created"))
        assertTrue(StyledText.plain(sink.textAt(app.word.core.model.VerseId.of(66, 22, 21))!!).contains("Amen"))
    }

    @Test fun mhccZCom() {
        val sink = run(SwordImporter(tmp.newFolder()), file("MHCC.zip"))
        println("MHCC: ${sink.meta!!.name} ${sink.entries.size} entries; first=${sink.entries.first().start} ${sink.entries.first().end}")
        assertEquals(ModuleType.COMMENTARY, sink.meta!!.type)
        assertTrue(sink.entries.size > 1000)
        val gen11 = sink.entries.first { it.start.value <= 1_001_001 && it.end.value >= 1_001_001 }
        assertTrue(gen11.end.value > gen11.start.value) // a range: the entry covers several verses
        println("Gen 1:1 -> ${gen11.start} .. ${gen11.end}: ${StyledText.plain(gen11.text).take(120)}")
        // This MHCC file indexes John 3:1-8 and 3:22-36 only (3:9-21 has no index records), so test inside a range.
        val john = sink.textAt(app.word.core.model.VerseId.of(43, 3, 5))
        assertTrue(john != null && StyledText.plain(john).isNotBlank())
    }

    @Test fun webUsfmZip() {
        val sink = run(UsfmImporter(), file("engwebp_usfm.zip"))
        println("WEB: ${sink.meta!!.name} ${sink.entries.size} verses; lang=${sink.meta!!.language}")
        assertTrue(sink.entries.size > 30000)
        val gen11 = StyledText.plain(sink.textAt(app.word.core.model.VerseId.of(1, 1, 1))!!)
        assertEquals("In the beginning, God created the heavens and the earth.", gen11)
        assertTrue(sink.meta!!.about.contains("Public Domain"))
    }
}
