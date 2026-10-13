package app.word.core.media

import android.content.Context
import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import app.word.core.data.AudioSettingsRepository
import app.word.core.model.ChapterRef
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadStatus { Queued, Downloading, Completed, Failed, Stopped }

data class ChapterDownload(val status: DownloadStatus, val percent: Float, val bytes: Long)

/**
 * Explicit chapter downloads on Media3's [DownloadManager] into the non-evicting download cache. The
 * "Wi-Fi only" setting maps to the manager's network requirement.
 */
@Singleton
class AudioDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: MediaStorage,
    private val catalog: AudioCatalog,
    private val settings: AudioSettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _downloads = MutableStateFlow<Map<ChapterRef, ChapterDownload>>(emptyMap())
    val downloads: StateFlow<Map<ChapterRef, ChapterDownload>> = _downloads.asStateFlow()

    /** Set when downloads from before the cache-key change are being replaced; shown on the Downloads tab. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun dismissNotice() { _notice.value = null }

    private val prefs by lazy { context.getSharedPreferences("audio_cache", Context.MODE_PRIVATE) }

    /** Download ids from before cache-key versioning that are still being removed. */
    private val legacyPending = HashSet<String>()

    /** Created on the main thread (the DownloadManager application looper). */
    val manager: DownloadManager by lazy {
        DownloadManager(
            context, storage.databaseProvider, storage.downloadCache, storage.upstreamFactory,
            Executors.newFixedThreadPool(3),
        ).apply {
            maxParallelDownloads = 3
            addListener(object : DownloadManager.Listener {
                override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                    put(download)
                }
                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                    idOf(download.request.id)?.let { ref -> _downloads.value = _downloads.value - ref }
                    if (legacyPending.remove(download.request.id) && legacyPending.isEmpty()) finishMigration()
                }
            })
        }
    }

    init {
        scope.launch {
            // Apply the Wi-Fi setting and load persisted downloads.
            val m = manager
            val initial = withContext(Dispatchers.IO) {
                m.downloadIndex.getDownloads().use { c -> generateSequence { if (c.moveToNext()) c.download else null }.toList() }
            }
            initial.forEach(::put)
            migrateCacheKeys(m, initial)
            launch {
                settings.settings.map { it.downloadWifiOnly }.distinctUntilChanged().collect { wifi ->
                    m.requirements = Requirements(if (wifi) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
                }
            }
            // The manager only reports state changes; poll for byte progress while something is active.
            while (true) {
                delay(1_000)
                m.currentDownloads.forEach(::put)
            }
        }
    }

    /** Only ids of the current key version map to a chapter; legacy ids (`book/chapter`) are being removed. */
    private fun idOf(id: String): ChapterRef? =
        if (id.startsWith(ID_PREFIX)) ChapterRef.fromMediaId(ChapterRef.MEDIA_PREFIX + id.removePrefix(ID_PREFIX)) else null

    private fun idFor(ref: ChapterRef) = "$ID_PREFIX${ref.book}/${ref.chapter}"

    /**
     * One-time migration to [AudioCacheKeys.VERSION]. Cached bytes under the old bare-URI keys may be from audio
     * that has since been replaced, so: the stream cache is cleared, every old download is removed (which deletes
     * its spans) and queued again under a new id and the versioned key, and leftover old-key spans are purged.
     */
    private suspend fun migrateCacheKeys(m: DownloadManager, initial: List<Download>) {
        if (prefs.getInt(KEY_VERSION, 1) >= AudioCacheKeys.VERSION) return
        withContext(Dispatchers.IO) { storage.clearStreamCache() }
        val legacy = initial.filter { !it.request.id.startsWith(ID_PREFIX) }
        val refs = legacy.mapNotNull { d -> ChapterRef.fromMediaId(ChapterRef.MEDIA_PREFIX + d.request.id) }.distinct()
        if (legacy.isEmpty()) { finishMigration(); return }
        legacyPending += legacy.map { it.request.id }
        refs.forEach { m.addDownload(request(it)) }
        legacy.forEach { m.removeDownload(it.request.id) }
        if (refs.isNotEmpty()) {
            _notice.value = "The audio files were updated, so ${refs.size} downloaded chapter${if (refs.size == 1) "" else "s"} " +
                "are being downloaded again. They stay playable once finished."
            try { DownloadService.start(context, AudioDownloadService::class.java) } catch (_: Exception) { }
        }
    }

    private fun finishMigration() {
        scope.launch {
            withContext(Dispatchers.IO) { storage.purgeOldKeys(storage.downloadCache) }
            prefs.edit().putInt(KEY_VERSION, AudioCacheKeys.VERSION).apply()
        }
    }

    private fun put(d: Download) {
        val ref = idOf(d.request.id) ?: return
        val status = when (d.state) {
            Download.STATE_COMPLETED -> DownloadStatus.Completed
            Download.STATE_DOWNLOADING -> DownloadStatus.Downloading
            Download.STATE_FAILED -> DownloadStatus.Failed
            Download.STATE_STOPPED -> DownloadStatus.Stopped
            Download.STATE_REMOVING -> return
            else -> DownloadStatus.Queued
        }
        val pct = if (d.state == Download.STATE_COMPLETED) 100f else d.percentDownloaded.coerceAtLeast(0f)
        _downloads.value = _downloads.value + (ref to ChapterDownload(status, pct, d.bytesDownloaded))
    }

    private fun request(ref: ChapterRef) =
        DownloadRequest.Builder(idFor(ref), Uri.parse(ref.mediaId))
            .setCustomCacheKey(AudioCacheKeys.forRef(ref))
            .build()

    /** Queues all given chapters that have audio and are not already downloaded. */
    fun download(chapters: List<ChapterRef>) {
        val current = _downloads.value
        val todo = chapters.filter { catalog.hasAudio(it) && current[it]?.status.let { s -> s != DownloadStatus.Completed && s != DownloadStatus.Downloading && s != DownloadStatus.Queued } }
        if (todo.isEmpty()) return
        todo.forEach { manager.addDownload(request(it)) }
        try {
            DownloadService.start(context, AudioDownloadService::class.java)
        } catch (_: Exception) {
            // Not allowed to start a foreground service right now; the manager still downloads while the app lives.
        }
    }

    fun remove(chapters: List<ChapterRef>) {
        chapters.forEach { manager.removeDownload(idFor(it)) }
    }

    fun removeAll() { manager.removeAllDownloads() }

    fun completed(): List<ChapterRef> =
        _downloads.value.filterValues { it.status == DownloadStatus.Completed }.keys.sortedWith(compareBy({ it.book }, { it.chapter }))

    fun storageInfo(): StorageInfo = storage.info()
    fun clearStreamCache() = storage.clearStreamCache()

    private companion object {
        const val ID_PREFIX = "v2/"
        const val KEY_VERSION = "key_version"
    }
}
