package app.word.core.data.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.word.core.data.BibleRepository
import app.word.core.data.UserRepository
import app.word.core.data.VaultSettingsRepository
import app.word.core.database.user.NoteWithTags
import app.word.core.markdown.ExportContext
import app.word.core.markdown.ExportNote
import app.word.core.markdown.ExportSet
import app.word.core.markdown.FileMark
import app.word.core.markdown.NoteExporter
import app.word.core.markdown.NoteImporter
import app.word.core.markdown.NoteSyncState
import app.word.core.markdown.RenderedNote
import app.word.core.markdown.Slugs
import app.word.core.markdown.SyncOp
import app.word.core.markdown.SyncPlanner
import app.word.core.markdown.TwoWayPlanner
import app.word.core.markdown.VaultExporter
import app.word.core.markdown.VaultFile
import app.word.core.model.Labs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** Builds the full Markdown export from the databases (shared by the vault sync and the zip export). */
@Singleton
class ExportBuilder @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
) {
    suspend fun build(twoWay: Boolean = false): ExportSet = withContext(Dispatchers.IO) {
        VaultExporter.build(users.exportNotes(), users.exportHighlights(), users.exportBookmarks(), bible.exportContext(), twoWay)
    }

    suspend fun context() = bible.exportContext()
}

/**
 * Outcome of one sync: [written], [moved] and [deleted] are files Word changed in the folder (exports); [imported]
 * counts notes changed in the app because of the folder (edited, created, restored or deleted files); [conflicts]
 * are copies kept because both sides changed.
 */
data class SyncResult(
    val written: Int,
    val moved: Int,
    val deleted: Int,
    val errors: List<String>,
    val imported: Int = 0,
    val conflicts: Int = 0,
    val twoWay: Boolean = false,
) {
    val exported get() = written + moved + deleted

    val summary: String
        get() = when {
            errors.isNotEmpty() -> "${errors.size} problem(s): ${errors.first()}"
            exported + imported + conflicts == 0 -> "Up to date"
            twoWay -> buildString {
                append("Synced: $imported imported, $exported exported")
                if (conflicts > 0) append(", $conflicts conflict(s) kept as copies")
            }
            else -> "Synced: $written written, $moved moved, $deleted removed"
        }
}

/**
 * Sync of notes, highlights and bookmarks with the vault folder. Safe to run repeatedly: a diff decides which files to
 * touch, every operation records its result on success, and files that Word did not write are never overwritten or
 * deleted.
 *
 * Without Labs (or with two-way sync off) it is one-way: [SyncPlanner] diffs the database against the manifest.
 * With two-way sync it first scans `Notes/` (reading only files whose size or modification time changed since the
 * last run) and [TwoWayPlanner] decides per note whether to import, export or keep a conflict copy.
 */
