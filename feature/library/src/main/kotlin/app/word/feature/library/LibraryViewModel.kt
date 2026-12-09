package app.word.feature.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Circle
import app.word.core.circles.CircleBookChapter
import app.word.core.circles.CircleBookTocEntry
import app.word.core.circles.CirclesRepository
import app.word.core.data.BookProgress
import app.word.core.data.BookStudyRepository
import app.word.core.modules.BookChapterPayload
import app.word.core.modules.BookSection
import app.word.core.modules.ImportException
import app.word.core.modules.ImportState
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleRepository
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import app.word.core.sync.BookCloudSync
import app.word.core.sync.CloudBookChapter
import app.word.core.sync.CloudBookMeta
import app.word.core.sync.CloudBookTocEntry
import app.word.core.tts.BookAudioManifest
import app.word.core.tts.BookAudioPackager
import app.word.core.tts.BookAudioStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ModuleRepository,
    private val bookCloudSync: BookCloudSync,
    accountManager: AccountManager,
    bookStudy: BookStudyRepository,
    private val circlesRepo: CirclesRepository,
    audioStore: BookAudioStore,
    private val audioPackager: BookAudioPackager,
) : ViewModel() {
    val modules: StateFlow<List<ModuleInfo>> = repository.modules
    val importState: StateFlow<ImportState> = repository.importState
    val account: StateFlow<Account?> = accountManager.account
    val circlesAvailable: Boolean = circlesRepo.available
    val circles: StateFlow<List<Circle>> = circlesRepo.circles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookProgress: StateFlow<Map<String, BookProgress>> = bookStudy.observeAllProgress()
        .map { list -> list.associateBy { it.bookId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val audioManifests: StateFlow<Map<String, BookAudioManifest>> = audioStore.manifests

    private val _cloudBooks = MutableStateFlow<List<CloudBookMeta>>(emptyList())
    val cloudBooks: StateFlow<List<CloudBookMeta>> = _cloudBooks.asStateFlow()

    private val _busyBookIds = MutableStateFlow<Set<String>>(emptySet())
    val busyBookIds: StateFlow<Set<String>> = _busyBookIds.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    init {
        viewModelScope.launch {
            account.collect { acc ->
                if (acc != null) refreshCloudBooks()
                else _cloudBooks.value = emptyList()
            }
        }
    }

    fun refreshCloudBooks() {
        if (account.value == null) return
        viewModelScope.launch {
            runCatching { bookCloudSync.listCloudBooks() }
                .onSuccess { _cloudBooks.value = it }
        }
    }

    fun toggleCloudSync(module: ModuleInfo, enabled: Boolean) {
        if (account.value == null) {
            _messages.tryEmit("Sign in to sync books across your devices.")
            return
        }
        viewModelScope.launch {
            _busyBookIds.update { it + module.id }
            try {
                if (enabled) {
                    val toc = repository.tableOfContents(module.id)
                        .map { CloudBookTocEntry(it.index, it.level, it.title) }
                    val chapters = repository.exportChapters(module.id)
                        .map { CloudBookChapter(it.idx, it.level, it.title, it.text) }
                    val meta = CloudBookMeta(
                        id = module.id,
                        title = module.name,
                        author = module.author,
                        language = module.language,
                        about = module.about,
                        format = module.format,
                        contentHash = module.contentHash,
                        sectionCount = chapters.size,
                        toc = toc,
                    )
                    bookCloudSync.uploadBook(meta, chapters)
                    repository.updateBookFlags(module.id, synced = true)
                    _messages.tryEmit("Synced ${module.name} across your devices")
                } else {
                    bookCloudSync.deleteBook(module.id)
                    repository.updateBookFlags(module.id, synced = false)
                    _messages.tryEmit("Removed ${module.name} from cloud sync")
                }
                refreshCloudBooks()
            } catch (t: Throwable) {
                _messages.tryEmit("Cloud sync failed: ${t.message ?: "error"}")
            } finally {
                _busyBookIds.update { it - module.id }
            }
        }
    }

    fun shareBookToCircle(module: ModuleInfo, cid: String) {
        if (account.value == null) {
            _messages.tryEmit("Sign in to share books with a Circle.")
            return
        }
        viewModelScope.launch {
            _busyBookIds.update { it + module.id }
            try {
                val toc = repository.tableOfContents(module.id)
                    .map { CircleBookTocEntry(it.index, it.level, it.title) }
                val chapters = repository.exportChapters(module.id)
                    .map { CircleBookChapter(it.idx, it.level, it.title, it.text) }
                circlesRepo.shareBook(
                    cid = cid,
                    bookId = module.id,
                    title = module.name,
                    author = module.author,
                    language = module.language,
                    about = module.about,
                    format = module.format,
                    contentHash = module.contentHash,
                    toc = toc,
                    chapters = chapters,
                ).getOrThrow()
                repository.updateBookFlags(module.id, addCircleId = cid)
                _messages.tryEmit("Shared ${module.name} with Circle")
            } catch (t: Throwable) {
                _messages.tryEmit("Could not share book: ${t.message ?: "error"}")
            } finally {
                _busyBookIds.update { it - module.id }
            }
        }
    }

    fun downloadCloudBook(meta: CloudBookMeta) {
        viewModelScope.launch {
            _busyBookIds.update { it + meta.id }
            try {
                val pair = bookCloudSync.downloadBook(meta.id)
                    ?: throw ImportException("Book not found in cloud.")
                val (downloadedMeta, chapters) = pair
                repository.installSyncedBook(
                    id = downloadedMeta.id,
                    title = downloadedMeta.title,
                    author = downloadedMeta.author,
                    language = downloadedMeta.language,
                    about = downloadedMeta.about,
                    format = downloadedMeta.format,
                    contentHash = downloadedMeta.contentHash,
                    chapters = chapters.map { BookChapterPayload(it.idx, it.level, it.title, it.text) },
                    synced = true,
                )
                _messages.tryEmit("Downloaded ${downloadedMeta.title}")
            } catch (t: Throwable) {
                _messages.tryEmit("Download failed: ${t.message ?: "error"}")
            } finally {
                _busyBookIds.update { it - meta.id }
            }
        }
    }

    /** Imports the file the user picked. The copy and the import run in the background (see [importState]). */
    fun importModule(uri: Uri) {
        val resolver = context.contentResolver
        val input = runCatching { resolver.openInputStream(uri) }.getOrNull()
        if (input == null) { _messages.tryEmit("Could not open that file."); return }
        if (!repository.startImport(displayName(uri), input)) _messages.tryEmit("An import is already running.")
    }

    fun dismissImportResult() = repository.clearImportState()

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id); _messages.tryEmit("Module removed") }
    }

    fun exportLibrary(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val out = context.contentResolver.openOutputStream(uri) ?: error("Could not write there.")
                out.use { repository.exportLibrary(it) }
            }
            _messages.tryEmit(result.fold({ "Exported $it module${if (it == 1) "" else "s"}" }, { "Export failed: ${it.message}" }))
        }
    }

    fun importLibrary(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: error("Could not open that file.")
                input.use { repository.importLibrary(it) }
            }
            _messages.tryEmit(
                result.fold(
                    { "Restored ${it.size} module${if (it.size == 1) "" else "s"}" },
                    { if (it is ImportException) it.message.orEmpty() else "Restore failed: ${it.message}" },
                ),
            )
        }
    }

    fun importAudioPack(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: error("Could not open that file.")
                input.use { audioPackager.importPack(it, repository.modules.value) }
            }
            _messages.tryEmit(
                result.fold(
                    { r ->
                        val suffix = if (r.matchedInstalledBook) "" else " (import the book file to play it)"
                        "Imported ${r.chapterCount} audio chapter${if (r.chapterCount == 1) "" else "s"} for ${r.bookTitle}$suffix"
                    },
                    { e -> "Audio import failed: ${e.message ?: "error"}" },
                ),
            )
        }
    }

    suspend fun tableOfContents(id: String): List<BookSection> = repository.tableOfContents(id)

    suspend fun section(id: String, index: Int): BookSection? = repository.section(id, index)

    fun module(id: String): ModuleInfo? = repository.module(id)

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "module"
    }
}
