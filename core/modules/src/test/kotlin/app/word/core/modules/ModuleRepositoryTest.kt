package app.word.core.modules

import app.word.core.modules.Fixtures.Span
import app.word.core.modules.Fixtures.v
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ModuleRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun repo(root: File = File(tmp.root, "modules")) = ModuleRepository(root, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val sampleBible = listOf(Span(v(43, 3, 16), "For God so loved the world."), Span(v(1, 1, 1), "In the beginning."))
    private val sampleCommentary = listOf(
        Span(v(43, 3, 14), v(43, 3, 17), "<p>Lifted up, as the serpent was.</p>"),
        Span(v(43, 3, 18), "He that believeth."),
    )

    private fun importAll(r: ModuleRepository) = runBlocking {
        val dir = tmp.newFolder()
        val bible = Fixtures.swordZip(dir, "Kjvish", "zText", sampleBible)
        val comm = Fixtures.swordZip(dir, "Henryish", "zCom", sampleCommentary)
        val md = File(dir, "creed.md").also { it.writeText("# Creed\n\nI believe.\n\n## Part\n\nIn God.") }
        listOf(bible, comm, md).forEach { r.importStream(it.name, it.inputStream()) }
    }

    @Test fun importsAndAnswersQueries() = runBlocking {
        val r = repo()
        importAll(r)
        assertEquals(listOf("kjvish", "henryish", "creed"), r.modules.value.map { it.id }) // Bibles, commentaries, books
        assertEquals("For God so loved the world.", StyledText.plain(r.textFor("kjvish", v(43, 3, 16))!!))
        assertNull(r.textFor("kjvish", v(43, 3, 17)))

        // A verse inside a range finds the commentary; the commentary is not a Bible, so compare skips it.
        val hits = r.commentaryFor(v(43, 3, 16))
        assertEquals(1, hits.size)
        assertEquals("henryish", hits[0].module.id)
        assertEquals(v(43, 3, 14), hits[0].entry.start)
        // 3:19 has no entry of its own, so the 3:18 comment (stretched to the chapter's end) answers for it.
        assertEquals(v(43, 3, 18), r.commentaryFor(v(43, 3, 19)).single().entry.start)
        assertEquals(listOf("kjvish"), r.compare(v(43, 3, 16)).map { it.first.id })

        val toc = r.tableOfContents("creed")
        assertEquals(listOf("Creed", "Part"), toc.map { it.title })
        assertEquals("In God.", StyledText.plain(r.section("creed", 1)!!.text))
    }

    @Test fun registrySurvivesARestartAndDeleteRemovesFiles() = runBlocking {
        val root = File(tmp.root, "modules")
        val r = repo(root)
        importAll(r)
        val again = repo(root)
        assertEquals(3, again.modules.value.size)
        assertTrue(File(root, "src/kjvish.zip").isFile)
        again.delete("kjvish")
        assertEquals(2, again.modules.value.size)
        assertFalse(File(root, "kjvish.db").exists())
        assertFalse(File(root, "src/kjvish.zip").exists())
        assertEquals(2, repo(root).modules.value.size)
    }

    @Test fun chapterCommentaryIncludesIntroAndFirstVerse() = runBlocking {
        val r = repo()
        val dir = tmp.newFolder()
        val osis = File(dir, "intro.xml").also {
            it.writeText(
                """<osis><osisText osisIDWork="Intro"><header><work><title>Intro</title></work></header>
<div annotateRef="John.3">Chapter overview.</div><div annotateRef="John.3.1-John.3.8">First section.</div></osisText></osis>""",
            )
        }
        r.importStream("intro.xml", osis.inputStream())
        val hits = r.commentaryForChapter(43, 3)
        assertEquals(listOf("Chapter overview.", "First section."), hits.map { StyledText.plain(it.entry.text) })
        assertEquals(1, r.commentaryFor(v(43, 3, 20)).size) // the whole-chapter entry also covers every verse
    }

    @Test fun reimportReplacesAndBadFilesLeaveNothingBehind() = runBlocking {
        val r = repo()
        val dir = tmp.newFolder()
        val first = Fixtures.swordZip(dir, "Same", "zText", listOf(Span(v(1, 1, 1), "One")))
        r.importStream(first.name, first.inputStream())
        val second = Fixtures.swordZip(tmp.newFolder(), "Same", "zText", listOf(Span(v(1, 1, 1), "Two")))
        r.importStream(second.name, second.inputStream())
        assertEquals(1, r.modules.value.size)
        assertEquals("Two", StyledText.plain(r.textFor("same", v(1, 1, 1))!!))

        try {
            r.importStream("junk.bin", ByteArrayInputStream(byteArrayOf(1, 2, 3)))
            throw AssertionError("expected refusal")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("not a format"))
        }
        assertEquals(1, r.modules.value.size)
        assertEquals(listOf("same.db", "registry.json", "src").sorted(), File(tmp.root, "modules").list()!!.filter { it != "tmp" }.sorted())
    }

    @Test fun libraryExportAndRestoreRoundTrips() = runBlocking {
        val r = repo()
        importAll(r)
        val out = ByteArrayOutputStream()
        assertEquals(3, r.exportLibrary(out))

        val fresh = repo(File(tmp.root, "other"))
        val restored = fresh.importLibrary(ByteArrayInputStream(out.toByteArray()))
        assertEquals(3, restored.size)
        assertEquals(r.modules.value.map { it.id }, fresh.modules.value.map { it.id })
        assertEquals("For God so loved the world.", StyledText.plain(fresh.textFor("kjvish", v(43, 3, 16))!!))
        assertEquals(1, fresh.commentaryFor(v(43, 3, 15)).size)
    }

    @Test fun nonLibraryZipIsRefusedByImportLibrary() = runBlocking {
        val zip = Fixtures.zip(tmp.newFolder(), "x.zip", mapOf("a.txt" to byteArrayOf(1)))
        try {
            repo().importLibrary(zip.inputStream())
            throw AssertionError("expected refusal")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("library"))
        }
    }

    @Test fun bookFtsSearchBibleBacklinksAndSyncedBookWork() = runBlocking {
        val r = repo()
        val md = """
# Prayer & Grace

Faith—even “great faith”—trusts John 3:16 and Rom. 8:28 completely.

Second paragraph about hope.
""".trimStart()
        val info = r.importStream("grace.md", ByteArrayInputStream(md.toByteArray(Charsets.UTF_8)))
        assertEquals(ModuleType.BOOK, info.type)
        assertTrue(info.contentHash.length == 64)

        val blocks = r.blocks(info.id, 0)
        assertEquals(2, blocks.size)
        assertEquals(1, blocks[0].blockIdx)
        assertTrue(r.blockExcerpt(info.id, 0, 1, 30).endsWith("…"))

        val refs = r.refsInSection(info.id, 0)
        assertEquals(2, refs.size)

        val backlinks = r.bibleBacklinks(v(43, 3, 16).value)
        assertEquals(1, backlinks.size)
        assertEquals("Prayer & Grace", backlinks[0].sectionTitle)

        val hits = r.searchBooks("great faith")
        assertEquals(1, hits.size)
        assertEquals(1, hits[0].blockIdx)
        assertTrue(hits[0].ranges.isNotEmpty())

        val chapters = r.exportChapters(info.id)
        assertEquals(1, chapters.size)

        val dir2 = File(tmp.root, "second")
        val r2 = repo(dir2)
        val synced = r2.installSyncedBook(
            id = "synced_book",
            title = "Synced Classic",
            author = "A. Author",
            chapters = chapters,
            synced = true,
            circleIds = listOf("circle1"),
        )
        assertEquals(true, synced.synced)
        assertEquals(listOf("circle1"), synced.circleIds)
        r2.updateBookFlags("synced_book", addCircleId = "circle2")
        val reloaded = repo(dir2).module("synced_book")!!
        assertEquals(listOf("circle1", "circle2"), reloaded.circleIds)
        assertEquals(2, repo(dir2).blocks("synced_book", 0).size)
    }

    @Test fun oversizedSectionSplitsCleanlyAtNewlinesBelowLimit() {
        val para = "Word ".repeat(40).trim() // 199 chars
        val huge = List(1000) { para }.joinToString("\n") // ~200_000 chars
        val parts = ModuleWriter.splitLargeSection("Long Chapter", huge, limit = 180_000)
        assertTrue(parts.size >= 2)
        assertEquals("Long Chapter", parts[0].first)
        assertEquals("Long Chapter (2)", parts[1].first)
        assertTrue(parts.all { it.second.length <= 180_000 })
    }
}