@Singleton
class VaultSyncer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val users: UserRepository,
    private val builder: ExportBuilder,
    private val settings: VaultSettingsRepository,
    private val state: VaultSyncState,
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
            record(r, s.aggregateHashes)
            return r
        }
        return try {
            Sync(SafVaultFs(context.contentResolver, uri), tree, s.aggregateHashes, force, twoWay = Labs.enabled && s.twoWay).execute()
        } catch (e: Exception) {
            val r = SyncResult(0, 0, 0, listOf(e.message ?: e.javaClass.simpleName))
            record(r, s.aggregateHashes)
            r
        }
    }

    private suspend fun record(r: SyncResult, aggregates: Map<String, String>) =
        settings.recordSync(System.currentTimeMillis(), r.summary, aggregates, r.imported, r.exported, r.conflicts, r.errors.size)

    /** One run: holds the counters and the per-run caches that the individual operations share. */
    private inner class Sync(
        val fs: VaultFs,
        val tree: String,
        val previous: Map<String, String>,
        val force: Boolean,
        val twoWay: Boolean,
    ) {
        val manifest = previous.toMutableMap()
        val errors = ArrayList<String>()
        val failedDeletes = HashSet<String>()
        val conflictFailed = HashSet<String>()
        var written = 0
        var moved = 0
        var deleted = 0
        var imported = 0
        var conflicts = 0

        // loaded from the database and the vault before planning
        lateinit var set: ExportSet
        lateinit var ctx: ExportContext
        lateinit var rows: Map<String, NoteWithTags>
        val marks: MutableMap<String, FileMark> = if (twoWay) state.load(tree) else HashMap()
        val dbNotes = HashMap<String, ExportNote>()
        val scanned = HashMap<String, VaultFile>()

        suspend fun execute(): SyncResult {
            set = builder.build(twoWay)
            val allRows = users.allNoteRows()
            rows = allRows.associateBy { it.note.id }
            val states = allRows.map { NoteSyncState(it.note.id, it.note.deleted, it.note.exportPath, it.note.exportHash) }
            val ops = if (twoWay) planTwoWay(states) else SyncPlanner.plan(states, set.notes, set.aggregates, previous, force)
            val byId = set.notes.associateBy { it.id }
            for (op in ops) {
                try {
                    apply(op, byId)
                } catch (e: Exception) {
                    if (op is SyncOp.DeleteNoteFile) failedDeletes += op.noteId
                    errors += "${describe(op)}: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            if (twoWay) state.save(tree, marks)
            val result = SyncResult(written, moved, deleted, errors, imported, conflicts, twoWay)
            record(result, manifest)
            return result
        }

        // ----- scanning and planning (two-way) ------------------------------------------------------------------

        private suspend fun planTwoWay(states: List<NoteSyncState>): List<SyncOp> {
            ctx = builder.context()
            users.exportNotes().forEach { dbNotes[it.id] = it }
            val idByPath = marks.entries.associate { it.value.path to it.key }
            val files = ArrayList<VaultFile>()
            for (e in fs.listNotes(NoteExporter.NOTES_DIR)) {
                val markId = idByPath[e.path]
                val mark = markId?.let(marks::get)
                if (!force && mark != null && mark.size == e.size && mark.modified == e.modified) {
                    files += VaultFile(e.path, markId, mark.hash, matchesDb = false) // untouched since the last sync
                    continue
                }
                val text = fs.readText(e.path) ?: continue
                val parsed = NoteImporter.parse(text)
                if (parsed.isGenerated) continue
                val id = parsed.id ?: markId
                val hash = Slugs.sha256(text)
                val same = id?.let { dbNotes[it] }?.let { parsed.sameContentAs(it, ctx) } == true
                files += VaultFile(e.path, id, hash, same)
                if (mark != null && mark.hash == hash && markId == id) marks[markId] = mark.copy(size = e.size, modified = e.modified)
            }
            files.forEach { scanned[it.path] = it }
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm"))
            return TwoWayPlanner.plan(states, set.notes, files, marks, set.aggregates, previous, stamp, force)
        }

        // ----- operations -----------------------------------------------------------------------------------------

        suspend fun apply(op: SyncOp, rendered: Map<String, RenderedNote>) {
            when (op) {
                is SyncOp.DeleteNoteFile -> {
                    if (fs.delete(op.path)) deleted++
                    marks.remove(op.noteId)
                }
                is SyncOp.MoveNote -> {
                    if (op.noteId in conflictFailed) error("left alone: its conflict copy could not be written")
                    val r = rendered.getValue(op.noteId)
                    if (!fs.exists(op.from)) {
                        guardedWrite(op.to, r.content, ownedPath = null, noteId = op.noteId)
                        users.markExported(op.noteId, op.to, r.hash)
                        remember(op.noteId, op.to, r.content, pinned = false)
                        written++
                    } else {
                        if (fs.exists(op.to)) error("'${op.to}' already exists")
                        fs.move(op.from, op.to)
                        users.markExported(op.noteId, op.to, rows[op.noteId]?.note?.exportHash)
                        marks[op.noteId]?.let { marks[op.noteId] = it.copy(path = op.to, size = -1) }
                        moved++
                    }
                }
                is SyncOp.WriteNote -> {
                    if (op.noteId in conflictFailed) error("left alone: its conflict copy could not be written")
                    val r = rendered.getValue(op.noteId)
                    val owned = rows[op.noteId]?.note?.exportPath
                    guardedWrite(op.path, r.content, ownedPath = owned, noteId = op.noteId)
                    users.markExported(op.noteId, op.path, op.hash)
                    remember(op.noteId, op.path, r.content, pinned = marks[op.noteId]?.pinned == true)
                    written++
                }
                is SyncOp.PurgeRow -> if (op.noteId !in failedDeletes) {
                    users.purgeNote(op.noteId)
                    marks.remove(op.noteId)
                }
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
                is SyncOp.ImportNote -> importFile(op)
                is SyncOp.CreateNote -> createFromFile(op)
                is SyncOp.AdoptPath -> {
                    val old = marks[op.noteId]
                    val base = old?.hash ?: rows[op.noteId]?.note?.exportHash ?: scanned[op.path]?.hash.orEmpty()
                    users.markExported(op.noteId, op.path, rows[op.noteId]?.note?.exportHash)
                    marks[op.noteId] = FileMark(op.path, base, size = -1, modified = 0, pinned = true)
                }
                is SyncOp.AcknowledgeNote -> {
                    val file = scanned.getValue(op.path)
                    users.markExported(op.noteId, op.path, op.dbHash)
                    marks[op.noteId] = fileMark(op.path, file.hash, marks[op.noteId]?.pinned == true)
                }
                is SyncOp.SoftDeleteNote -> {
                    users.softDeleteNote(op.noteId)
                    marks.remove(op.noteId)
                    imported++
                }
                is SyncOp.ConflictCopy -> try {
                    val text = fs.readText(op.path) ?: error("'${op.path}' vanished")
                    fs.write(op.copyPath, text)
                    conflicts++
                } catch (e: Exception) {
                    conflictFailed += op.noteId
                    throw e
                }
            }
        }

        /** The file changed and the note did not: save the file's content as the note. */
        private suspend fun importFile(op: SyncOp.ImportNote) {
            val existing = dbNotes[op.noteId] ?: rows[op.noteId]?.let { users.exportNote(op.noteId) }
            if (op.dbHash != null) {
                val now = users.exportNote(op.noteId)?.let { NoteExporter.renderNote(it, ctx).hash }
                if (now != op.dbHash) error("the note changed in the app meanwhile; will be resolved on the next sync")
            }
            val text = fs.readText(op.path) ?: error("file vanished")
            val parsed = NoteImporter.parse(text)
            // a note without a title is exported under its reference: do not turn that into a real title
            val title = parsed.title?.takeUnless { existing != null && existing.title.isBlank() && it == NoteExporter.displayTitle(existing, ctx) }
                ?: existing?.title ?: fileTitle(op.path)
            users.importNote(op.noteId, title, parsed.body, parsed.allTags(), parsed.created ?: System.currentTimeMillis(), op.restore)
            settle(op.noteId, op.path, text, pinned = marks[op.noteId]?.pinned == true)
            imported++
        }

        /** A new file (or a copy): make it a note and write its id into the file so it is tracked from now on. */
        private suspend fun createFromFile(op: SyncOp.CreateNote) {
            val text = fs.readText(op.path) ?: error("file vanished")
            val parsed = NoteImporter.parse(text)
            val id = op.noteId ?: users.newNoteId()
            val content = if (op.rewriteId || parsed.id != id) NoteImporter.withId(text, id) else text
            users.importNote(
                id, parsed.title ?: fileTitle(op.path), parsed.body, parsed.allTags(),
                parsed.created ?: fs.stat(op.path)?.modified ?: System.currentTimeMillis(), restore = false,
            )
            if (content != text) fs.write(op.path, content)
            settle(id, op.path, content, pinned = true)
            imported++
        }

        /** After an import: the database now holds what the file says, so record both hashes as the new base. */
        private suspend fun settle(id: String, path: String, fileContent: String, pinned: Boolean) {
            val note = users.exportNote(id) ?: return
            users.markExported(id, path, NoteExporter.renderNote(note, ctx).hash)
            remember(id, path, fileContent, pinned)
        }

        /** Writes [content] unless [path] already holds a file that is not ours. */
        private fun guardedWrite(path: String, content: String, ownedPath: String?, noteId: String) {
            if (path != ownedPath && fs.exists(path)) {
                val head = fs.readHead(path)
                // ours if it carries this note's id (e.g. the app died before recording the export, or we adopted the file)
                if (head == null || !head.contains(noteId)) error("'$path' exists and was not written by Word; left untouched")
            }
            fs.write(path, content)
        }

        private fun remember(id: String, path: String, content: String, pinned: Boolean) {
            marks[id] = fileMark(path, Slugs.sha256(content), pinned)
        }

        private fun fileMark(path: String, hash: String, pinned: Boolean): FileMark {
            val st = fs.stat(path)
            return FileMark(path, hash, st?.size ?: -1, st?.modified ?: 0, pinned)
        }
    }

    /** Title for a file without a `title:` key or heading: its name, minus `.md` and the `--shortid` we add. */
    private fun fileTitle(path: String): String =
        path.substringAfterLast('/').removeSuffix(".md").removeSuffix(".MD").replace(Regex("--[0-9a-f]{8}$"), "").trim().ifEmpty { "Untitled note" }

    private fun describe(op: SyncOp): String = when (op) {
        is SyncOp.WriteNote -> op.path
        is SyncOp.MoveNote -> "${op.from} -> ${op.to}"
        is SyncOp.DeleteNoteFile -> op.path
        is SyncOp.PurgeRow -> op.noteId
        is SyncOp.WriteAggregate -> op.path
        is SyncOp.DeleteAggregate -> op.path
        is SyncOp.ImportNote -> op.path
        is SyncOp.CreateNote -> op.path
        is SyncOp.AdoptPath -> op.path
        is SyncOp.AcknowledgeNote -> op.path
        is SyncOp.ConflictCopy -> op.path
        is SyncOp.SoftDeleteNote -> op.noteId
    }

    /** Keeps read/write access to [treeUri] across reboots. Call from the activity-result callback. */
    fun persistPermission(treeUri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }
}
