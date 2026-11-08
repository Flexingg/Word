package app.word.feature.notes

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SpeechState(
    val isListening: Boolean = false,
    val isAvailable: Boolean = true,
    val partialText: String = "",
    val sentences: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * Continuous speech recognizer that captures sermon audio through the device microphone into a rolling transcript.
 */
class LiveSpeechTranscriber(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _state = MutableStateFlow(
        SpeechState(isAvailable = SpeechRecognizer.isRecognitionAvailable(context)),
    )
    val state: StateFlow<SpeechState> = _state.asStateFlow()

    private var active = false

    private val recognitionIntent: Intent by lazy {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update { it.copy(error = null) }
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            // Transient speech errors (timeouts or no speech detected during pauses) should auto-restart
            val isTransient = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT

            if (active && isTransient) {
                mainHandler.postDelayed({
                    if (active) restartListeningInternal()
                }, 300)
            } else if (active && error != SpeechRecognizer.ERROR_CLIENT) {
                // Non-fatal error; pause briefly and restart
                mainHandler.postDelayed({
                    if (active) restartListeningInternal()
                }, 1000)
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim()
            if (!text.isNullOrBlank()) {
                _state.update { current ->
                    current.copy(
                        sentences = current.sentences + text,
                        partialText = "",
                    )
                }
            } else {
                _state.update { it.copy(partialText = "") }
            }

            if (active) {
                mainHandler.post { restartListeningInternal() }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim().orEmpty()
            if (text.isNotBlank()) {
                _state.update { it.copy(partialText = text) }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = recognizer
        if (existing != null) return existing
        val r = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(listener)
        }
        recognizer = r
        return r
    }

    private fun restartListeningInternal() {
        if (!active) return
        try {
            ensureRecognizer().startListening(recognitionIntent)
        } catch (_: Exception) {
            // Re-create recognizer if internal state got corrupted
            destroyRecognizer()
            try {
                ensureRecognizer().startListening(recognitionIntent)
            } catch (e: Exception) {
                _state.update { it.copy(isListening = false, error = e.localizedMessage) }
                active = false
            }
        }
    }

    fun startListening() {
        if (active) return
        active = true
        _state.update { it.copy(isListening = true, error = null) }
        mainHandler.post { restartListeningInternal() }
    }

    fun stopListening() {
        active = false
        _state.update { it.copy(isListening = false, partialText = "") }
        mainHandler.post {
            try {
                recognizer?.stopListening()
            } catch (_: Exception) {}
        }
    }

    fun toggleListening() {
        if (active) stopListening() else startListening()
    }

    fun clearTranscript() {
        _state.update { it.copy(sentences = emptyList(), partialText = "") }
    }

    fun removeSentence(index: Int) {
        _state.update { current ->
            if (index in current.sentences.indices) {
                current.copy(sentences = current.sentences.filterIndexed { i, _ -> i != index })
            } else current
        }
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {}
        recognizer = null
    }

    fun destroy() {
        stopListening()
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
    }
}
