package app.word.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoWayPlannerTest {
    private val stamp = "2026-12-05 1432"

    private fun row(id: String, path: String? = "Notes/2026/$id.md", hash: String? = "h-$id", deleted: Boolean = false) =
        NoteSyncState(id, deleted, path, hash)

    private fun rendered(id: String, hash: String = "h-$id", path: String = "Notes/2026/$id.md") = RenderedNote(id, path, "", hash)

    private fun file(id: String?, path: String = "Notes/2026/$id.md", hash: String = "h-$id", same: Boolean = false) =
        VaultFile(path, id, hash, same)

    private fun plan(
        rows: List<NoteSyncState>,
        desired: List<RenderedNote>,
        files: List<VaultFile>,
        marks: Map<String, FileMark> = emptyMap(),
    ) = TwoWayPlanner.plan(rows, desired, files, marks, emptyMap(), emptyMap(), stamp)

    @Test fun nothingChanged() {
        assertEquals(emptyList<SyncOp>(), plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a"))))
    }

    @Test fun fileChangedOnlyIsImported() {
        val ops = plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a", hash = "edited")))
        assertEquals(listOf(SyncOp.ImportNote("a", "Notes/2026/a.md", "h-a", restore = false)), ops)
    }

    @Test fun fileChangedButSameContentJustAcknowledges() {
        val ops = plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a", hash = "reformatted", same = true)))
        assertEquals(listOf(SyncOp.AcknowledgeNote("a", "Notes/2026/a.md", "h-a")), ops)
    }

    @Test fun databaseChangedOnlyIsExported() {
        val ops = plan(listOf(row("a")), listOf(rendered("a", hash = "new")), listOf(file("a")))
        assertEquals(listOf(SyncOp.WriteNote("a", "Notes/2026/a.md", "new")), ops)
    }

    @Test fun bothChangedKeepsTheDatabaseVersionAndACopyOfTheFile() {
        val ops = plan(listOf(row("a")), listOf(rendered("a", hash = "new")), listOf(file("a", hash = "edited")))
        assertEquals(
            listOf(
                SyncOp.ConflictCopy("a", "Notes/2026/a.md", "Notes/2026/a (conflict 2026-12-05 1432).md"),
                SyncOp.WriteNote("a", "Notes/2026/a.md", "new"),
            ),
            ops,
        )
    }

    @Test fun bothChangedToTheSameContentIsNoConflict() {
        val ops = plan(listOf(row("a")), listOf(rendered("a", hash = "new")), listOf(file("a", hash = "edited", same = true)))
        assertEquals(listOf(SyncOp.AcknowledgeNote("a", "Notes/2026/a.md", "new")), ops)
    }

    @Test fun markHashIsTheBaseForTheFile() {
        // exportHash says the render was "h-a" but the file we wrote then (and the user has not touched) hashes differently
        val marks = mapOf("a" to FileMark("Notes/2026/a.md", "raw", 1, 1))
        assertEquals(emptyList<SyncOp>(), plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a", hash = "raw")), marks))
        assertEquals(1, plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a", hash = "h-a")), marks).size)
    }

    @Test fun newFileWithoutIdCreatesANote() {
        val ops = plan(emptyList(), emptyList(), listOf(file(null, path = "Notes/Ideas/idea.md", hash = "x")))
        assertEquals(listOf(SyncOp.CreateNote("Notes/Ideas/idea.md", null, rewriteId = true)), ops)
    }

    @Test fun fileWithUnknownIdKeepsItsId() {
        val ops = plan(emptyList(), emptyList(), listOf(file("zzz")))
        assertEquals(listOf(SyncOp.CreateNote("Notes/2026/zzz.md", "zzz", rewriteId = false)), ops)
    }

    @Test fun copiedFileGetsItsOwnNote() {
        val ops = plan(
            listOf(row("a")), listOf(rendered("a")),
            listOf(file("a"), file("a", path = "Notes/2026/a copy.md")),
        )
        assertEquals(listOf(SyncOp.CreateNote("Notes/2026/a copy.md", null, rewriteId = true)), ops)
    }

    @Test fun fileDeletedWhileDatabaseUnchangedSoftDeletes() {
        val ops = plan(listOf(row("a"), row("b")), listOf(rendered("a"), rendered("b")), listOf(file("b")))
        assertEquals(listOf(SyncOp.SoftDeleteNote("a")), ops)
    }

    @Test fun everyTrackedFileMissingInASmallVaultDeletesNothing() {
        // A Notes folder that vanished (moved, unmounted, mid-sync) lists as empty; that must not delete the notes.
        val ops = plan(listOf(row("a"), row("b")), listOf(rendered("a"), rendered("b")), emptyList())
        assertTrue(ops.none { it is SyncOp.SoftDeleteNote })
        assertEquals(2, ops.count { it is SyncOp.WriteNote })
    }

    @Test fun fileDeletedWhileDatabaseChangedIsWrittenAgain() {
        val ops = plan(listOf(row("a")), listOf(rendered("a", hash = "new")), emptyList())
        assertEquals(listOf(SyncOp.WriteNote("a", "Notes/2026/a.md", "new")), ops)
    }

    @Test fun manyMissingFilesLookLikeAnUnavailableFolder() {
        val ids = (1..6).map { "n$it" }
        val ops = plan(ids.map { row(it) }, ids.map { rendered(it) }, emptyList())
        assertTrue(ops.none { it is SyncOp.SoftDeleteNote })
        assertEquals(6, ops.count { it is SyncOp.WriteNote })
    }

    @Test fun databaseDeletedRemovesTheFile() {
        val ops = plan(listOf(row("a", deleted = true)), emptyList(), listOf(file("a")))
        assertEquals(listOf(SyncOp.DeleteNoteFile("a", "Notes/2026/a.md"), SyncOp.PurgeRow("a")), ops)
    }

    @Test fun databaseDeletedButFileEditedRestoresTheNote() {
        val ops = plan(listOf(row("a", deleted = true)), emptyList(), listOf(file("a", hash = "edited")))
        assertEquals(listOf(SyncOp.ImportNote("a", "Notes/2026/a.md", null, restore = true)), ops)
    }

    @Test fun databaseDeletedWithNoFileJustPurges() {
        assertEquals(listOf(SyncOp.PurgeRow("a")), plan(listOf(row("a", deleted = true)), emptyList(), emptyList()))
    }

    @Test fun movedFileIsAdoptedNotRecreated() {
        val moved = file("a", path = "Notes/Topics/grief.md")
        val ops = plan(listOf(row("a")), listOf(rendered("a")), listOf(moved))
        assertEquals(listOf(SyncOp.AdoptPath("a", "Notes/Topics/grief.md")), ops)
    }

    @Test fun movedFileThatAlsoChangedIsImportedFromTheNewPath() {
        val ops = plan(listOf(row("a")), listOf(rendered("a")), listOf(file("a", path = "Notes/Topics/g.md", hash = "edited")))
        assertEquals(
            listOf(SyncOp.AdoptPath("a", "Notes/Topics/g.md"), SyncOp.ImportNote("a", "Notes/Topics/g.md", "h-a", false)),
            ops,
        )
    }

    @Test fun exportingAMovedOrPinnedFileKeepsItsPath() {
        val moved = plan(listOf(row("a")), listOf(rendered("a", hash = "new")), listOf(file("a", path = "Notes/Topics/g.md")))
        assertEquals(listOf(SyncOp.AdoptPath("a", "Notes/Topics/g.md"), SyncOp.WriteNote("a", "Notes/Topics/g.md", "new")), moved)

        val pinnedMarks = mapOf("a" to FileMark("Notes/Topics/g.md", "h-a", 1, 1, pinned = true))
        val pinned = plan(
            listOf(row("a", path = "Notes/Topics/g.md")), listOf(rendered("a", hash = "new")),
            listOf(file("a", path = "Notes/Topics/g.md")), pinnedMarks,
        )
        assertEquals(listOf(SyncOp.WriteNote("a", "Notes/Topics/g.md", "new")), pinned)
    }

    @Test fun renamedTitleMovesAnUnpinnedFile() {
        val ops = plan(listOf(row("a")), listOf(rendered("a", hash = "new", path = "Notes/2026/better.md")), listOf(file("a")))
        assertEquals(
            listOf(SyncOp.MoveNote("a", "Notes/2026/a.md", "Notes/2026/better.md"), SyncOp.WriteNote("a", "Notes/2026/better.md", "new")),
            ops,
        )
    }

    @Test fun aggregatesStayExportOnly() {
        val ops = TwoWayPlanner.plan(emptyList(), emptyList(), emptyList(), emptyMap(), mapOf("Bookmarks.md" to "b"), emptyMap(), stamp)
        assertEquals(listOf(SyncOp.WriteAggregate("Bookmarks.md", Slugs.sha256("b"))), ops)
    }

    @Test fun conflictsComeFirstAndPurgesLast() {
        val ops = plan(
            listOf(row("a"), row("b", deleted = true), row("c")),
            listOf(rendered("a", hash = "new"), rendered("c")),
            listOf(file("a", hash = "edited"), file("b"), file("c", hash = "edited")),
        )
        assertTrue(ops.first() is SyncOp.ConflictCopy)
        assertTrue(ops.last() is SyncOp.PurgeRow)
    }
}

class VaultIgnoreTest {
    @Test fun noteFiles() {
        assertTrue(VaultIgnore.isNotePath("Notes/2026/a.md"))
        assertTrue(VaultIgnore.isNotePath("Notes/Café ☕/Note.MD"))
        for (bad in listOf(
            "Notes/.obsidian/workspace.md", "Notes/.git/x.md", "Notes/.stfolder/x.md", "Notes/.trash/x.md",
            "Notes/a.md~", "Notes/a.md.tmp", "Notes/.a.md.swp", "Notes/.syncthing.a.md.tmp", "Notes/~\$a.md",
            "Notes/a.txt", "Notes/.hidden.md", "Notes/a (conflict 2026-12-05 1432).md", "Notes/a.sync-conflict-20260101-101010-ABC.md",
        )) assertTrue(bad, !VaultIgnore.isNotePath(bad))
    }
}
