package app.word.play

import android.content.Context
import android.net.Uri
import app.word.feature.notes.SlideTextRecognizer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device ML Kit text recognition for scanning slides (play build only; the foss build has none). */
internal object MlKitSlideOcr : SlideTextRecognizer {
    override suspend fun recognize(context: Context, imageUri: Uri): String = suspendCancellableCoroutine { cont ->
        try {
            runCatching { com.google.mlkit.common.MlKit.initialize(context.applicationContext) }
            val image = InputImage.fromFilePath(context, imageUri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    cont.resume(visionText.textBlocks.joinToString("\n\n") { b -> b.lines.joinToString("\n") { it.text.trim() } }.trim())
                }
                .addOnFailureListener { e -> recognizer.close(); cont.resumeWithException(e) }
        } catch (t: Throwable) {
            cont.resumeWithException(t)
        }
    }
}
