package app.word.feature.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.AudioManifest
import app.word.core.data.AudioSettings
import app.word.core.data.AudioSettingsRepository
import app.word.core.data.ListeningProgress
import app.word.core.data.ListeningProgressRepository
import app.word.core.data.UserRepository
import app.word.core.media.AudioCatalog
import app.word.core.media.AudioDownloads
import app.word.core.media.ChapterDownload
import app.word.core.media.DownloadStatus
import app.word.core.media.PlaybackController
import app.word.core.media.StorageInfo
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the book browser shows for one book. */
data class BookRow(
    val book: Book,
    val audioChapters: Int,
    val durationMs: Long,
    val bytes: Long,
    val downloaded: Int,
    val active: Int,
    val downloadPercent: Float,
    val failed: Int = 0,
    val stopped: Int = 0,
)

@HiltViewModel
class AudioViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val catalog: AudioCatalog,
    private val downloads: AudioDownloads,
    progressRepo: ListeningProgressRepository,
    private val settingsRepo: AudioSettingsRepository,
    users: UserRepository,
) : ViewModel() {
    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books.asStateFlow()
    val manifest: AudioManifest get() = catalog.manifest

    /** Verses waiting in the study queue. */
    val flagCount: StateFlow<Int> =
        users.flags.map { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val last: StateFlow<ListeningProgress?> =
        progressRepo.last.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val listened: StateFlow<Set<ChapterRef>> =
        progressRepo.listened.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val downloadMap: StateFlow<Map<ChapterRef, ChapterDownload>> = downloads.downloads
    val downloadNotice: StateFlow<String?> = downloads.notice
    fun dismissDownloadNotice() = downloads.dismissNotice()
    val settings: StateFlow<AudioSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioSettings())

    private val _storage = MutableStateFlow<StorageInfo?>(null)
    val storage: StateFlow<StorageInfo?> = _storage.asStateFlow()

    init {
        controller.connect()
        viewModelScope.launch {
            _books.value = withContext(Dispatchers.IO) { catalog.ensureLoaded() }
            refreshStorage()
        }
    }

    fun refreshStorage() {
        viewModelScope.launch { _storage.value = withContext(Dispatchers.IO) { downloads.storageInfo() } }
    }

    fun title(ref: ChapterRef) = catalog.title(ref)
    fun hasAudio(ref: ChapterRef) = catalog.hasAudio(ref)
    fun chaptersOf(book: Book): List<ChapterRef> = (1..book.chapterCount).map { ChapterRef(book.id, it) }
    fun durationOf(ref: ChapterRef): Long = catalog.entry(ref)?.durationMs ?: 0L

    fun rows(map: Map<ChapterRef, ChapterDownload>): List<BookRow> = _books.value.map { b ->
        val totals = catalog.manifest.bookTotals(b.name)
        val chapters = chaptersOf(b)
        val audio = if (catalog.manifest.isEmpty) b.chapterCount else totals.chapters
        var failed = 0; var stopped = 0
        var done = 0; var active = 0; var pct = 0f
        for (c in chapters) {
            val d = map[c] ?: continue
            when (d.status) {
                DownloadStatus.Completed -> done++
                DownloadStatus.Queued, DownloadStatus.Downloading -> { active++; pct += d.percent / 100f }
                DownloadStatus.Failed -> failed++
                DownloadStatus.Stopped -> stopped++
            }
        }
        BookRow(b, audio, totals.durationMs, totals.bytes, done, active, if (active > 0) pct / active else 0f, failed, stopped)
    }

    fun play(ref: ChapterRef, positionMs: Long = 0) = controller.playChapter(ref, positionMs)
    fun resume() = controller.resumeOrPlay()

    fun retry(book: Book) {
        val state = downloadMap.value
        downloads.download(chaptersOf(book).filter { state[it]?.status in setOf(DownloadStatus.Failed, DownloadStatus.Stopped) })
    }

    fun downloadBook(book: Book) = downloads.download(chaptersOf(book))
    fun downloadAll() = downloads.download(_books.value.flatMap(::chaptersOf))
    fun downloadChapter(ref: ChapterRef) = downloads.download(listOf(ref))
    fun removeChapter(ref: ChapterRef) { downloads.remove(listOf(ref)); refreshStorageSoon() }
    fun removeBook(book: Book) { downloads.remove(chaptersOf(book)); refreshStorageSoon() }
    fun removeAll() { downloads.removeAll(); refreshStorageSoon() }
    fun clearStreamCache() { downloads.clearStreamCache(); refreshStorage() }

    private fun refreshStorageSoon() {
        viewModelScope.launch { kotlinx.coroutines.delay(1_500); refreshStorage() }
    }

    fun setWifiOnly(v: Boolean) { viewModelScope.launch { settingsRepo.setDownloadWifiOnly(v) } }
}
