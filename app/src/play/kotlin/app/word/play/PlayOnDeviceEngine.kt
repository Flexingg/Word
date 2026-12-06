package app.word.play

import android.content.Context
import android.net.Uri
import com.cor925.donkey.core.ChatHistoryTurn
import com.cor925.donkey.core.DonkeyContextPacket
import com.cor925.donkey.core.OnDeviceEngine
import com.cor925.donkey.core.OnDeviceModelInfo
import com.cor925.donkey.core.OnDeviceResult
import com.cor925.donkey.core.OnDeviceStatus
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google Play on-device AI engine backed directly by MediaPipe LLM Inference (`com.google.mediapipe:tasks-genai`).
 *
 * Downloads an ungated LiteRT/MediaPipe `.task` bundle (or imports any user-supplied Gemma `.task` bundle),
 * caches the initialized [LlmInference] handle for fast follow-up turns, and automatically falls back to CPU
 * if the device's GPU delegate fails to initialize.
 */
@Singleton
class PlayOnDeviceEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : OnDeviceEngine {

    override val engineName: String = "MediaPipe"

    /** Keep prompt + local RAG context comfortably inside 1024-token KV cache bundles (e.g. ekv1280). */
    override val maxContextChars: Int = 2_400

    private val modelDir: File get() = File(context.filesDir, "donkey/mediapipe").apply { mkdirs() }
    private val _status = MutableStateFlow(computeStatus())
    override val status: Flow<OnDeviceStatus> = _status.asStateFlow()

    private val inferenceMutex = Mutex()
    private var loadedLlm: LlmInference? = null
    private var loadedPath: String? = null

    @Volatile
    private var downloadJob: Job? = null

