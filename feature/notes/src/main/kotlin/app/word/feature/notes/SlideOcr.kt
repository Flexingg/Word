package app.word.feature.notes

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object SlideOcr {
    /**
     * Recognizes text from a slide photo at [imageUri] using on-device ML Kit Text Recognition.
     */
    suspend fun recognize(context: Context, imageUri: Uri): String = suspendCancellableCoroutine { cont ->
        try {
            runCatching { com.google.mlkit.common.MlKit.initialize(context.applicationContext) }
            val image = InputImage.fromFilePath(context, imageUri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    // Clean up and format lines from recognized text blocks
                    val clean = visionText.textBlocks.joinToString("\n\n") { block ->
                        block.lines.joinToString("\n") { it.text.trim() }
                    }.trim()
                    cont.resume(clean)
                }
                .addOnFailureListener { e ->
                    recognizer.close()
                    cont.resumeWithException(e)
                }
        } catch (t: Throwable) {
            cont.resumeWithException(t)
        }
    }

    /**
     * Formats recognized [text] as a Markdown blockquote, prepending `> ` to every non-empty line.
     */
    fun asMarkdownQuote(text: String): String {
        return text.lineSequence()
            .map { line -> if (line.isBlank()) ">" else "> $line" }
            .joinToString("\n")
    }
}
