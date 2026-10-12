package app.word.core.markdown

/** What the database knows about a note's last export. */
data class NoteSyncState(
    val id: String,
    val deleted: Boolean,
    val exportPath: String?,
    val exportHash: String?,
)

/** A planned file operation; paths are relative to the Word folder. */
sealed interface SyncOp {
    /** Create or overwrite the note file, then record [path] and [hash] on the row. */
    data class WriteNote(val noteId: String, val path: String, val hash: String) : SyncOp

    /** Rename/move an exported note file (title or year changed); a [WriteNote] follows if the content changed too. */
    data class MoveNote(val noteId: String, val from: String, val to: String) : SyncOp

    /** Delete the exported file of a soft-deleted note. */
    data class DeleteNoteFile(val noteId: String, val path: String) : SyncOp

    /** Hard-delete the database row of a soft-deleted note (after its file, if any, is gone). */
    data class PurgeRow(val noteId: String) : SyncOp

    data class WriteAggregate(val path: String, val hash: String) : SyncOp
    data class DeleteAggregate(val path: String) : SyncOp
}

/**
 * Pure diff between what is in the vault (per the database and the aggregate manifest) and what should be.
 * Order of the result: deletes, moves, writes, purges, so a failure midway never loses data.
 */
object SyncPlanner {
    fun plan(
        notes: List<NoteSyncState>,
        desiredNotes: List<RenderedNote>,
        desiredAggregates: Map<String, String>,
        previousAggregateHashes: Map<String, String>,
        force: Boolean = false,
    ): List<SyncOp> {
        val desired = desiredNotes.associateBy { it.id }
        val deletes = ArrayList<SyncOp>()
        val moves = ArrayList<SyncOp>()
        val writes = ArrayList<SyncOp>()
        val purges = ArrayList<SyncOp>()

        for (n in notes.sortedBy { it.id }) {
            if (n.deleted) {
                if (n.exportPath != null) deletes += SyncOp.DeleteNoteFile(n.id, n.exportPath)
                purges += SyncOp.PurgeRow(n.id)
                continue
            }
            val d = desired[n.id] ?: continue
            when {
                n.exportPath == null -> writes += SyncOp.WriteNote(n.id, d.path, d.hash)
                n.exportPath != d.path -> {
                    moves += SyncOp.MoveNote(n.id, n.exportPath, d.path)
                    if (n.exportHash != d.hash || force) writes += SyncOp.WriteNote(n.id, d.path, d.hash)
                }
                n.exportHash != d.hash || force -> writes += SyncOp.WriteNote(n.id, d.path, d.hash)
            }
        }
        val aggregateHashes = desiredAggregates.mapValues { Slugs.sha256(it.value) }
        for ((path, hash) in aggregateHashes.toSortedMap()) {
            if (force || previousAggregateHashes[path] != hash) writes += SyncOp.WriteAggregate(path, hash)
        }
        for (path in previousAggregateHashes.keys.sorted()) {
            if (path !in aggregateHashes) deletes += SyncOp.DeleteAggregate(path)
        }
        return deletes + moves + writes + purges
    }
}
