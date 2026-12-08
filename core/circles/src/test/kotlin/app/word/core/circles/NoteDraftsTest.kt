package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoteDraftsTest {
    private fun store(): NoteDraftStore = NoteDraftStore(java.nio.file.Files.createTempDirectory("drafts").toFile())
    private val draft = NoteDraft("c1", "n1", base = "line one\n", baseRev = 3, text = "line one\nline \"two\" \u00e9\n", title = "Notes", savedTitle = "Notes")

    @Test fun roundTripsTextWithQuotesNewlinesAndUnicode() {
        val s = store(); s.save(draft)
        assertEquals(draft, s.load("c1", "n1"))
    }

    @Test fun missingOrDeletedDraftIsNull() {
        val s = store()
        assertNull(s.load("c1", "n1"))
        s.save(draft); s.delete("c1", "n1")
        assertNull(s.load("c1", "n1"))
    }

    @Test fun savingAgainReplacesAndNoTempFilesRemain() {
        val dir = java.nio.file.Files.createTempDirectory("drafts").toFile(); val s = NoteDraftStore(dir)
        s.save(draft); s.save(draft.copy(text = "newer"))
        assertEquals("newer", s.load("c1", "n1")!!.text)
        assertEquals(listOf(true), dir.listFiles()!!.map { it.name.endsWith(".json") })
    }

    @Test fun drafts_of_different_notes_are_separate_and_listed() {
        val s = store()
        s.save(draft); s.save(draft.copy(cid = "c2", nid = "n9", text = "other"))
        assertEquals(setOf("c1/n1", "c2/n9"), s.list().map { "${it.cid}/${it.nid}" }.toSet())
    }

    @Test fun aCorruptFileIsIgnored() {
        val dir = java.nio.file.Files.createTempDirectory("drafts").toFile(); val s = NoteDraftStore(dir)
        File(dir, "c1__n1.json").writeText("{not json")
        assertNull(s.load("c1", "n1"))
        assertTrue(s.list().isEmpty())
    }

    @Test fun dirtyMeansTextOrTitleDiffersFromWhatWasSynced() {
        assertFalse(draft.copy(text = draft.base).dirty)
        assertTrue(draft.dirty)
        assertTrue(draft.copy(text = draft.base, title = "New").dirty)
    }

    @Test fun recoveryKeepsBothSidesWhenTheServerMovedOn() {
        val d = NoteDraft("c", "n", base = "Romans 1\n\nGreeting.\n", baseRev = 2, text = "Romans 1\n\nWarm greeting.\n", title = "", savedTitle = "")
        val server = "Romans 1\n\nGreeting.\n\nQuestions: who wrote it?\n"
        val r = DraftRecovery.resolve(d, 5, server)
        assertEquals(6, r.rev)
        assertTrue(r.body, r.body.contains("Warm greeting.") && r.body.contains("Questions: who wrote it?"))
    }

    @Test fun recoveryWritesTheDraftAsIsWhenTheServerIsUnchanged() {
        val d = NoteDraft("c", "n", "a", 2, "a b", "", "")
        assertEquals(TextMerge.Resolved("a b", 3), DraftRecovery.resolve(d, 2, "a"))
    }

    @Test fun restoreShowsTheDraftMergedWithANewerServerBody() {
        val d = NoteDraft("c", "n", base = "one two", baseRev = 2, text = "one TWO", title = "", savedTitle = "")
        val st = DraftRecovery.restore(d, 4, "ONE two")
        assertEquals("ONE TWO", st.text); assertEquals(4, st.baseRev); assertEquals("ONE two", st.base)
        val same = DraftRecovery.restore(d, 2, "one two")
        assertEquals("one TWO", same.text); assertEquals(2, same.baseRev)
        assertEquals("one TWO", DraftRecovery.restore(d, null, null).text)
    }
}
