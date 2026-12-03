package app.word.feature.notes

import android.content.Context
import android.net.Uri

/** Recognizes the text in a photo. Only the `play` build has an implementation (on-device ML Kit). */
fun interface SlideTextRecognizer {
    suspend fun recognize(context: Context, imageUri: Uri): String
}

object SlideOcr {
    /** Installed by the app at startup; null in the foss build, which ships no Google libraries. */
    @Volatile var recognizer: SlideTextRecognizer? = null

    /** True when this build can scan slides. The UI hides the entry otherwise. */
    val available: Boolean get() = recognizer != null

    suspend fun recognize(context: Context, imageUri: Uri): String =
        (recognizer ?: error("Slide scanning is not available in this build")).recognize(context, imageUri)

    /**
     * Formats recognized [text] as a Markdown blockquote, prepending `> ` to every non-empty line.
     */
    fun asMarkdownQuote(text: String): String {
        return text.lineSequence()
            .map { line -> if (line.isBlank()) ">" else "> $line" }
            .joinToString("\n")
    }
}
