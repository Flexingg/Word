package app.word.core.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

data class PcmAudio(val samples: FloatArray, val sampleRate: Int) {
    val durationMs: Long get() = if (sampleRate > 0) samples.size.toLong() * 1000L / sampleRate else 0L
}

data class ClipResult(val file: File, val durationMs: Long)

/**
 * Splits long text into natural sentence chunks so neural and cloud TTS stay fast,
 * accurate, and within per-request length limits.
 */
object TextChunker {
    fun splitSentences(text: String, maxChars: Int = 320): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxChars) return listOf(clean)

        val rawSentences = clean.split(Regex("(?<=[.!?…;])\\s+"))
        val chunks = ArrayList<String>()
        val cur = StringBuilder()
        for (sentence in rawSentences) {
            if (sentence.length > maxChars) {
                if (cur.isNotEmpty()) {
                    chunks += cur.toString().trim()
                    cur.clear()
                }
                // Hard split on word boundaries for very long sentences
                var start = 0
                while (start < sentence.length) {
                    var end = minOf(start + maxChars, sentence.length)
                    if (end < sentence.length) {
                        val sp = sentence.lastIndexOf(' ', end)
                        if (sp > start + maxChars / 2) end = sp
                    }
                    val piece = sentence.substring(start, end).trim()
                    if (piece.isNotEmpty()) chunks += piece
                    start = end
                }
            } else if (cur.length + sentence.length + 1 > maxChars && cur.isNotEmpty()) {
                chunks += cur.toString().trim()
                cur.clear()
                cur.append(sentence)
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(sentence)
            }
        }
        if (cur.isNotEmpty()) chunks += cur.toString().trim()
        return chunks
    }
}

/**
 * Unified TTS synthesizer supporting Offline Kokoro-82M (via sherpa-onnx), OpenAI API,
 * Google Cloud TTS API, and Android's built-in TextToSpeech.
 */
