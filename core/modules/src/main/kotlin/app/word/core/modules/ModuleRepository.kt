package app.word.core.modules

import android.content.Context
import app.word.core.model.VerseId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** One installed module's text for a verse. */
data class ModuleHit(val module: ModuleInfo, val entry: ModuleEntry)

/** Progress of the import running now, or how the last one ended. */
sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val name: String, val fraction: Float) : ImportState
    data class Done(val module: ModuleInfo) : ImportState
    data class Failed(val message: String) : ImportState
}

/**
 * The module library: imports user-supplied files, keeps each module in its own SQLite file below
 * `filesDir/modules/` (and the original below `modules/src/`, so the library can be exported again), and answers
 * "what do my modules say about this verse". Nothing here touches Word's Room databases.
 */
@Singleton
class ModuleRepository(
    private val root: File,
    private val scope: CoroutineScope,
) {
    @Inject constructor(@ApplicationContext context: Context) :
        this(File(context.filesDir, "modules"), CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val srcDir = File(root, "src")
    private val registry = ModuleRegistry(File(root, "registry.json"))
    private val importers = ModuleImporters(File(root, "tmp"))
    private val lock = Mutex()
    private val readers = HashMap<String, ModuleReader>()
    private val json = Json { ignoreUnknownKeys = true }

    private val _modules = MutableStateFlow<List<ModuleInfo>>(emptyList())
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)

    /** Installed modules, by type then name. */
    val modules: StateFlow<List<ModuleInfo>> = _modules.asStateFlow()
    val importState: StateFlow<ImportState> = _state.asStateFlow()

    init {
        _modules.value = registry.load().filter { File(root, "${it.id}.db").isFile }.sorted()
        File(root, "tmp").deleteRecursively() // leftovers of an import the app died in
    }

    fun clearImportState() {
        if (_state.value !is ImportState.Running) _state.value = ImportState.Idle
    }

    /**
     * Imports [input] (named [displayName]) in the background, so it carries on when the screen is left.
     * Watch [importState]. Returns false when another import is still running.
     */
    fun startImport(displayName: String, input: InputStream): Boolean {
        if (_state.value is ImportState.Running) { input.close(); return false }
        _state.value = ImportState.Running(displayName, 0f)
        scope.launch {
            _state.value = runCatching { input.use { importStream(displayName, it) } }.fold(
                onSuccess = { ImportState.Done(it) },
                onFailure = { ImportState.Failed(it.message ?: "Import failed") },
            )
        }
        return true
    }

    /** Copies [input] aside as the kept original, then imports it. Throws [ImportException] with a readable reason. */
    suspend fun importStream(displayName: String, input: InputStream): ModuleInfo = withContext(Dispatchers.IO) {
        val ext = displayName.substringAfterLast('.', "bin").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
        srcDir.mkdirs()
        val incoming = File(srcDir, ".incoming-${System.nanoTime()}.$ext")
        try {
            incoming.outputStream().use { input.copyTo(it) }
            importFile(incoming, displayName)
        } finally {
            incoming.delete()
        }
    }

    /** Imports [file]; on success keeps a copy as `src/<id>.<ext>`. An installed module with the same id is replaced. */
    suspend fun importFile(file: File, displayName: String): ModuleInfo = lock.withLock {
        withContext(Dispatchers.IO) {
            val source = ImportSource(file, displayName)
            val tmpDb = File(root, "tmp/import-${System.nanoTime()}.db")
            val writer = ModuleWriter(tmpDb)
            try {
                importers.import(source, writer) { f -> _state.update { if (it is ImportState.Running) it.copy(fraction = f) else it } }
                val id = writer.moduleMeta?.id ?: throw ImportException("Nothing was imported.")
                val keptName = "$id.${source.extension.ifEmpty { "bin" }}"
                val info = writer.finish(keptName, displayName, System.currentTimeMillis())
                install(info, tmpDb, file)
            } catch (e: ImportException) {
                writer.abort()
                throw e
            } catch (e: CancellationException) {
                writer.abort()
                throw e
            } catch (e: Exception) {
                writer.abort()
                throw ImportException("Import failed: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    private fun install(info: ModuleInfo, tmpDb: File, original: File?): ModuleInfo {
        readers.remove(info.id)?.close()
        val target = File(root, "${info.id}.db")
        target.delete()
        if (!tmpDb.renameTo(target)) {
            tmpDb.copyTo(target, overwrite = true)
            tmpDb.delete()
        }
        // An older original of the same module may have another extension; keep only the new one.
        srcDir.listFiles { f -> f.name.substringBeforeLast('.') == info.id }?.forEach { it.delete() }
        if (original != null && info.sourceFile.isNotEmpty()) {
            srcDir.mkdirs()
            original.copyTo(File(srcDir, info.sourceFile), overwrite = true)
        }
        val existing = _modules.value.firstOrNull { it.id == info.id }
        val stored = info.copy(
            sizeBytes = target.length(),
            synced = info.synced || (existing?.synced == true),
            circleIds = (info.circleIds + existing?.circleIds.orEmpty()).distinct(),
        )
        _modules.update { (it.filter { m -> m.id != info.id } + stored).sorted() }
        registry.save(_modules.value)
        return stored
    }

    suspend fun delete(id: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            val info = _modules.value.firstOrNull { it.id == id } ?: return@withContext
            readers.remove(id)?.close()
            File(root, "$id.db").delete()
            if (info.sourceFile.isNotEmpty()) File(srcDir, info.sourceFile).delete()
            _modules.update { list -> list.filter { it.id != id } }
            registry.save(_modules.value)
        }
    }

    fun module(id: String): ModuleInfo? = _modules.value.firstOrNull { it.id == id }

    // ----- reading ------------------------------------------------------------------------------------------

    private fun reader(id: String): ModuleReader? = synchronized(readers) {
        readers[id] ?: File(root, "$id.db").takeIf { it.isFile }?.let { runCatching { ModuleReader(it) }.getOrNull() }?.also { readers[id] = it }
    }

    /** The text module [moduleId] has for [verse] (for a commentary, the narrowest entry covering it). */
    suspend fun textFor(moduleId: String, verse: VerseId): String? = withContext(Dispatchers.IO) { reader(moduleId)?.textFor(verse) }

    /** Every installed commentary's entries for [verse]. */
    suspend fun commentaryFor(verse: VerseId): List<ModuleHit> = withContext(Dispatchers.IO) {
        modules.value.filter { it.type == ModuleType.COMMENTARY }.flatMap { m ->
            reader(m.id)?.covering(verse).orEmpty().map { ModuleHit(m, it) }
        }
    }

    /**
     * Commentary for a whole chapter: each commentary's chapter introduction (when it has one) followed by its
     * entries for the chapter's first verse.
     */
    suspend fun commentaryForChapter(book: Int, chapter: Int): List<ModuleHit> = withContext(Dispatchers.IO) {
        val intro = VerseId.of(book, chapter, 0)
        val first = VerseId.of(book, chapter, 1)
        modules.value.filter { it.type == ModuleType.COMMENTARY }.flatMap { m ->
            val r = reader(m.id) ?: return@flatMap emptyList()
            (r.covering(intro) + r.covering(first)).distinctBy { it.start.value to it.end.value }.map { ModuleHit(m, it) }
        }
    }

    /** [verse] in every installed Bible, in module order. */
    suspend fun compare(verse: VerseId): List<Pair<ModuleInfo, String>> = withContext(Dispatchers.IO) {
        modules.value.filter { it.type == ModuleType.BIBLE }.mapNotNull { m -> reader(m.id)?.textFor(verse)?.let { m to it } }
    }

    suspend fun tableOfContents(bookId: String): List<BookSection> = withContext(Dispatchers.IO) { reader(bookId)?.tableOfContents().orEmpty() }

    suspend fun section(bookId: String, index: Int): BookSection? = withContext(Dispatchers.IO) { reader(bookId)?.section(index) }

    suspend fun blocks(bookId: String, sectionIdx: Int): List<BookBlock> = withContext(Dispatchers.IO) {
        reader(bookId)?.blocks(sectionIdx).orEmpty()
    }

    suspend fun blockExcerpt(bookId: String, sectionIdx: Int, blockIdx: Int, maxChars: Int = 200): String = withContext(Dispatchers.IO) {
        reader(bookId)?.blockExcerpt(sectionIdx, blockIdx, maxChars).orEmpty()
    }

    suspend fun refsInSection(bookId: String, sectionIdx: Int): List<BookBibleRef> = withContext(Dispatchers.IO) {
        val title = module(bookId)?.name.orEmpty()
        reader(bookId)?.refsInSection(sectionIdx, bookId, title).orEmpty()
    }

    suspend fun bibleBacklinks(verseStart: Int, verseEnd: Int = verseStart): List<BookBibleRef> = withContext(Dispatchers.IO) {
        modules.value.filter { it.type == ModuleType.BOOK }.flatMap { m ->
            reader(m.id)?.refsForVerse(verseStart, verseEnd, m.id, m.name).orEmpty()
        }
    }

    suspend fun searchBooks(query: String, bookId: String? = null, limit: Int = 50): List<BookSearchHit> = withContext(Dispatchers.IO) {
        val books = modules.value.filter { it.type == ModuleType.BOOK && (bookId == null || it.id == bookId) }
        val out = ArrayList<BookSearchHit>()
        for (m in books) {
            val remaining = (limit - out.size).coerceAtLeast(0)
            if (remaining == 0) break
            out += reader(m.id)?.searchBlocks(query, m.id, m.name, remaining).orEmpty()
        }
        out
    }

    suspend fun exportChapters(bookId: String): List<BookChapterPayload> = withContext(Dispatchers.IO) {
        reader(bookId)?.allSections().orEmpty()
    }

    /** Installs or updates a book module downloaded from personal cloud sync or a Circle without needing the raw EPUB file. */
    suspend fun installSyncedBook(
        id: String,
        title: String,
        author: String = "",
        language: String = "",
        about: String = "",
        format: String = "epub",
        contentHash: String = "",
        chapters: List<BookChapterPayload>,
        synced: Boolean = false,
        circleIds: List<String> = emptyList(),
    ): ModuleInfo = lock.withLock {
        withContext(Dispatchers.IO) {
            if (chapters.isEmpty()) throw ImportException("Book has no chapters.")
            val tmpDb = File(root, "tmp/sync-${System.nanoTime()}.db")
            val writer = ModuleWriter(tmpDb)
            try {
                writer.begin(
                    ModuleMeta(
                        id = id,
                        name = title,
                        type = ModuleType.BOOK,
                        language = language,
                        about = about,
                        format = format,
                        author = author,
                        contentHash = contentHash,
                    ),
                )
                for (c in chapters.sortedBy { it.idx }) {
                    writer.section(c.level.coerceAtLeast(1), c.title, c.text)
                }
                val baseInfo = writer.finish(sourceFile = "", sourceName = title, importedAt = System.currentTimeMillis())
                val flagged = baseInfo.copy(synced = synced, circleIds = circleIds.distinct())
                install(flagged, tmpDb, original = null)
            } catch (e: ImportException) {
                writer.abort()
                throw e
            } catch (e: CancellationException) {
                writer.abort()
                throw e
            } catch (e: Exception) {
                writer.abort()
                throw ImportException("Failed to install synced book: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    suspend fun updateBookFlags(
        bookId: String,
        synced: Boolean? = null,
        addCircleId: String? = null,
        removeCircleId: String? = null,
    ): ModuleInfo? = lock.withLock {
        withContext(Dispatchers.IO) {
            var updated: ModuleInfo? = null
            _modules.update { list ->
                list.map { m ->
                    if (m.id != bookId) m
                    else {
                        val nextCircles = m.circleIds.toMutableList()
                        if (addCircleId != null && addCircleId !in nextCircles) nextCircles += addCircleId
                        if (removeCircleId != null) nextCircles.remove(removeCircleId)
                        m.copy(
                            synced = synced ?: m.synced,
                            circleIds = nextCircles.distinct(),
                        ).also { updated = it }
                    }
                }
            }
            if (updated != null) registry.save(_modules.value)
            updated
        }
    }

    // ----- export and restore -------------------------------------------------------------------------------

    @Serializable
    private class Manifest(val files: List<ManifestFile>)

    @Serializable
    private class ManifestFile(val file: String, val name: String)

    /** Writes the kept originals to [out] as a zip (plus a manifest naming them), for Import library to read back. */
    suspend fun exportLibrary(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val kept = _modules.value.filter { it.sourceFile.isNotEmpty() && File(srcDir, it.sourceFile).isFile }
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            val manifest = Manifest(kept.map { ManifestFile(it.sourceFile, it.sourceName.ifEmpty { it.sourceFile }) })
            zip.write(json.encodeToString(manifest).toByteArray())
            zip.closeEntry()
            for (m in kept) {
                zip.putNextEntry(ZipEntry("src/${m.sourceFile}"))
                File(srcDir, m.sourceFile).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        kept.size
    }

    /** Re-imports every original in a zip written by [exportLibrary]; returns the modules that were restored. */
    suspend fun importLibrary(input: InputStream): List<ModuleInfo> = withContext(Dispatchers.IO) {
        srcDir.mkdirs()
        val bundle = File(srcDir, ".library-${System.nanoTime()}.zip")
        try {
            bundle.outputStream().use { input.copyTo(it) }
            ZipFile(bundle).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST) ?: throw ImportException("This is not a library export (no $MANIFEST inside).")
                val manifest = json.decodeFromString<Manifest>(zip.getInputStream(manifestEntry).use { it.readBytes().decodeToString() })
                manifest.files.mapNotNull { f ->
                    val entry = zip.getEntry("src/${f.file}") ?: return@mapNotNull null
                    val tmp = File(srcDir, ".restore-${System.nanoTime()}.${f.file.substringAfterLast('.', "bin")}")
                    try {
                        zip.getInputStream(entry).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                        importFile(tmp, f.name)
                    } finally {
                        tmp.delete()
                    }
                }
            }
        } finally {
            bundle.delete()
        }
    }

    private fun List<ModuleInfo>.sorted(): List<ModuleInfo> = sortedWith(compareBy({ it.type.ordinal }, { it.name.lowercase() }))

    private companion object {
        const val MANIFEST = "library.json"
    }
}
