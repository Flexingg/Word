package app.word.core.media

import android.content.Context
import android.os.StatFs
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Disk-space numbers for the storage indicator. */
data class StorageInfo(val downloadedBytes: Long, val streamCacheBytes: Long, val freeBytes: Long, val totalBytes: Long)

/**
 * Two caches: an LRU streaming cache (~300 MB, evictable) and a separate non-evicting download store.
 * Playback reads downloads first, then the streaming cache, then the network.
 */
@Singleton
class MediaStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    resolver: AudioSourceResolver,
) {
    val databaseProvider by lazy { StandaloneDatabaseProvider(context) }

    val streamCache: Cache by lazy {
        SimpleCache(File(context.cacheDir, "audio_stream"), LeastRecentlyUsedCacheEvictor(STREAM_CACHE_BYTES), databaseProvider)
    }

    val downloadCache: Cache by lazy {
        SimpleCache(File(context.filesDir, "audio_downloads"), NoOpCacheEvictor(), databaseProvider)
    }

    private val http = DefaultHttpDataSource.Factory()
        .setUserAgent("Word/1.0 (Android)")
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(20_000)
        .setAllowCrossProtocolRedirects(true)

    /** Network source that turns `word://audio/..` into the opus/mp3 URL. */
    val upstreamFactory: DataSource.Factory = ResolvingDataSource.Factory(http, resolver)

    /** Source for the player: downloads (read-only) -> stream cache -> network. */
    val playbackFactory: DataSource.Factory by lazy {
        val streaming = CacheDataSource.Factory()
            .setCache(streamCache)
            .setCacheKeyFactory(AudioCacheKeys.factory)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        CacheDataSource.Factory()
            .setCache(downloadCache)
            .setCacheKeyFactory(AudioCacheKeys.factory)
            .setUpstreamDataSourceFactory(streaming)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun info(): StorageInfo {
        val stat = StatFs(context.filesDir.absolutePath)
        return StorageInfo(downloadCache.cacheSpace, streamCache.cacheSpace, stat.availableBytes, stat.totalBytes)
    }

    fun clearStreamCache() {
        for (key in streamCache.keys.toList()) streamCache.removeResource(key)
    }

    /** Removes every cached resource in [cache] whose key is not of the current [AudioCacheKeys.VERSION]. */
    fun purgeOldKeys(cache: Cache) {
        for (key in cache.keys.toList()) if (!AudioCacheKeys.isCurrent(key)) cache.removeResource(key)
    }

    companion object {
        const val STREAM_CACHE_BYTES = 300L * 1024 * 1024
    }
}
