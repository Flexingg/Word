package app.word

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.cor925.donkey.core.ChatHistoryTurn
import com.cor925.donkey.core.DonkeyContextPacket
import com.cor925.donkey.core.OnDeviceEngine
import com.cor925.donkey.core.OnDeviceModelInfo
import com.cor925.donkey.core.OnDeviceResult
import com.cor925.donkey.core.OnDeviceStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure FOSS on-device Gemma engine for the `foss` flavor (zero Google Play / AICore / MediaPipe dependencies).
 *
 * Supports optional in-app Gemma GGUF download or local file import, stored under `filesDir/donkey/models/`.
 */
@Singleton
class FossGemmaEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : OnDeviceEngine {

    override val engineName: String = "Gemma (FOSS)"

    private val modelDir: File get() = File(context.filesDir, "donkey/models").apply { mkdirs() }
    private val _status = MutableStateFlow(computeInitialStatus())
    override val status: Flow<OnDeviceStatus> = _status.asStateFlow()

    @Volatile
    private var downloadJob: Job? = null

    override suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        context: DonkeyContextPacket,
        history: List<ChatHistoryTurn>,
    ): OnDeviceResult = withContext(Dispatchers.Default) {
        val modelFile = installedModelFile()
            ?: return@withContext OnDeviceResult.Escalate(
                "Gemma isn't downloaded yet. Download it in Settings → Balaam's Donkey for offline answers.",
            )

        // Hook for native llama.cpp JNI backend once libllama-android.so is bundled in the FOSS build.
        val nativeReply = runCatching { invokeNativeGemmaIfPresent(modelFile, systemPrompt, userPrompt, context) }.getOrNull()
        if (!nativeReply.isNullOrBlank()) {
            return@withContext OnDeviceResult.Answered(nativeReply, "Gemma · On-device")
        }

        OnDeviceResult.Escalate(
            "Gemma model (${modelFile.name}) is installed, but native inference runtime isn't active on this build yet.",
        )
    }

    override suspend fun downloadModel(model: OnDeviceModelInfo): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = File(modelDir, model.fileName)
            val tmp = File(modelDir, "${model.fileName}.part")
            val conn = (URL(model.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
            }
            try {
                val code = conn.responseCode
                check(code in 200..299) { "Download failed (HTTP $code)" }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: model.sizeBytes
                var downloaded = 0L
                _status.value = OnDeviceStatus.Downloading(engineName, model.displayName, 0f, 0L, total)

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
                                _status.value = OnDeviceStatus.Downloading(engineName, model.displayName, progress, downloaded, total)
                            }
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                check(tmp.renameTo(dest)) { "Could not finalize downloaded model file." }
                _status.value = computeInitialStatus()
            } catch (e: CancellationException) {
                tmp.delete()
                _status.value = computeInitialStatus()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                _status.value = computeInitialStatus()
                throw e
            } finally {
                conn.disconnect()
                downloadJob = null
            }
        }
    }

    override suspend fun importModelFromUri(uriString: String, displayName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "gemma.gguf" }
            val dest = File(modelDir, safeName)
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Could not read selected file.")
            _status.value = computeInitialStatus()
        }
    }

    override suspend fun deleteModel(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            modelDir.listFiles()?.forEach { it.delete() }
            _status.value = computeInitialStatus()
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
    }

    private fun installedModelFile(): File? =
        modelDir.listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") && it.length() > 1024 }

    private fun computeInitialStatus(): OnDeviceStatus {
        val installed = installedModelFile()
        if (installed != null) {
            return OnDeviceStatus.Available(
                engineLabel = engineName,
                modelName = installed.name,
                sizeBytes = installed.length(),
                canDelete = true,
            )
        }
        val totalRamMb = deviceRamMb()
        if (totalRamMb in 1 until RECOMMENDED_MODEL.minRamMb) {
            return OnDeviceStatus.Unsupported(
                "This device has ${totalRamMb} MB RAM; Gemma 3 1B needs at least ${RECOMMENDED_MODEL.minRamMb} MB.",
            )
        }
        return OnDeviceStatus.NotDownloaded(
            engineLabel = engineName,
            recommendedModel = RECOMMENDED_MODEL,
            detail = "Optional download — stays completely offline on your phone.",
        )
    }

    private fun deviceRamMb(): Int = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        (info.totalMem / (1024L * 1024L)).toInt()
    }.getOrDefault(0)

    /**
     * Optional JNI bridge hook: if a `com.cor925.donkey.llama.LlamaRunner` native wrapper is present on the
     * classpath, invokes `generate(modelPath, prompt)` without hard-coupling the FOSS build to prebuilt binaries.
     */
    private fun invokeNativeGemmaIfPresent(
        modelFile: File,
        systemPrompt: String,
        userPrompt: String,
        context: DonkeyContextPacket,
    ): String? {
        val clazz = Class.forName("com.cor925.donkey.llama.LlamaRunner")
        val method = clazz.getMethod("generate", String::class.java, String::class.java)
        val prompt = buildString {
            append("<start_of_turn>user\n")
            append(systemPrompt)
            if (!context.isEmpty) {
                append("\n\nContext:\n")
                append(context.formattedContext())
            }
            append("\n\nQuestion: ")
            append(userPrompt)
            append("<end_of_turn>\n<start_of_turn>model\n")
        }
        return method.invoke(null, modelFile.absolutePath, prompt) as? String
    }

    companion object {
        val RECOMMENDED_MODEL = OnDeviceModelInfo(
            id = "gemma-3-1b-it-q4",
            displayName = "Gemma 3 1B (Q4_K_M)",
            description = "Compact, fast, open-weights Gemma model for offline study & summaries.",
            downloadUrl = "https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            sizeBytes = 806_000_000L,
            minRamMb = 3072,
        )
    }
}