@Singleton
class TtsEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val kokoroManager: KokoroModelManager,
    private val settingsStore: TtsSettingsStore,
) {
    private val kokoroMutex = Mutex()
    @Volatile private var kokoroTts: OfflineTts? = null

    private val systemMutex = Mutex()
    private var systemTts: TextToSpeech? = null

    private val json = Json { ignoreUnknownKeys = true }

    /** Synthesizes a single paragraph to raw PCM if using Kokoro (for lossless chapter stitching). */
    suspend fun synthesizeKokoroPcm(text: String, speakerId: Int, speed: Float): PcmAudio = withContext(Dispatchers.IO) {
        val sentences = TextChunker.splitSentences(text, maxChars = 280)
        if (sentences.isEmpty()) return@withContext PcmAudio(FloatArray(0), 24_000)

        val tts = ensureKokoro()
        kokoroMutex.withLock {
            val sampleRate = tts.sampleRate()
            if (sampleRate <= 0) {
                throw IllegalStateException("Offline voice model failed to initialize (invalid sample rate).")
            }
            val pauseSamples = (sampleRate * 0.18f).toInt()
            val pieces = ArrayList<FloatArray>(sentences.size)
            var total = 0
            for (i in sentences.indices) {
                coroutineContext.ensureActive()
                val generated = tts.generate(text = sentences[i], sid = speakerId, speed = speed)
                val s = generated.samples
                if (s.isNotEmpty()) {
                    pieces += s
                    total += s.size
                    if (i < sentences.lastIndex) total += pauseSamples
                }
            }
            if (total == 0) {
                throw IllegalStateException("Offline voice produced empty audio. Try re-downloading the Kokoro model in Audiobook & TTS Settings.")
            }
            val combined = FloatArray(total)
            var pos = 0
            for (i in pieces.indices) {
                val p = pieces[i]
                System.arraycopy(p, 0, combined, pos, p.size)
                pos += p.size
                if (i < pieces.lastIndex) pos += pauseSamples
            }
            PcmAudio(combined, sampleRate)
        }
    }

    /** Synthesizes a single paragraph/sample to an audio file using the active (or specified) settings. */
    suspend fun synthesizeToFile(
        text: String,
        outDir: File,
        baseName: String,
        settingsOverride: TtsSettings? = null,
    ): ClipResult = withContext(Dispatchers.IO) {
        val cfg = settingsOverride ?: settingsStore.current()
        outDir.mkdirs()
        when (cfg.engine) {
            TtsEngineKind.OFFLINE_KOKORO -> {
                if (kokoroManager.isReady()) {
                    val pcm = synthesizeKokoroPcm(text, cfg.kokoroVoiceId, cfg.speechRate)
                    val out = File(outDir, "$baseName.wav")
                    AudioEncoder.writeWav(pcm.samples, pcm.sampleRate, out)
                    ClipResult(out, pcm.durationMs)
                } else {
                    throw IllegalStateException("Offline Kokoro voice model is not downloaded yet. Download it in Audiobook & TTS Settings.")
                }
            }
            TtsEngineKind.OPENAI -> {
                val out = File(outDir, "$baseName.mp3")
                synthesizeOpenAi(text, cfg, out)
                ClipResult(out, AudioEncoder.measureDurationMs(out))
            }
            TtsEngineKind.GOOGLE_CLOUD -> {
                val pcm = synthesizeGeminiPcm(text, cfg)
                val out = File(outDir, "$baseName.wav")
                AudioEncoder.writeWav(pcm.samples, pcm.sampleRate, out)
                ClipResult(out, pcm.durationMs)
            }
            TtsEngineKind.SYSTEM_TTS -> {
                val out = File(outDir, "$baseName.wav")
                synthesizeSystemTts(text, cfg.speechRate, out)
                ClipResult(out, AudioEncoder.measureDurationMs(out))
            }
        }
    }

    suspend fun releaseKokoro() = kokoroMutex.withLock {
        runCatching { kokoroTts?.release() }
        kokoroTts = null
    }

    private suspend fun ensureKokoro(): OfflineTts = kokoroMutex.withLock {
        kokoroTts?.let { return it }
        val paths = kokoroManager.resolvedPaths()
            ?: throw IllegalStateException("Kokoro model not downloaded")
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = paths.modelFile.absolutePath,
                    voices = paths.voicesFile.absolutePath,
                    tokens = paths.tokensFile.absolutePath,
                    dataDir = paths.espeakDataDir.absolutePath,
                ),
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
        )
        OfflineTts(assetManager = null, config = config).also { kokoroTts = it }
    }

    private suspend fun synthesizeOpenAi(text: String, cfg: TtsSettings, outFile: File) {
        val key = cfg.openAiApiKey.trim()
        if (key.isEmpty()) throw IllegalStateException("Add your OpenAI API key in Audiobook & TTS Settings.")
        val chunks = TextChunker.splitSentences(text, maxChars = 3_600)
        if (chunks.isEmpty()) {
            outFile.writeBytes(ByteArray(0))
            return
        }
        val endpoint = "${cfg.openAiBaseUrl.trimEnd('/')}/audio/speech"
        if (chunks.size == 1) {
            fetchOpenAiMp3(endpoint, key, cfg.openAiModel, cfg.openAiVoice, cfg.speechRate, chunks[0], outFile)
            return
        }
        val tempParts = ArrayList<File>(chunks.size)
        try {
            chunks.forEachIndexed { idx, chunk ->
                coroutineContext.ensureActive()
                val part = File(outFile.parentFile, "${outFile.nameWithoutExtension}_p$idx.mp3")
                fetchOpenAiMp3(endpoint, key, cfg.openAiModel, cfg.openAiVoice, cfg.speechRate, chunk, part)
                tempParts += part
            }
            AudioEncoder.concatMp3Files(tempParts, outFile)
        } finally {
            tempParts.forEach { it.delete() }
        }
    }

    private fun fetchOpenAiMp3(
        endpoint: String,
        apiKey: String,
        model: String,
        voice: String,
        speed: Float,
        text: String,
        outFile: File,
    ) {
        val payload = buildJsonObject {
            put("model", model)
            put("input", text)
            put("voice", voice)
            put("response_format", "mp3")
            put("speed", speed.coerceIn(0.25f, 4.0f).toDouble())
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty().take(300)
                throw IllegalStateException("OpenAI TTS failed (HTTP $code): ${err.ifBlank { "check your API key & quota" }}")
            }
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Synthesizes text via Google Gemini TTS (AI Studio API key) into mono float PCM. */
    suspend fun synthesizeGeminiPcm(text: String, cfg: TtsSettings): PcmAudio = withContext(Dispatchers.IO) {
        val key = cfg.googleApiKey.trim()
        if (key.isEmpty()) throw IllegalStateException("Add your Gemini API key (Google AI Studio) in Audiobook & TTS Settings.")
        val chunks = TextChunker.splitSentences(text, maxChars = 2_400)
        if (chunks.isEmpty()) return@withContext PcmAudio(FloatArray(0), 24_000)

        val model = cfg.googleModel.trim().ifBlank { TtsSettings.DEFAULT_GOOGLE_MODEL }
        val voice = cfg.googleVoice.trim().ifBlank { TtsSettings.DEFAULT_GOOGLE_VOICE }
        val pieces = ArrayList<FloatArray>(chunks.size)
        var sampleRate = 24_000
        var total = 0
        for (i in chunks.indices) {
            coroutineContext.ensureActive()
            val pcm = fetchGeminiTtsPcm(key, model, voice, chunks[i])
            sampleRate = pcm.sampleRate
            if (pcm.samples.isNotEmpty()) {
                val pauseSamples = (sampleRate * 0.15f).toInt()
                pieces += pcm.samples
                total += pcm.samples.size
                if (i < chunks.lastIndex) total += pauseSamples
            }
        }
        if (total == 0) throw IllegalStateException("Gemini TTS returned empty audio.")
        val pauseSamples = (sampleRate * 0.15f).toInt()
        val combined = FloatArray(total)
        var pos = 0
        for (i in pieces.indices) {
            val p = pieces[i]
            System.arraycopy(p, 0, combined, pos, p.size)
            pos += p.size
            if (i < pieces.lastIndex) pos += pauseSamples
        }
        PcmAudio(combined, sampleRate)
    }

    private fun fetchGeminiTtsPcm(
        apiKey: String,
        model: String,
        voiceName: String,
        text: String,
    ): PcmAudio {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", text) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray { add("AUDIO") })
                put("speechConfig", buildJsonObject {
                    put("voiceConfig", buildJsonObject {
                        put("prebuiltVoiceConfig", buildJsonObject {
                            put("voiceName", voiceName)
                        })
                    })
                })
            })
        }.toString()

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty().take(350)
                throw IllegalStateException("Gemini TTS failed (HTTP $code): ${err.ifBlank { "check your Gemini API key & quota" }}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = json.parseToJsonElement(body).jsonObject
            val parts = root["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")
                ?.jsonObject?.get("parts")
                ?.jsonArray
            val inlineData = parts
                ?.firstOrNull { it.jsonObject["inlineData"] != null }
                ?.jsonObject?.get("inlineData")?.jsonObject
                ?: throw IllegalStateException("Gemini TTS returned no audio data.")
            val b64 = inlineData["data"]?.jsonPrimitive?.content
                ?: throw IllegalStateException("Gemini TTS returned empty audio.")
            val mime = inlineData["mimeType"]?.jsonPrimitive?.content.orEmpty()
            val rateFromMime = Regex("rate=(\\d+)").find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24_000
            val rawBytes = Base64.decode(b64, Base64.DEFAULT)
            return AudioEncoder.decodeWavOrPcm16Le(rawBytes, defaultSampleRate = rateFromMime)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun synthesizeSystemTts(text: String, speed: Float, outFile: File) {
        val tts = ensureSystemTts()
        systemMutex.withLock {
            tts.setSpeechRate(speed.coerceIn(0.5f, 2.5f))
            val utteranceId = UUID.randomUUID().toString()
            val done = CompletableDeferred<Unit>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId) done.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) done.completeExceptionally(IllegalStateException("Device TTS failed"))
                }
                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId) done.completeExceptionally(IllegalStateException("Device TTS failed ($errorCode)"))
                }
            })
            val result = tts.synthesizeToFile(text.take(3_900), Bundle(), outFile, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                throw IllegalStateException("Device TTS could not render audio")
            }
            done.await()
        }
    }

    private suspend fun ensureSystemTts(): TextToSpeech = systemMutex.withLock {
        systemTts?.let { return it }
        val ready = CompletableDeferred<TextToSpeech>()
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.language = Locale.US
                ready.complete(instance!!)
            } else {
                ready.completeExceptionally(IllegalStateException("Device Text-to-Speech is unavailable"))
            }
        }
        ready.await().also { systemTts = it }
    }
}
