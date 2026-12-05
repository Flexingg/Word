package app.word.core.data.vault

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.word.core.markdown.VaultIgnore

/** A file found by [VaultFs.listNotes]; [path] is relative to the `Word/` folder. */
data class VaultEntry(val path: String, val size: Long, val modified: Long)

/** Minimal file operations the sync needs. Paths are relative to the `Word/` folder inside the vault. */
interface VaultFs {
    fun exists(path: String): Boolean

    /** First [maxBytes] of a file as text, or null if it does not exist. */
    fun readHead(path: String, maxBytes: Int = 512): String?

    /** Whole file as UTF-8 text, or null if it does not exist or is over [VaultIgnore.MAX_FILE_BYTES]. */
    fun readText(path: String): String?

    /** Size and modification time of a file, or null if it does not exist. */
    fun stat(path: String): VaultEntry?

    /**
     * Every note candidate under [dir] (recursive, one directory query per folder): `.md` files that are not temp or
     * conflict files, not over [VaultIgnore.MAX_FILE_BYTES], outside dot folders. Empty if [dir] does not exist.
     */
    fun listNotes(dir: String): List<VaultEntry>

    /** Writes via a temporary name and renames over the target where the provider allows. */
    fun write(path: String, content: String)

    fun move(from: String, to: String)

    /** Returns false if the file did not exist. */
    fun delete(path: String): Boolean
}

/**
 * [VaultFs] over a Storage Access Framework tree. Uses [DocumentsContract] directly (no DocumentFile) and caches
 * directory ids for the lifetime of the instance, so create one per sync run.
 */
