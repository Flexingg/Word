package app.word.core.media

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import app.word.core.data.AudioSettingsRepository
import app.word.core.model.ChapterRef
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown when neither the preferred nor the fallback file exists: the chapter has no audio. */
class NoAudioException(val chapter: ChapterRef) : IOException("No audio for chapter ${chapter.mediaId}")

/**
 * Maps the stable `word://audio/{book}/{chapter}` URI to a real URL: tries the preferred extension (opus)
 * with a HEAD request and falls back to mp3 on 404 or any error. Runs on ExoPlayer's loader thread, so
 * blocking calls are fine. Results are memoised per config so seeks do not re-probe.
 */
@Singleton
class AudioSourceResolver @Inject constructor(
    private val catalog: AudioCatalog,
    private val settings: AudioSettingsRepository,
) : ResolvingDataSource.Resolver {

    private data class Memo(val resolution: AudioResolution, val at: Long)

    private val memo = ConcurrentHashMap<String, Memo>()

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val ref = ChapterRef.fromMediaId(dataSpec.uri.toString()) ?: return dataSpec
        val config = runBlocking { AudioConfig.from(settings.current()) }
        runBlocking { catalog.ensureLoaded() }
        val bookName = catalog.book(ref.book)?.name ?: throw NoAudioException(ref)

        val key = "${ref.mediaId}|${config.baseUrl}|${config.preferredExt}"
        val now = System.currentTimeMillis()
        val cached = memo[key]?.takeIf { it.resolution is AudioResolution.Found || now - it.at < MISSING_TTL_MS }
        val resolution = cached?.resolution ?: AudioUrls.resolve(
            AudioUrls.candidates(config, bookName, ref.chapter), config.extensions, ::head,
        ).also { if (it !is AudioResolution.Unreachable) memo[key] = Memo(it, now) }

        return when (resolution) {
            is AudioResolution.Found -> dataSpec.withUri(Uri.parse(resolution.url))
            is AudioResolution.Unreachable -> dataSpec.withUri(Uri.parse(resolution.url))
            AudioResolution.Missing -> {
                catalog.markMissing(ref)
                throw NoAudioException(ref)
            }
        }
    }

    override fun resolveReportedUri(uri: Uri): Uri = uri

    /** HTTP status of a HEAD request, or null on a transport error. */
    private fun head(url: String): Int? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = true
            }
            conn.responseCode
        } catch (_: IOException) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private companion object {
        const val MISSING_TTL_MS = 10 * 60_000L
    }
}
