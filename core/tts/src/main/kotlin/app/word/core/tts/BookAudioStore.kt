package app.word.core.tts

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class ParagraphTiming(
    /** 1-based paragraph index matching BookReaderScreen blocks. */
    val blockIdx: Int,
    val startMs: Long,
    val endMs: Long,
)

@Serializable
data class ChapterAudioEntry(
    val sectionIdx: Int,
    val title: String,
    val fileName: String,
    val durationMs: Long,
    val paragraphs: List<ParagraphTiming> = emptyList(),
) {
    /** Finds the 1-based paragraph block active at [positionMs]. */
    fun blockAt(positionMs: Long): Int {
        if (paragraphs.isEmpty()) return 1
        for (p in paragraphs) {
            if (positionMs < p.endMs) return p.blockIdx
        }
        return paragraphs.last().blockIdx
    }

    /** Finds the start timestamp in ms for [blockIdx], or 0 if not found. */
    fun startMsForBlock(blockIdx: Int): Long =
        paragraphs.firstOrNull { it.blockIdx == blockIdx }?.startMs ?: 0L
}

@Serializable
data class BookAudioManifest(
    val version: Int = FORMAT_VERSION,
    val bookId: String,
    val bookTitle: String,
    val contentHash: String = "",
    val engine: String = "",
    val voiceLabel: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val chapters: List<ChapterAudioEntry> = emptyList(),
) {
    fun chapter(sectionIdx: Int): ChapterAudioEntry? = chapters.firstOrNull { it.sectionIdx == sectionIdx }

    companion object {
        const val FORMAT_VERSION = 1
    }
}

/**
 * Manages locally saved book audiobook files under `filesDir/book_audio/{bookId}/`.
 * Each book directory holds `manifest.json` plus per-section `.m4a`/`.mp3`/`.wav` files.
 */
@Singleton
class BookAudioStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _manifests = MutableStateFlow<Map<String, BookAudioManifest>>(emptyMap())
    val manifests: StateFlow<Map<String, BookAudioManifest>> = _manifests.asStateFlow()

    val rootDir: File get() = File(context.filesDir, "book_audio")

    init {
        reloadAllSync()
    }

    fun bookDir(bookId: String): File = File(rootDir, sanitizeId(bookId))

    fun observeManifest(bookId: String): Flow<BookAudioManifest?> =
        manifests.map { it[bookId] }

    fun getManifest(bookId: String): BookAudioManifest? = _manifests.value[bookId]

    fun chapterAudio(bookId: String, sectionIdx: Int): Pair<File, ChapterAudioEntry>? {
        val manifest = _manifests.value[bookId] ?: return null
        val entry = manifest.chapter(sectionIdx) ?: return null
        val file = File(bookDir(bookId), entry.fileName)
        if (!file.isFile || file.length() == 0L) return null
        return file to entry
    }

    fun bookAudioSizeBytes(bookId: String): Long {
        val dir = bookDir(bookId)
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    suspend fun saveChapterAudio(
        bookId: String,
        bookTitle: String,
        contentHash: String,
        engine: String,
        voiceLabel: String,
        entry: ChapterAudioEntry,
        sourceFile: File,
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir = bookDir(bookId).apply { mkdirs() }
            val dest = File(dir, entry.fileName)
            if (sourceFile.canonicalFile != dest.canonicalFile) {
                sourceFile.copyTo(dest, overwrite = true)
            }
            val prev = readManifestFile(dir)
            val updatedChapters = prev?.chapters.orEmpty()
                .filterNot { it.sectionIdx == entry.sectionIdx }
                .plus(entry)
                .sortedBy { it.sectionIdx }

            // Clean up any old file for this section if the extension changed (e.g. .wav -> .m4a or .mp3)
            prev?.chapter(entry.sectionIdx)?.let { old ->
                if (old.fileName != entry.fileName) File(dir, old.fileName).delete()
            }

            val manifest = BookAudioManifest(
                version = BookAudioManifest.FORMAT_VERSION,
                bookId = bookId,
                bookTitle = bookTitle,
                contentHash = contentHash,
                engine = engine,
                voiceLabel = voiceLabel,
                createdAt = System.currentTimeMillis(),
                chapters = updatedChapters,
            )
            writeManifestFile(dir, manifest)
            _manifests.value = _manifests.value + (bookId to manifest)
        }
    }

    suspend fun saveFullManifest(bookId: String, manifest: BookAudioManifest) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir = bookDir(bookId).apply { mkdirs() }
            writeManifestFile(dir, manifest)
            _manifests.value = _manifests.value + (bookId to manifest)
        }
    }

    suspend fun deleteChapterAudio(bookId: String, sectionIdx: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir = bookDir(bookId)
            val prev = readManifestFile(dir) ?: return@withLock
            val removed = prev.chapter(sectionIdx) ?: return@withLock
            File(dir, removed.fileName).delete()
            val remaining = prev.chapters.filterNot { it.sectionIdx == sectionIdx }
            if (remaining.isEmpty()) {
                dir.deleteRecursively()
                _manifests.value = _manifests.value - bookId
            } else {
                val next = prev.copy(chapters = remaining)
                writeManifestFile(dir, next)
                _manifests.value = _manifests.value + (bookId to next)
            }
        }
    }

    suspend fun deleteBookAudio(bookId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            bookDir(bookId).deleteRecursively()
            _manifests.value = _manifests.value - bookId
        }
    }

    fun reloadAllSync() {
        val root = rootDir
        if (!root.isDirectory) {
            _manifests.value = emptyMap()
            return
        }
        val map = LinkedHashMap<String, BookAudioManifest>()
        root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            readManifestFile(dir)?.let { m -> map[m.bookId] = m }
        }
        _manifests.value = map
    }

    private fun readManifestFile(dir: File): BookAudioManifest? {
        val file = File(dir, MANIFEST_FILE)
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<BookAudioManifest>(file.readText()) }.getOrNull()
    }

    private fun writeManifestFile(dir: File, manifest: BookAudioManifest) {
        val tmp = File(dir, "$MANIFEST_FILE.tmp")
        tmp.writeText(json.encodeToString(BookAudioManifest.serializer(), manifest))
        tmp.renameTo(File(dir, MANIFEST_FILE))
    }

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "book" }

    companion object {
        const val MANIFEST_FILE = "manifest.json"
    }
}