class SafVaultFs(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    private val rootName: String = "Word",
) : VaultFs {

    private val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
    private val dirCache = HashMap<String, String>() // relative dir path -> document id

    private fun uri(docId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

    private class Child(val docId: String, val name: String, val mime: String, val size: Long, val modified: Long) {
        val isDir get() = mime == Document.MIME_TYPE_DIR
    }

    private fun children(parentDocId: String): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val out = ArrayList<Child>()
        resolver.query(
            childrenUri,
            arrayOf(
                Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += Child(
                    c.getString(0), c.getString(1), c.getString(2) ?: "",
                    if (c.isNull(3)) -1L else c.getLong(3), if (c.isNull(4)) 0L else c.getLong(4),
                )
            }
        }
        return out
    }

    private fun child(parentDocId: String, name: String): Child? = children(parentDocId).firstOrNull { it.name == name }

    /** Document id of the directory [dirPath] (relative to Word/, "" for Word/ itself), creating it if [create]. */
    private fun dirId(dirPath: String, create: Boolean): String? {
        dirCache[dirPath]?.let { return it }
        val parentPath = dirPath.substringBeforeLast('/', "")
        val name = if (dirPath.isEmpty()) rootName else dirPath.substringAfterLast('/')
        val parentId = if (dirPath.isEmpty()) treeDocId else dirId(parentPath, create) ?: return null
        val existing = child(parentId, name)
        val id = when {
            existing != null && existing.isDir -> existing.docId
            existing != null -> throw IllegalStateException("'$name' exists but is not a folder")
            create -> {
                val created = DocumentsContract.createDocument(resolver, uri(parentId), Document.MIME_TYPE_DIR, name)
                    ?: throw IllegalStateException("Could not create folder '$name'")
                DocumentsContract.getDocumentId(created)
            }
            else -> return null
        }
        dirCache[dirPath] = id
        return id
    }

    private fun find(path: String): Pair<String, Child>? {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parent = dirId(dir, create = false) ?: return null
        return child(parent, name)?.let { parent to it }
    }

    override fun exists(path: String) = find(path) != null

    override fun readHead(path: String, maxBytes: Int): String? {
        val (_, c) = find(path) ?: return null
        resolver.openInputStream(uri(c.docId))?.use { input ->
            val buf = ByteArray(maxBytes)
            var n = 0
            while (n < maxBytes) {
                val r = input.read(buf, n, maxBytes - n)
                if (r < 0) break
                n += r
            }
            return String(buf, 0, n, Charsets.UTF_8)
        }
        return ""
    }

    override fun readText(path: String): String? {
        val (_, c) = find(path) ?: return null
        if (c.size > VaultIgnore.MAX_FILE_BYTES) return null
        return resolver.openInputStream(uri(c.docId))?.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    override fun stat(path: String): VaultEntry? = find(path)?.let { (_, c) -> VaultEntry(path, c.size, c.modified) }

    override fun listNotes(dir: String): List<VaultEntry> {
        // A missing folder lists as empty. The two-way planner treats "every tracked file is gone" as an unavailable
        // folder and rewrites the files rather than deleting notes, and a new vault simply has nothing to import yet.
        val root = dirId(dir, create = false) ?: return emptyList()
        val out = ArrayList<VaultEntry>()
        fun walk(docId: String, path: String) {
            for (c in children(docId)) {
                val childPath = "$path/${c.name}"
                when {
                    c.isDir -> if (!VaultIgnore.isIgnoredDir(c.name)) walk(c.docId, childPath)
                    VaultIgnore.isNoteFile(c.name) && c.size <= VaultIgnore.MAX_FILE_BYTES -> out += VaultEntry(childPath, c.size, c.modified)
                }
            }
        }
        walk(root, dir)
        return out
    }

    override fun write(path: String, content: String) {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parent = dirId(dir, create = true)!!
        val existing = child(parent, name)
        val tmpName = "$name.tmp"
        child(parent, tmpName)?.let { DocumentsContract.deleteDocument(resolver, uri(it.docId)) }
        val bytes = content.toByteArray(Charsets.UTF_8)
        // octet-stream so providers do not append an extension to the temporary name
        val tmp = DocumentsContract.createDocument(resolver, uri(parent), "application/octet-stream", tmpName)
        if (tmp == null) {
            writeInPlace(parent, name, existing, bytes)
            return
        }
        resolver.openOutputStream(tmp, "w")!!.use { it.write(bytes) }
        if (existing != null) DocumentsContract.deleteDocument(resolver, uri(existing.docId))
        val renamed = try {
            DocumentsContract.renameDocument(resolver, tmp, name)
        } catch (_: Exception) {
            null
        }
        if (renamed == null) {
            // Provider cannot rename: write the real file directly and drop the temporary one.
            DocumentsContract.deleteDocument(resolver, tmp)
            writeInPlace(parent, name, null, bytes)
        }
    }

    private fun writeInPlace(parent: String, name: String, existing: Child?, bytes: ByteArray) {
        val target = existing?.let { uri(it.docId) }
            ?: DocumentsContract.createDocument(resolver, uri(parent), "text/markdown", name)
            ?: throw IllegalStateException("Could not create '$name'")
        resolver.openOutputStream(target, "wt")!!.use { it.write(bytes) }
    }

    override fun move(from: String, to: String) {
        val (srcParent, src) = find(from) ?: throw IllegalStateException("'$from' is missing")
        val dstDir = to.substringBeforeLast('/', "")
        val dstName = to.substringAfterLast('/')
        val dstParent = dirId(dstDir, create = true)!!
        var current = uri(src.docId)
        if (srcParent != dstParent) {
            val moved = try {
                DocumentsContract.moveDocument(resolver, current, uri(srcParent), uri(dstParent))
            } catch (_: Exception) {
                null
            }
            if (moved == null) {
                // Provider cannot move: copy the bytes, then delete the original.
                val bytes = resolver.openInputStream(current)!!.use { it.readBytes() }
                write(to, String(bytes, Charsets.UTF_8))
                DocumentsContract.deleteDocument(resolver, current)
                return
            }
            current = moved
        }
        if (src.name != dstName) {
            DocumentsContract.renameDocument(resolver, current, dstName)
                ?: throw IllegalStateException("Could not rename to '$dstName'")
        }
    }

    override fun delete(path: String): Boolean {
        val (_, c) = find(path) ?: return false
        return DocumentsContract.deleteDocument(resolver, uri(c.docId))
    }
}
