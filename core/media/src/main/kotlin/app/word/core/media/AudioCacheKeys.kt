package app.word.core.media

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import app.word.core.model.ChapterRef

/**
 * Cache keys for chapter audio, shared by playback and downloads so a downloaded chapter is found offline.
 *
 * Until key version 2 the key was the bare `word://audio/{book}/{chapter}` URI, so bytes cached before the source
 * changed (for example truncated audio later replaced by full-length files) were served forever. The key now
 * carries a version suffix: bump [VERSION] whenever the audio behind a URI changes, and every older span stops
 * matching. [AudioDownloads] clears what is left behind by older versions.
 */
object AudioCacheKeys {
    const val VERSION = 2
    private const val SEPARATOR = "#v"

    fun forRef(ref: ChapterRef): String = ref.mediaId + SEPARATOR + VERSION

    fun forUri(uri: Uri): String = uri.toString().let { if (it.startsWith(ChapterRef.MEDIA_PREFIX) && SEPARATOR !in it) it + SEPARATOR + VERSION else it }

    /** True if [key] is a chapter key of the current [VERSION]. */
    fun isCurrent(key: String): Boolean = key.endsWith(SEPARATOR + VERSION)

    /** An explicit [DataSpec.key] (set by downloads) wins, so both paths end up with the same key. */
    val factory = CacheKeyFactory { spec: DataSpec -> spec.key ?: forUri(spec.uri) }
}