    override suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        context: DonkeyContextPacket,
        history: List<ChatHistoryTurn>,
    ): OnDeviceResult = withContext(Dispatchers.Default) {
        val taskFile = installedTaskFile()
            ?: return@withContext OnDeviceResult.Escalate(
                "No on-device MediaPipe model installed yet. Download one in Settings → Balaam's Donkey.",
            )

        val fullPrompt = buildString {
            append(systemPrompt.take(700))
            if (!context.isEmpty) {
                append("\n\nLocal context:\n")
                append(context.formattedContext().take(1_400))
            }
            if (history.isNotEmpty()) {
                append("\n\nRecent:\n")
                history.takeLast(2).forEach { turn ->
                    append(if (turn.fromUser) "User: " else "Assistant: ")
                    append(turn.text.take(200))
                    append('\n')
                }
            }
            append("\nQuestion: ")
            append(userPrompt)
            append("\nAnswer concisely:")
        }

        inferenceMutex.withLock {
            runCatching {
                val reply = generateWithBackendFallback(taskFile, fullPrompt)
                if (reply.isEmpty()) {
                    OnDeviceResult.Escalate("MediaPipe returned an empty response.")
                } else {
                    OnDeviceResult.Answered(reply, "MediaPipe · On-device")
                }
            }.getOrElse { err ->
                closeLoadedLocked()
                val brief = (err.message ?: err::class.simpleName ?: "Unknown error").take(260)
                OnDeviceResult.Escalate("MediaPipe error: $brief")
            }
        }
    }

    private var activeBackend: LlmInference.Backend? = null

    /**
     * Never use Backend.DEFAULT (routes to MediaPipe's legacy CPU path, which rejects newer LiteRT .task
     * signatures with input masks). Try LiteRT GPU first, then fall back to LiteRT CPU across both
     * model load AND session init / generateResponse.
     */
    private fun generateWithBackendFallback(taskFile: File, prompt: String): String {
        val cached = loadedLlm
        if (cached != null && loadedPath == taskFile.absolutePath) {
            return runCatching { cached.generateResponse(prompt)?.trim().orEmpty() }
                .getOrElse {
                    if (activeBackend == LlmInference.Backend.GPU) {
                        closeLoadedLocked()
                        val cpu = loadWithBackend(taskFile, LlmInference.Backend.CPU)
                        cpu.generateResponse(prompt)?.trim().orEmpty()
                    } else {
                        throw it
                    }
                }
        }

        closeLoadedLocked()
        return runCatching {
            val gpu = loadWithBackend(taskFile, LlmInference.Backend.GPU)
            gpu.generateResponse(prompt)?.trim().orEmpty()
        }.getOrElse {
            closeLoadedLocked()
            val cpu = loadWithBackend(taskFile, LlmInference.Backend.CPU)
            cpu.generateResponse(prompt)?.trim().orEmpty()
        }
    }

    private fun loadWithBackend(taskFile: File, backend: LlmInference.Backend): LlmInference {
        val opts = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(taskFile.absolutePath)
            .setMaxTokens(1024)
            .setPreferredBackend(backend)
            .build()
        val llm = LlmInference.createFromOptions(context, opts)
        loadedLlm = llm
        loadedPath = taskFile.absolutePath
        activeBackend = backend
        return llm
    }

    private fun closeLoadedLocked() {
        loadedLlm?.let { runCatching { it.close() } }
        loadedLlm = null
        loadedPath = null
        activeBackend = null
    }

    override suspend fun downloadModel(model: OnDeviceModelInfo): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            _status.value = OnDeviceStatus.Downloading("MediaPipe", model.displayName, 0f, 0L, model.sizeBytes)
            inferenceMutex.withLock { closeLoadedLocked() }
            val dest = File(modelDir, model.fileName)
            val tmp = File(modelDir, "${model.fileName}.part")
            val conn = openFollowingRedirects(model.downloadUrl)
            try {
                val code = conn.responseCode
                check(code in 200..299) { "Download failed (HTTP $code)" }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: model.sizeBytes
                var downloaded = 0L
                _status.value = OnDeviceStatus.Downloading("MediaPipe", model.displayName, 0f, 0L, total)

                coroutineScope {
                    downloadJob = coroutineContext[Job]
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (!isActive) throw CancellationException("Download cancelled")
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                downloaded += n
                                val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                _status.value = OnDeviceStatus.Downloading("MediaPipe", model.displayName, progress, downloaded, total)
                            }
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                check(tmp.renameTo(dest)) { "Could not finalize MediaPipe bundle." }
                _status.value = computeStatus()
            } catch (e: CancellationException) {
                tmp.delete()
                _status.value = computeStatus()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                _status.value = computeStatus()
                throw e
            } finally {
                conn.disconnect()
                downloadJob = null
            }
        }
    }

    private fun openFollowingRedirects(initialUrl: String, maxHops: Int = 8): HttpURLConnection {
        var current = initialUrl
        repeat(maxHops) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "BalaamsDonkey/1.0 (Android)")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                check(!loc.isNullOrBlank()) { "Redirect missing Location header (HTTP $code)" }
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects while downloading model.")
    }

    override suspend fun importModelFromUri(uriString: String, displayName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            inferenceMutex.withLock { closeLoadedLocked() }
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "gemma.task" }
            val dest = File(modelDir, safeName)
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Could not read selected file.")
            _status.value = computeStatus()
        }
    }

    override suspend fun deleteModel(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            inferenceMutex.withLock { closeLoadedLocked() }
            modelDir.listFiles()?.forEach { it.delete() }
            _status.value = computeStatus()
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
    }

    private fun installedTaskFile(): File? =
        modelDir.listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") && it.length() > 1024 }

    private fun computeStatus(): OnDeviceStatus {
        val installed = installedTaskFile()
        if (installed != null) {
            return OnDeviceStatus.Available(
                engineLabel = "MediaPipe",
                modelName = installed.name,
                sizeBytes = installed.length(),
                canDelete = true,
            )
        }
        return OnDeviceStatus.NotDownloaded(
            engineLabel = engineName,
            recommendedModel = RECOMMENDED_MEDIAPIPE_MODEL,
            detail = "Uses MediaPipe LLM Inference offline. You can also import any Gemma .task bundle via Import file.",
        )
    }

    companion object {
        val RECOMMENDED_MEDIAPIPE_MODEL = OnDeviceModelInfo(
            id = "qwen2.5-1.5b-instruct-q8-task",
            displayName = "Qwen 2.5 1.5B (MediaPipe .task)",
            description = "Public, ungated LiteRT/MediaPipe bundle for fast offline inference on Play devices.",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            sizeBytes = 1_597_913_616L,
            minRamMb = 4096,
        )
    }
}
