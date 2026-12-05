package app.word.core.data.vault

import android.content.Context
import app.word.core.markdown.FileMark
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class StoredMark(
    val id: String,
    val path: String,
    val hash: String,
    val size: Long,
    val modified: Long,
    val pinned: Boolean = false,
)

@Serializable
private data class StoredState(val tree: String, val marks: List<StoredMark>)

/**
 * What the two-way sync remembers about each note file between runs (last agreed content hash, size, modification
 * time, whether the user placed the file), as one small JSON file in the app's private storage. It lives outside the
 * Room database on purpose: losing it only costs a re-read of the vault, never a note. It belongs to one vault folder
 * and is discarded when another folder is chosen.
 */
@Singleton
class VaultSyncState @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.filesDir, "vault-sync-state.json")
    private val json = Json { ignoreUnknownKeys = true }

    /** Marks by note id for the vault at [tree]; empty if there is none, or it is for another folder or unreadable. */
    fun load(tree: String): MutableMap<String, FileMark> {
        val state = runCatching { json.decodeFromString<StoredState>(file.readText()) }.getOrNull()
        if (state == null || state.tree != tree) return HashMap()
        return state.marks.associateTo(HashMap()) { it.id to FileMark(it.path, it.hash, it.size, it.modified, it.pinned) }
    }

    fun save(tree: String, marks: Map<String, FileMark>) {
        val stored = StoredState(tree, marks.map { (id, m) -> StoredMark(id, m.path, m.hash, m.size, m.modified, m.pinned) })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(StoredState.serializer(), stored))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun clear() {
        file.delete()
    }
}
