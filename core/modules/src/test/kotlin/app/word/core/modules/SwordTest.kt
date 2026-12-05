package app.word.core.modules

import app.word.core.modules.Fixtures.Span
import app.word.core.modules.Fixtures.v
import app.word.core.modules.sword.SwordConf
import app.word.core.modules.sword.SwordImporter
import app.word.core.modules.sword.SwordRecord
import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SwordTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun import(file: java.io.File, sink: CollectingSink = CollectingSink()): CollectingSink {
        val importer = SwordImporter(tmp.newFolder())
        val source = ImportSource(file, file.name)
        assertTrue(importer.accepts(source))
        importer.import(source, sink, Progress.NONE)
        return sink
    }

    private fun rejection(file: java.io.File): String {
        try {
            import(file)
        } catch (e: ImportException) {
            return e.message.orEmpty()
        }
        fail("expected the import to be refused")
        return ""
    }

    private val bible = listOf(
        Span(v(1, 1, 1), "<w>In the beginning</w> God created the heaven and the earth."),
        Span(v(1, 1, 2), "And the earth was <transChange type=\"added\">without</transChange> form."),
        Span(v(43, 3, 16), "For God so loved the world.<note>skip me</note>"),
        Span(v(66, 22, 21), "The grace of our Lord Jesus Christ be with you all. Amen."),
    )

    @Test fun zTextBibleReadsOldAndNewTestament() {
        val sink = import(Fixtures.swordZip(tmp.newFolder(), "TestBible", "zText", bible))
        val meta = sink.meta!!
        assertEquals("testbible", meta.id)
        assertEquals(ModuleType.BIBLE, meta.type)
        assertEquals("Test TestBible", meta.name)
        assertEquals("en", meta.language)
        assertTrue(meta.about.contains("Line one\nLine two — done"))
        assertTrue(meta.about.contains("License: Public Domain"))
        assertEquals(4, sink.entries.size)
        assertEquals("In the beginning God created the heaven and the earth.", StyledText.plain(sink.textAt(v(1, 1, 1))!!))
        assertEquals("And the earth was without form.", StyledText.plain(sink.textAt(v(1, 1, 2))!!))
        assertEquals("For God so loved the world.", StyledText.plain(sink.textAt(v(43, 3, 16))!!))
        assertTrue(StyledText.plain(sink.textAt(v(66, 22, 21))!!).endsWith("Amen."))
        assertNull(sink.textAt(v(1, 1, 3)))
    }

    @Test fun rawTextBibleWorksWithoutCompression() {
        val sink = import(Fixtures.swordZip(tmp.newFolder(), "RawBible", "RawText", bible, extra = emptyMap()))
        assertEquals(4, sink.entries.size)
        assertEquals("For God so loved the world.", StyledText.plain(sink.textAt(v(43, 3, 16))!!))
    }

    @Test fun wideFourByteDriversWork() {
        val z = import(Fixtures.swordZip(tmp.newFolder(), "Wide", "zText4", bible))
        assertEquals(4, z.entries.size)
        val r = import(Fixtures.swordZip(tmp.newFolder(), "WideRaw", "RawText4", bible, extra = emptyMap()))
        assertEquals(4, r.entries.size)
        assertEquals("For God so loved the world.", StyledText.plain(r.textAt(v(43, 3, 16))!!))
    }

    @Test fun commentaryEntriesStretchOverFollowingEmptyVerses() {
        // MHCC-style: John 3:1-8 share one entry that also discusses 3:9-21, 3:9-21 are empty, 3:22 starts a new one.
        val out = mutableListOf<Pair<VerseId, VerseId>>()
        val m = SwordImporter.RangeMerger(merge = true) { s, e, _ -> out += s to e }
        val a = ByteArray(1)
        for (verse in 1..8) m.add(SwordRecord(VerseId.of(43, 3, verse), "a", a))
        m.add(SwordRecord(VerseId.of(43, 3, 22), "b", a))
        m.add(SwordRecord(VerseId.of(43, 4, 1), "c", a))
        m.flush()
        assertEquals(
            listOf(
                VerseId.of(43, 3, 1) to VerseId.of(43, 3, 21),
                VerseId.of(43, 3, 22) to VerseId.of(43, 3, 36),
                VerseId.of(43, 4, 1) to VerseId.of(43, 4, 54),
            ),
            out,
        )
    }

    @Test fun commentaryRangesAreMergedAndSplitAtChapters() {
        val spans = listOf(
            Span(v(1, 1, 1), v(1, 1, 5), "<title>Creation</title><p>Comment on the first days.</p>"),
            Span(v(1, 1, 6), "Sixth verse comment."),
            Span(v(1, 1, 31), v(1, 2, 3), "A comment across the chapter break."),
            Span(v(40, 5, 3), v(40, 5, 12), "The beatitudes."),
        )
        val sink = import(Fixtures.swordZip(tmp.newFolder(), "Comm", "zCom", spans))
        assertEquals(ModuleType.COMMENTARY, sink.meta!!.type)
        assertEquals(4, sink.entries.size)
        val first = sink.entries[0]
        assertEquals(v(1, 1, 1), first.start)
        assertEquals(v(1, 1, 5), first.end)
        assertEquals(listOf("Creation", "Comment on the first days."), StyledText.blocks(first.text).map { it.text })
        // Empty verses after an entry belong to it, up to the next entry or the chapter's end (Genesis 1 has 31, 2 has 25).
        assertEquals(v(1, 1, 30), sink.entries[1].end)
        assertEquals(v(1, 2, 25), sink.entries[2].end)
        assertEquals(v(40, 5, 48), sink.entries[3].end)
        assertEquals("The beatitudes.", StyledText.plain(sink.textAt(v(40, 5, 7))!!))
    }

    @Test fun encryptedModulesAreRefused() {
        val zip = Fixtures.swordZip(tmp.newFolder(), "Locked", "zText", bible, extra = mapOf("CompressType" to "ZIP", "CipherKey" to ""))
        assertTrue(rejection(zip).contains("encrypted"))
    }

    @Test fun lzssAndOtherCompressionIsRefused() {
        val lzss = Fixtures.swordZip(tmp.newFolder(), "OldOne", "zText", bible, extra = mapOf("CompressType" to "LZSS"))
        assertTrue(rejection(lzss).contains("LZSS"))
        val none = Fixtures.swordZip(tmp.newFolder(), "NoType", "zText", bible, extra = emptyMap())
        assertTrue(rejection(none).contains("LZSS"))
        val xz = Fixtures.swordZip(tmp.newFolder(), "Xz", "zText", bible, extra = mapOf("CompressType" to "XZ"))
        assertTrue(rejection(xz).contains("XZ"))
        val bz = Fixtures.swordZip(tmp.newFolder(), "Bz", "zText", bible, extra = mapOf("CompressType" to "BZIP2"))
        assertTrue(rejection(bz).contains("BZIP2"))
    }

    @Test fun otherDriversAndVersificationsAreRefused() {
        val book = Fixtures.zip(
            tmp.newFolder(), "creeds.zip",
            mapOf("mods.d/creeds.conf" to Fixtures.conf("Creeds", "RawGenBook", "./modules/genbook/creeds/", emptyMap()).toByteArray()),
        )
        assertTrue(rejection(book).contains("RawGenBook"))
        val nrsv = Fixtures.swordZip(tmp.newFolder(), "Nrsv", "zText", bible, extra = mapOf("CompressType" to "ZIP", "Versification" to "NRSV"))
        assertTrue(rejection(nrsv).contains("NRSV"))
    }

    @Test fun missingDataFilesAreReported() {
        val zip = Fixtures.zip(
            tmp.newFolder(), "empty.zip",
            mapOf("mods.d/x.conf" to Fixtures.conf("X", "zText", "./modules/texts/x/").toByteArray()),
        )
        assertTrue(rejection(zip).contains("DataPath"))
    }

    @Test fun nonSwordZipsAreNotAccepted() {
        val zip = Fixtures.zip(tmp.newFolder(), "other.zip", mapOf("a.txt" to "x".toByteArray()))
        assertFalse(SwordImporter(tmp.newFolder()).accepts(ImportSource(zip, zip.name)))
    }

    @Test fun confParsing() {
        val conf = SwordConf.parse(
            "﻿# comment\n[Mod]\nModDrv=zText\nDataPath=./modules/x/\nAbout=First \\\n second\\par third\nCipherKey=\nLang=en\n[Other]\nModDrv=no\n",
        )
        assertEquals("Mod", conf.moduleName)
        assertEquals("zText", conf.driver)
        assertEquals("KJV", conf.versification)
        assertTrue(conf.isEncrypted)
        assertEquals("First\nsecond\nthird", conf.aboutText())
        assertNotNull(conf.get("lang"))
    }

    @Test fun latin1ConfAndTextAreDecoded() {
        val bytes = "café".toByteArray(Charsets.ISO_8859_1)
        assertEquals("café", SwordImporter.decode(bytes, null))
        assertEquals("café", SwordImporter.decode("café".toByteArray(Charsets.UTF_8), null))
    }
}
