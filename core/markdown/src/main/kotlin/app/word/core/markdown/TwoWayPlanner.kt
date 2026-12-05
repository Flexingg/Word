package app.word.core.markdown

/** A note file found in the vault; [id] comes from its front matter (or from where we last saw it). */
data class VaultFile(
    /** Relative to the Word folder, e.g. `Notes/2026/jesus-wept--1f0c2a9e.md`. */
    val path: String,
    val id: String?,
    /** SHA-256 of the raw file content. */
    val hash: String,
    /** The file says the same as the database note with this [id] (see [ImportedNote.sameContentAs]). */
    val matchesDb: Boolean,
)

/** What we remember about a note's file between syncs, kept outside the database. */
data class FileMark(
    val path: String,
    /** Hash of the file as of the last sync (what both sides agreed on). */
    val hash: String,
    val size: Long,
    val modified: Long,
    /** The user moved or created this file: keep its name and folder instead of renaming it after the title. */
    val pinned: Boolean = false,
)

/**
 * Pure two-way diff of the notes in the database against the files in the vault. The last-synced state is the common
 * base: the database side changed when its rendered hash differs from [NoteSyncState.exportHash], the file side when
 * its hash differs from the [FileMark] (or, for files we have no mark for, from `exportHash`, the hash we wrote).
 *
 * | file          | database      | result                                             |
 * |---------------|---------------|----------------------------------------------------|
 * | changed       | unchanged     | import into the database                           |
 * | unchanged     | changed       | export, as in one-way mode                         |
 * | changed       | changed       | database wins; the file is kept as a conflict copy |
 * | deleted        | unchanged     | soft-delete the note                               |
 * | deleted        | changed       | export again (nothing is lost)                     |
 * | unchanged/any | deleted       | delete the file (a file edited since is restored)  |
 * | new, no id    | -             | create a note                                      |
 *
 * Aggregate files stay export-only. Order of the result: conflict copies, imports, soft-deletes, deletes, moves,
 * writes, purges, so a failure midway never loses data.
 */
object TwoWayPlanner {
    /** Missing files at or above this count (and over half of all tracked ones) mean the folder is unavailable, not edited. */
    private const val MASS_MISSING_MIN = 5

    fun plan(
        notes: List<NoteSyncState>,
        desiredNotes: List<RenderedNote>,
        files: List<VaultFile>,
        marks: Map<String, FileMark>,
        desiredAggregates: Map<String, String>,
        previousAggregateHashes: Map<String, String>,
        conflictStamp: String,
        force: Boolean = false,
    ): List<SyncOp> {
        val desired = desiredNotes.associateBy { it.id }
        val rows = notes.associateBy { it.id }
        val (canonical, duplicates) = claimFiles(files, rows)

        val conflicts = ArrayList<SyncOp>()
        val imports = ArrayList<SyncOp>()
        val softDeletes = ArrayList<SyncOp>()
        val deletes = ArrayList<SyncOp>()
        val moves = ArrayList<SyncOp>()
        val writes = ArrayList<SyncOp>()
        val purges = ArrayList<SyncOp>()

        // New files: no id, an id the database does not know, or an id another file already holds.
        files.filter { it.id == null }.forEach { imports += SyncOp.CreateNote(it.path, null, rewriteId = true) }
        duplicates.forEach { imports += SyncOp.CreateNote(it.path, null, rewriteId = true) }
        canonical.filterKeys { it !in rows }.values.sortedBy { it.path }
            .forEach { imports += SyncOp.CreateNote(it.path, it.id, rewriteId = false) }

        val tracked = notes.count { !it.deleted && it.exportPath != null }
        val missing = notes.count { !it.deleted && it.exportPath != null && it.id !in canonical }
        // Many files gone at once, or every tracked file gone, means the folder is unmounted, moved or half-synced, not
        // that the user deleted their notes: rewrite the files instead of deleting notes.
        val folderUnavailable = (missing >= MASS_MISSING_MIN && missing * 2 > tracked) || (tracked > 0 && missing == tracked)

        for (n in notes.sortedBy { it.id }) {
            val f = canonical[n.id]
            val base = marks[n.id]?.hash ?: n.exportHash
            if (n.deleted) {
                when {
                    f == null -> purges += SyncOp.PurgeRow(n.id)
                    f.hash != base -> imports += SyncOp.ImportNote(n.id, f.path, null, restore = true)
                    else -> {
                        deletes += SyncOp.DeleteNoteFile(n.id, f.path)
                        purges += SyncOp.PurgeRow(n.id)
                    }
                }
                continue
            }
            val d = desired[n.id] ?: continue
            val dbChanged = n.exportPath == null || n.exportHash != d.hash
            val pinned = marks[n.id]?.pinned == true
            if (f == null) {
                when {
                    n.exportPath == null || dbChanged || folderUnavailable ->
                        writes += SyncOp.WriteNote(n.id, if (pinned) n.exportPath ?: d.path else d.path, d.hash)
                    else -> softDeletes += SyncOp.SoftDeleteNote(n.id)
                }
                continue
            }
            val moved = n.exportPath != null && f.path != n.exportPath
            if (moved) imports += SyncOp.AdoptPath(n.id, f.path)
            val fileChanged = f.hash != base
            fun export() {
                val target = if (pinned || moved) f.path else d.path
                if (target != f.path) moves += SyncOp.MoveNote(n.id, f.path, target)
                writes += SyncOp.WriteNote(n.id, target, d.hash)
            }
            when {
                !fileChanged && !dbChanged -> {}
                !dbChanged -> imports += if (f.matchesDb) SyncOp.AcknowledgeNote(n.id, f.path, d.hash)
                else SyncOp.ImportNote(n.id, f.path, d.hash, restore = false)
                !fileChanged -> export()
                f.matchesDb -> imports += SyncOp.AcknowledgeNote(n.id, f.path, d.hash)
                else -> {
                    conflicts += SyncOp.ConflictCopy(n.id, f.path, VaultIgnore.conflictPath(f.path, conflictStamp))
                    export()
                }
            }
        }

        val aggregates = SyncPlanner.plan(emptyList(), emptyList(), desiredAggregates, previousAggregateHashes, force)
        return conflicts + imports + softDeletes + deletes + moves + writes + aggregates + purges
    }

    /**
     * Assigns each id to one file: the one at the note's recorded path, else the first by path. Other files carrying
     * the same id (a copy made in the vault) are returned as duplicates and become notes of their own.
     */
    private fun claimFiles(files: List<VaultFile>, rows: Map<String, NoteSyncState>): Pair<Map<String, VaultFile>, List<VaultFile>> {
        val canonical = LinkedHashMap<String, VaultFile>()
        val duplicates = ArrayList<VaultFile>()
        for ((id, list) in files.filter { it.id != null }.sortedBy { it.path }.groupBy { it.id!! }) {
            val keep = list.firstOrNull { it.path == rows[id]?.exportPath } ?: list.first()
            canonical[id] = keep
            duplicates += list.filter { it !== keep }
        }
        return canonical to duplicates
    }
}
