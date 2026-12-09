package app.word.core.tts

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

sealed interface KokoroModelState {
    data object NotDownloaded : KokoroModelState
    data class Downloading(val bytesDownloaded: Long, val totalBytes: Long) : KokoroModelState {
        val fraction: Float get() = if (totalBytes > 0) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data object Extracting : KokoroModelState
    data class Ready(val sizeBytes: Long) : KokoroModelState
    data class Error(val message: String) : KokoroModelState
}

data class KokoroModelPaths(
    val modelFile: File,
    val voicesFile: File,
    val tokensFile: File,
    val espeakDataDir: File,
)

/**
 * Downloads and manages the on-device Kokoro-82M INT8 English neural TTS model (~98 MB)
 * from the official k2-fsa/sherpa-onnx GitHub release.
 */
@Singleton
class KokoroModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<KokoroModelState>(KokoroModelState.NotDownloaded)
    val state: StateFlow<KokoroModelState> = _state.asStateFlow()

    @Volatile private var downloadJob: Job? = null

    private val rootDir: File get() = File(context.filesDir, "tts")
    private val modelDir: File get() = File(rootDir, MODEL_DIR_NAME)

    init {
        refresh()
    }

    fun refresh() {
        val paths = resolvedPaths()
        _state.value = if (paths != null) {
            KokoroModelState.Ready(directorySize(modelDir))
        } else {
            KokoroModelState.NotDownloaded
        }
    }

    fun isReady(): Boolean = resolvedPaths() != null

    fun resolvedPaths(): KokoroModelPaths? {
        val dir = modelDir
        if (!dir.isDirectory) return null
        val model = File(dir, "model.int8.onnx").takeIf { it.isFile && it.length() > 1_000_000L } ?: return null
        val voices = File(dir, "voices.bin").takeIf { it.isFile && it.length() > 1_000L } ?: return null
        val tokens = File(dir, "tokens.txt").takeIf { it.isFile && it.length() > 10L } ?: return null
        val espeak = File(dir, "espeak-ng-data").takeIf { it.isDirectory } ?: return null
        return KokoroModelPaths(model, voices, tokens, espeak)
    }

    fun startDownload() {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            try {
                downloadAndExtract()
            } catch (e: CancellationException) {
                refresh()
                throw e
            } catch (e: Exception) {
                _state.value = KokoroModelState.Error(e.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        refresh()
    }

    suspend fun deleteModel() = withContext(Dispatchers.IO) {
        downloadJob?.cancel()
        downloadJob = null
        modelDir.deleteRecursively()
        File(rootDir, "$MODEL_DIR_NAME.tmp").deleteRecursively()
        File(rootDir, "$MODEL_DIR_NAME.tar.bz2").delete()
        _state.value = KokoroModelState.NotDownloaded
    }

    private suspend fun downloadAndExtract() = withContext(Dispatchers.IO) {
        rootDir.mkdirs()
        val archiveFile = File(rootDir, "$MODEL_DIR_NAME.tar.bz2")
        val stagingDir = File(rootDir, "$MODEL_DIR_NAME.tmp")
        stagingDir.deleteRecursively()
        archiveFile.delete()

        try {
            _state.value = KokoroModelState.Downloading(0L, EXPECTED_ARCHIVE_BYTES)
            val conn = openFollowingRedirects(MODEL_URL)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: EXPECTED_ARCHIVE_BYTES
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)
                conn.inputStream.use { input ->
                    FileOutputStream(archiveFile).use { out ->
                        var lastReport = 0L
                        while (true) {
                            if (!isActive) throw CancellationException()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 150L) {
                                _state.value = KokoroModelState.Downloading(downloaded, total)
                                lastReport = now
                            }
                        }
                    }
                }
                _state.value = KokoroModelState.Downloading(downloaded, total)
            } finally {
                conn.disconnect()
            }

            _state.value = KokoroModelState.Extracting
            stagingDir.mkdirs()
            val canonicalStaging = stagingDir.canonicalFile
            FileInputStream(archiveFile).use { fis ->
                BufferedInputStream(fis, 64 * 1024).use { bis ->
                    BZip2CompressorInputStream(bis).use { bzis ->
                        TarArchiveInputStream(bzis).use { tar ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (!isActive) throw CancellationException()
                                val entry = tar.nextEntry ?: break
                                // Strip leading top-level folder (kokoro-int8-en-v0_19/)
                                val rel = entry.name.removePrefix("./").substringAfter('/', "").trimStart('/')
                                if (rel.isEmpty()) continue
                                val outFile = File(canonicalStaging, rel).canonicalFile
                                if (!outFile.path.startsWith(canonicalStaging.path + File.separator)) {
                                    throw SecurityException("Unsafe archive entry: ${entry.name}")
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val n = tar.read(buf)
                                            if (n < 0) break
                                            fos.write(buf, 0, n)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            modelDir.deleteRecursively()
            if (!stagingDir.renameTo(modelDir)) {
                stagingDir.copyRecursively(modelDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            if (resolvedPaths() == null) {
                modelDir.deleteRecursively()
                throw IllegalStateException("Downloaded model archive was incomplete.")
            }
            _state.value = KokoroModelState.Ready(directorySize(modelDir))
        } finally {
            archiveFile.delete()
            stagingDir.deleteRecursively()
        }
    }

    private fun openFollowingRedirects(urlStr: String, maxRedirects: Int = 6): HttpURLConnection {
        var current = urlStr
        repeat(maxRedirects) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Word-Android-App")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect without Location header")
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects while downloading model")
    }

    private fun directorySize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        const val MODEL_DIR_NAME = "kokoro-int8-en-v0_19"
        const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2"
        const val EXPECTED_ARCHIVE_BYTES = 103_248_205L
    }
}
