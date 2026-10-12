package app.word.core.media

import app.word.core.data.AudioSettings

/** Where chapter audio comes from: a base URL and the preferred file extension (fallback is always mp3). */
data class AudioConfig(
    val baseUrl: String,
    val preferredExt: String,
    val fallbackExt: String = BuildConfig.AUDIO_FALLBACK_EXT,
) {
    /** Extensions in the order they are tried. */
    val extensions: List<String> get() = listOf(preferredExt, fallbackExt).distinct()

    companion object {
        /** BuildConfig defaults overlaid with the user's Settings > Advanced overrides. */
        fun from(settings: AudioSettings) = AudioConfig(
            baseUrl = settings.baseUrlOverride.ifBlank { BuildConfig.AUDIO_BASE_URL },
            preferredExt = settings.extensionOverride.ifBlank { BuildConfig.AUDIO_PREFERRED_EXT },
        )
    }
}

/** What a probe of the candidate URLs concluded. */
sealed interface AudioResolution {
    data class Found(val url: String, val ext: String) : AudioResolution
    /** Every candidate answered 404: this chapter has no audio. */
    data object Missing : AudioResolution
    /** Nothing could be reached (offline, server error). [url] is the last resort to try anyway. */
    data class Unreachable(val url: String) : AudioResolution
}

object AudioUrls {
    /** `1 Chronicles`, 10 -> `1_Chronicles_10` */
    fun fileBase(bookName: String, chapter: Int): String = "${bookName.trim().replace(' ', '_')}_$chapter"

    fun fileName(bookName: String, chapter: Int, ext: String): String =
        "${fileBase(bookName, chapter)}.${ext.trimStart('.')}"

    fun url(baseUrl: String, bookName: String, chapter: Int, ext: String): String =
        baseUrl.trimEnd('/') + "/" + fileName(bookName, chapter, ext)

    fun candidates(config: AudioConfig, bookName: String, chapter: Int): List<String> =
        config.extensions.map { url(config.baseUrl, bookName, chapter, it) }

    /**
     * Whether the preferred (opus) source should be abandoned for the fallback: any non-2xx answer (404 in
     * practice, because the file has not been uploaded yet) or a transport error.
     */
    fun shouldFallback(httpStatus: Int?, transportError: Boolean): Boolean =
        transportError || httpStatus == null || httpStatus !in 200..299

    /**
     * Picks the first candidate that answers 2xx. [probe] returns the HTTP status or null on a transport error.
     */
    fun resolve(candidates: List<String>, extensions: List<String>, probe: (String) -> Int?): AudioResolution {
        var all404 = true
        for ((i, url) in candidates.withIndex()) {
            val status = try { probe(url) } catch (_: Exception) { null }
            if (!shouldFallback(status, transportError = status == null)) {
                return AudioResolution.Found(url, extensions.getOrElse(i) { "" })
            }
            if (status != 404) all404 = false
        }
        return if (all404 && candidates.isNotEmpty()) AudioResolution.Missing
        else AudioResolution.Unreachable(candidates.lastOrNull().orEmpty())
    }
}
