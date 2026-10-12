package app.word.core.data.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.word.core.data.BibleRepository
import app.word.core.data.UserRepository
import app.word.core.data.VaultSettingsRepository
import app.word.core.markdown.ExportSet
import app.word.core.markdown.NoteExporter
import app.word.core.markdown.NoteSyncState
import app.word.core.markdown.SyncOp
import app.word.core.markdown.SyncPlanner
import app.word.core.markdown.VaultExporter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Builds the full Markdown export from the databases (shared by the vault sync and the zip export). */
@Singleton
class ExportBuilder @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
) {
    suspend fun build(): ExportSet = withContext(Dispatchers.IO) {
        VaultExporter.build(users.exportNotes(), users.exportHighlights(), users.exportBookmarks(), bible.exportContext())
    }
}

data class SyncResult(val written: Int, val moved: Int, val deleted: Int, val errors: List<String>) {
    val summary: String
        get() = when {
            errors.isNotEmpty() -> "${errors.size} problem(s): ${errors.first()}"
            written + moved + deleted == 0 -> "Up to date"
            else -> "Synced: $written written, $moved moved, $deleted removed"
        }
}

/**
 * One-way sync of notes, highlights and bookmarks into the vault folder. Safe to run repeatedly: a diff
 * ([SyncPlanner]) decides which files to touch, every operation records its result on success, and files that
 * Word did not write are never overwritten or deleted.
 */
@Singleton
class VaultSyncer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val users: UserRepository,
    private val builder: ExportBuilder,
    private val settings: VaultSettingsRepository,
) {
    private val lock = Mutex()

    suspend fun sync(force: Boolean = false): SyncResult = lock.withLock { withContext(Dispatchers.IO) { run(force) } }

    private suspend fun run(force: Boolean): SyncResult {
        val s = settings.current()
        val tree = s.treeUri ?: return SyncResult(0, 0, 0, listOf("No vault folder chosen"))
        val uri = Uri.parse(tree)
        val hasPermission = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
        if (!hasPermission) {
            val r = SyncResult(0, 0, 0, listOf("Permission to the vault folder was lost. Choose the folder again."))
            settings.recordSync(System.currentTimeMillis(), r.summary, s.aggregateHashes)
            return r
        }
        return try {
            val result = execute(SafVaultFs(context.contentResolver, uri), s.aggregateHashes, force)
            result
        } catch (e: Exception) {
            val r = SyncResult(0, 0, 0, listOf(e.message ?: e.javaClass.simpleName))
            settings.recordSync(System.currentTimeMillis(), r.summary, s.aggregateHashes)
            r
        }
    }

    private suspend fun execute(fs: VaultFs, previous: Map<String, String>, force: Boolean): SyncResult {
        val set = builder.build()
        val rows = users.allNoteRows()
        val states = rows.map { NoteSyncState(it.note.id, it.note.deleted, it.note.exportPath, it.note.exportHash) }
        val ops = SyncPlanner.plan(states, set.notes, set.aggregates, previous, force)
        val rendered = set.notes.associateBy { it.id }
        val rowById = rows.associateBy { it.note.id }
        val manifest = previous.toMutableMap()
        val errors = ArrayList<String>()
        val failedDeletes = HashSet<String>()
        var written = 0
        var moved = 0
        var deleted = 0

        for (op in ops) {
            try {
                when (op) {
                    is SyncOp.DeleteNoteFile -> if (fs.delete(op.path)) deleted++
                    is SyncOp.MoveNote -> {
                        val r = rendered.getValue(op.noteId)
                        if (!fs.exists(op.from)) {
                            guardedWrite(fs, op.to, r.content, ownedPath = null, noteId = op.noteId)
                            users.markExported(op.noteId, op.to, r.hash)
                            written++
                        } else {
                            if (fs.exists(op.to)) error("'${op.to}' already exists")
                            fs.move(op.from, op.to)
                            users.markExported(op.noteId, op.to, rowById[op.noteId]?.note?.exportHash)
                            moved++
                        }
                    }
                    is SyncOp.WriteNote -> {
                        val r = rendered.getValue(op.noteId)
                        val owned = rowById[op.noteId]?.note?.exportPath
                        guardedWrite(fs, op.path, r.content, ownedPath = owned, noteId = op.noteId)
                        users.markExported(op.noteId, op.path, op.hash)
                        written++
                    }
                    is SyncOp.PurgeRow -> if (op.noteId !in failedDeletes) users.purgeNote(op.noteId)
                    is SyncOp.WriteAggregate -> {
                        val content = set.aggregates.getValue(op.path)
                        val known = op.path in previous
                        val head = fs.readHead(op.path)
                        if (head != null && !known && !head.contains(NoteExporter.MARKER)) {
                            error("'${op.path}' exists and was not written by Word; left untouched")
                        }
                        fs.write(op.path, content)
                        manifest[op.path] = op.hash
                        written++
                    }
                    is SyncOp.DeleteAggregate -> {
                        val head = fs.readHead(op.path)
                        if (head == null) manifest.remove(op.path)
                        else if (head.contains(NoteExporter.MARKER)) {
                            fs.delete(op.path); manifest.remove(op.path); deleted++
                        } else {
                            manifest.remove(op.path) // not ours anymore: forget it, do not delete
                        }
                    }
                }
            } catch (e: Exception) {
                if (op is SyncOp.DeleteNoteFile) failedDeletes += op.noteId
                errors += "${describe(op)}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        val result = SyncResult(written, moved, deleted, errors)
        settings.recordSync(System.currentTimeMillis(), result.summary, manifest)
        return result
    }

    /** Writes [content] unless [path] already holds a file that is not ours. */
    private fun guardedWrite(fs: VaultFs, path: String, content: String, ownedPath: String?, noteId: String) {
        if (path != ownedPath && fs.exists(path)) {
            val head = fs.readHead(path)
            // ours if it carries this note's id (e.g. the app died before recording the export)
            if (head == null || !head.contains("id: \"$noteId\"")) error("'$path' exists and was not written by Word; left untouched")
        }
        fs.write(path, content)
    }

    private fun describe(op: SyncOp): String = when (op) {
        is SyncOp.WriteNote -> op.path
        is SyncOp.MoveNote -> "${op.from} -> ${op.to}"
        is SyncOp.DeleteNoteFile -> op.path
        is SyncOp.PurgeRow -> op.noteId
        is SyncOp.WriteAggregate -> op.path
        is SyncOp.DeleteAggregate -> op.path
    }

    /** Keeps read/write access to [treeUri] across reboots. Call from the activity-result callback. */
    fun persistPermission(treeUri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }
}
