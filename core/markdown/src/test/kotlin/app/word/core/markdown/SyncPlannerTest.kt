package app.word.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlannerTest {
    private fun rn(id: String, path: String, hash: String) = RenderedNote(id, path, "content-$hash", hash)

    @Test fun newNoteIsWritten() {
        val ops = SyncPlanner.plan(
            listOf(NoteSyncState("a", false, null, null)),
            listOf(rn("a", "Notes/2026/a--a.md", "h1")),
            emptyMap(), emptyMap(),
        )
        assertEquals(listOf(SyncOp.WriteNote("a", "Notes/2026/a--a.md", "h1")), ops)
    }

    @Test fun unchangedNoteIsSkipped() {
        val ops = SyncPlanner.plan(
            listOf(NoteSyncState("a", false, "p.md", "h1")),
            listOf(rn("a", "p.md", "h1")),
            emptyMap(), emptyMap(),
        )
        assertTrue(ops.isEmpty())
    }

    @Test fun changedContentIsRewrittenInPlace() {
        val ops = SyncPlanner.plan(
            listOf(NoteSyncState("a", false, "p.md", "h1")),
            listOf(rn("a", "p.md", "h2")),
            emptyMap(), emptyMap(),
        )
        assertEquals(listOf(SyncOp.WriteNote("a", "p.md", "h2")), ops)
    }

    @Test fun renamedNoteIsMovedThenWrittenOnlyIfContentChanged() {
        val onlyRename = SyncPlanner.plan(
            listOf(NoteSyncState("a", false, "old.md", "h1")),
            listOf(rn("a", "new.md", "h1")),
            emptyMap(), emptyMap(),
        )
        assertEquals(listOf(SyncOp.MoveNote("a", "old.md", "new.md")), onlyRename)
        val both = SyncPlanner.plan(
            listOf(NoteSyncState("a", false, "old.md", "h1")),
            listOf(rn("a", "new.md", "h2")),
            emptyMap(), emptyMap(),
        )
        assertEquals(listOf(SyncOp.MoveNote("a", "old.md", "new.md"), SyncOp.WriteNote("a", "new.md", "h2")), both)
    }

    @Test fun deletedNoteRemovesFileThenRow() {
        val ops = SyncPlanner.plan(
            listOf(NoteSyncState("a", true, "p.md", "h"), NoteSyncState("b", true, null, null)),
            emptyList(), emptyMap(), emptyMap(),
        )
        assertEquals(
            listOf(SyncOp.DeleteNoteFile("a", "p.md"), SyncOp.PurgeRow("a"), SyncOp.PurgeRow("b")),
            ops,
        )
    }

    @Test fun aggregatesWrittenWhenChangedAndDeletedWhenGone() {
        val desired = mapOf("README.md" to "r", "Bookmarks.md" to "b")
        val prev = mapOf(
            "README.md" to Slugs.sha256("r"), // unchanged
            "Bookmarks.md" to "stale",
            "Highlights/43 John.md" to "x", // no longer wanted
        )
        val ops = SyncPlanner.plan(emptyList(), emptyList(), desired, prev)
        assertEquals(
            listOf(SyncOp.DeleteAggregate("Highlights/43 John.md"), SyncOp.WriteAggregate("Bookmarks.md", Slugs.sha256("b"))),
            ops,
        )
    }

    @Test fun forceRewritesEverythingAndOrderIsDeletesMovesWritesPurges() {
        val ops = SyncPlanner.plan(
            listOf(
                NoteSyncState("a", false, "p.md", "h1"),
                NoteSyncState("b", false, "old.md", "h2"),
                NoteSyncState("c", true, "c.md", "h3"),
            ),
            listOf(rn("a", "p.md", "h1"), rn("b", "new.md", "h2")),
            mapOf("README.md" to "r"), mapOf("README.md" to Slugs.sha256("r")),
            force = true,
        )
        assertEquals(
            listOf(
                SyncOp.DeleteNoteFile("c", "c.md"),
                SyncOp.MoveNote("b", "old.md", "new.md"),
                SyncOp.WriteNote("a", "p.md", "h1"),
                SyncOp.WriteNote("b", "new.md", "h2"),
                SyncOp.WriteAggregate("README.md", Slugs.sha256("r")),
                SyncOp.PurgeRow("c"),
            ),
            ops,
        )
    }
}
