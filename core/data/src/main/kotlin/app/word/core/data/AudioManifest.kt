package app.word.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** Duration and size of one chapter's Opus file, from `audio-opus/manifest.json`. */
data class AudioEntry(val durationMs: Long, val bytes: Long)

/** Totals over a set of chapters. */
data class AudioTotals(val chapters: Int, val durationMs: Long, val bytes: Long) {
    companion object { val EMPTY = AudioTotals(0, 0, 0) }
}

@Serializable
private data class ManifestRow(val book: String, val chapter: Int, val duration: Double = 0.0, val bytes: Long = 0)

/**
 * Parsed manifest, keyed by (book name, chapter). A chapter that is absent from a non-empty manifest has no
 * audio (e.g. Galatians 1-6 for now). An empty manifest means "unknown", so nothing is considered missing.
 */
class AudioManifest(private val entries: Map<Pair<String, Int>, AudioEntry>) {
    val isEmpty: Boolean get() = entries.isEmpty()
    val size: Int get() = entries.size

    fun entry(bookName: String, chapter: Int): AudioEntry? = entries[bookName to chapter]

    /** False only when the manifest is known and lacks this chapter. */
    fun hasAudio(bookName: String, chapter: Int): Boolean = isEmpty || entries.containsKey(bookName to chapter)

    fun bookTotals(bookName: String): AudioTotals {
        var n = 0; var d = 0L; var b = 0L
        for ((k, v) in entries) if (k.first == bookName) { n++; d += v.durationMs; b += v.bytes }
        return AudioTotals(n, d, b)
    }

    fun totals(): AudioTotals =
        AudioTotals(entries.size, entries.values.sumOf { it.durationMs }, entries.values.sumOf { it.bytes })

    companion object {
        val EMPTY = AudioManifest(emptyMap())
        private val json = Json { ignoreUnknownKeys = true }

        /** Lenient: malformed input yields an empty manifest instead of throwing. */
        fun parse(text: String): AudioManifest = try {
            val rows = json.decodeFromString<List<ManifestRow>>(text)
            AudioManifest(rows.associate { (it.book to it.chapter) to AudioEntry((it.duration * 1000).toLong(), it.bytes) })
        } catch (_: Exception) {
            EMPTY
        }
    }
}

/** Loads the bundled manifest asset lazily on first use. */
@Singleton
class AudioManifestRepository @Inject constructor(@ApplicationContext private val context: Context) {
    val manifest: AudioManifest by lazy {
        try {
            AudioManifest.parse(context.assets.open("audio_manifest.json").bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            AudioManifest.EMPTY
        }
    }
}
