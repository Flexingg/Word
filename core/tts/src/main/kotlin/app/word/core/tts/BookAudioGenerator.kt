package app.word.core.tts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import app.word.core.modules.ModuleRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

data class GenerationProgress(
    val bookId: String,
    val bookTitle: String,
    val sectionIdx: Int,
    val totalSections: Int,
    val completedSections: Int,
    val paragraphIdx: Int,
    val totalParagraphs: Int,
    val statusText: String,
    val isRunning: Boolean = true,
    val error: String? = null,
) {
    val fraction: Float
        get() = if (totalSections <= 0) 0f
        else {
            val paraFrac = if (totalParagraphs > 0) paragraphIdx.toFloat() / totalParagraphs else 0f
            ((completedSections + paraFrac) / totalSections).coerceIn(0f, 1f)
        }
}

/**
 * Generates and saves chapter or whole-book audiobooks onto the device using the active TTS engine
 * (Offline Kokoro-82M, OpenAI API, Google Cloud TTS, or Device TTS), recording exact paragraph timings.
 */
@Singleton
class BookAudioGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modules: ModuleRepository,
    private val engine: TtsEngine,
    private val store: BookAudioStore,
    private val settingsStore: TtsSettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<GenerationProgress?>(null)
    val progress: StateFlow<GenerationProgress?> = _progress.asStateFlow()

    @Volatile private var job: Job? = null

    fun isRunning(): Boolean = job?.isActive == true

    fun generateChapter(bookId: String, sectionIdx: Int, force: Boolean = true) {
        if (job?.isActive == true) return
        job = scope.launch {
            runGeneration(bookId, sections = listOf(sectionIdx), skipExisting = !force)
        }
    }

    fun generateWholeBook(bookId: String, skipExisting: Boolean = true) {
        if (job?.isActive == true) return
        job = scope.launch {
            val toc = modules.tableOfContents(bookId)
            runGeneration(bookId, sections = toc.map { it.index }, skipExisting = skipExisting)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _progress.value = null
        cancelNotification()
    }

    fun clearFinished() {
        if (job?.isActive != true) _progress.value = null
    }

    private suspend fun runGeneration(bookId: String, sections: List<Int>, skipExisting: Boolean) = withContext(Dispatchers.IO) {
        val meta = modules.module(bookId)
            ?: run {
                _progress.value = GenerationProgress(bookId, bookId, 0, 1, 0, 0, 0, "Book not found", isRunning = false, error = "Book not found")
                return@withContext
            }
        val cfg = settingsStore.current()
        if (sections.isEmpty()) return@withContext

        var completed = 0
        val total = sections.size
        try {
            for (secIdx in sections) {
                coroutineContext.ensureActive()
                if (skipExisting && store.chapterAudio(bookId, secIdx) != null) {
                    completed++
                    continue
                }
                val section = modules.section(bookId, secIdx)
                val blocks = modules.blocks(bookId, secIdx)
                if (blocks.isEmpty()) {
                    completed++
                    continue
                }
                val title = section?.title?.ifBlank { null } ?: "Section ${secIdx + 1}"
                _progress.value = GenerationProgress(
                    bookId = bookId,
                    bookTitle = meta.name,
                    sectionIdx = secIdx,
                    totalSections = total,
                    completedSections = completed,
                    paragraphIdx = 0,
                    totalParagraphs = blocks.size,
                    statusText = "Generating $title…",
                )
                postNotification(meta.name, "Generating $title (${completed + 1}/$total)", completed, total)

                generateOneSection(
                    bookId = bookId,
                    bookTitle = meta.name,
                    contentHash = meta.contentHash,
                    sectionIdx = secIdx,
                    sectionTitle = title,
                    paragraphs = blocks.map { it.text },
                    cfg = cfg,
                    onParagraph = { pIdx ->
                        _progress.value = GenerationProgress(
                            bookId = bookId,
                            bookTitle = meta.name,
                            sectionIdx = secIdx,
                            totalSections = total,
                            completedSections = completed,
                            paragraphIdx = pIdx,
                            totalParagraphs = blocks.size,
                            statusText = "$title · ¶$pIdx/${blocks.size}",
                        )
                    },
                )
                completed++
            }
            _progress.value = GenerationProgress(
                bookId = bookId,
                bookTitle = meta.name,
                sectionIdx = sections.last(),
                totalSections = total,
                completedSections = total,
                paragraphIdx = 1,
                totalParagraphs = 1,
                statusText = "Saved $total ${if (total == 1) "chapter" else "chapters"} to device",
                isRunning = false,
            )
            cancelNotification()
        } catch (e: CancellationException) {
            _progress.value = null
            cancelNotification()
            throw e
        } catch (e: Exception) {
            _progress.value = GenerationProgress(
                bookId = bookId,
                bookTitle = meta.name,
                sectionIdx = sections.first(),
                totalSections = total,
                completedSections = completed,
                paragraphIdx = 0,
                totalParagraphs = 1,
                statusText = e.message ?: "Generation failed",
                isRunning = false,
                error = e.message ?: "Generation failed",
            )
            cancelNotification()
        }
    }

    private suspend fun generateOneSection(
        bookId: String,
        bookTitle: String,
        contentHash: String,
        sectionIdx: Int,
        sectionTitle: String,
        paragraphs: List<String>,
        cfg: TtsSettings,
        onParagraph: (Int) -> Unit,
    ) {
        val workDir = File(context.cacheDir, "tts_gen_${bookId}_$sectionIdx").apply {
            deleteRecursively()
            mkdirs()
        }
        val baseName = "sec_%04d".format(sectionIdx)
        try {
            if (cfg.engine == TtsEngineKind.OFFLINE_KOKORO || cfg.engine == TtsEngineKind.GOOGLE_CLOUD) {
                val pcmPieces = ArrayList<FloatArray>(paragraphs.size)
                val timings = ArrayList<ParagraphTiming>(paragraphs.size)
                var sampleRate = 24_000
                var totalSamples = 0L

                paragraphs.forEachIndexed { idx, paraText ->
                    coroutineContext.ensureActive()
                    onParagraph(idx + 1)
                    if (paraText.isBlank()) return@forEachIndexed
                    val pcm = if (cfg.engine == TtsEngineKind.OFFLINE_KOKORO) {
                        engine.synthesizeKokoroPcm(paraText, cfg.kokoroVoiceId, cfg.speechRate)
                    } else {
                        engine.synthesizeGeminiPcm(paraText, cfg)
                    }
                    sampleRate = pcm.sampleRate
                    val pauseSamples = (sampleRate * 0.35f).toInt()
                    val startMs = totalSamples * 1000L / sampleRate
                    pcmPieces += pcm.samples
                    totalSamples += pcm.samples.size
                    val endMs = totalSamples * 1000L / sampleRate
                    timings += ParagraphTiming(blockIdx = idx + 1, startMs = startMs, endMs = endMs)
                    if (idx < paragraphs.lastIndex) {
                        pcmPieces += FloatArray(pauseSamples)
                        totalSamples += pauseSamples
                    }
                }

                val combined = FloatArray(totalSamples.toInt())
                var offset = 0
                for (p in pcmPieces) {
                    System.arraycopy(p, 0, combined, offset, p.size)
                    offset += p.size
                }
                val encoded = AudioEncoder.encodePcmToM4aOrWav(combined, sampleRate, File(workDir, "$baseName.m4a"))
                val totalMs = totalSamples * 1000L / sampleRate
                store.saveChapterAudio(
                    bookId = bookId,
                    bookTitle = bookTitle,
                    contentHash = contentHash,
                    engine = cfg.engine.id,
                    voiceLabel = cfg.activeVoiceLabel,
                    entry = ChapterAudioEntry(
                        sectionIdx = sectionIdx,
                        title = sectionTitle,
                        fileName = encoded.name,
                        durationMs = totalMs,
                        paragraphs = timings,
                    ),
                    sourceFile = encoded,
                )
            } else {
                // Cloud API (OpenAI / Google Cloud) or Device TTS: render per paragraph, measure duration, concatenate
                val partFiles = ArrayList<File>(paragraphs.size)
                val timings = ArrayList<ParagraphTiming>(paragraphs.size)
                var cursorMs = 0L

                paragraphs.forEachIndexed { idx, paraText ->
                    coroutineContext.ensureActive()
                    onParagraph(idx + 1)
                    val clip = engine.synthesizeToFile(paraText, workDir, "${baseName}_p$idx", cfg)
                    partFiles += clip.file
                    val startMs = cursorMs
                    cursorMs += clip.durationMs
                    timings += ParagraphTiming(blockIdx = idx + 1, startMs = startMs, endMs = cursorMs)
                }

                val isMp3 = partFiles.firstOrNull()?.extension?.equals("mp3", ignoreCase = true) == true
                val finalFile = if (isMp3) {
                    File(workDir, "$baseName.mp3").also { AudioEncoder.concatMp3Files(partFiles, it) }
                } else {
                    // System TTS produces WAV files; stitch PCM data chunks into one M4A/WAV
                    stitchWavFiles(partFiles, File(workDir, "$baseName.m4a"))
                }
                store.saveChapterAudio(
                    bookId = bookId,
                    bookTitle = bookTitle,
                    contentHash = contentHash,
                    engine = cfg.engine.id,
                    voiceLabel = cfg.activeVoiceLabel,
                    entry = ChapterAudioEntry(
                        sectionIdx = sectionIdx,
                        title = sectionTitle,
                        fileName = finalFile.name,
                        durationMs = cursorMs,
                        paragraphs = timings,
                    ),
                    sourceFile = finalFile,
                )
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun stitchWavFiles(parts: List<File>, targetM4a: File): File {
        var sampleRate = 22_050
        val chunks = ArrayList<FloatArray>(parts.size)
        var total = 0
        for (f in parts) {
            val bytes = f.readBytes()
            if (bytes.size <= 44) continue
            sampleRate = (bytes[24].toInt() and 0xFF) or
                ((bytes[25].toInt() and 0xFF) shl 8) or
                ((bytes[26].toInt() and 0xFF) shl 16) or
                ((bytes[27].toInt() and 0xFF) shl 24)
            val pcmLen = (bytes.size - 44) / 2
            val floats = FloatArray(pcmLen)
            for (i in 0 until pcmLen) {
                val lo = bytes[44 + i * 2].toInt() and 0xFF
                val hi = bytes[44 + i * 2 + 1].toInt()
                val s = (hi shl 8) or lo
                floats[i] = s / 32768f
            }
            chunks += floats
            total += pcmLen
        }
        val combined = FloatArray(total)
        var off = 0
        for (c in chunks) {
            System.arraycopy(c, 0, combined, off, c.size)
            off += c.size
        }
        return AudioEncoder.encodePcmToM4aOrWav(combined, sampleRate.coerceAtLeast(8000), targetM4a)
    }

    private fun postNotification(title: String, text: String, done: Int, total: Int) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Audiobook generation", NotificationManager.IMPORTANCE_LOW),
                )
            }
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(total, done, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            nm.notify(NOTIF_ID, n)
        }
    }

    private fun cancelNotification() {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(NOTIF_ID)
        }
    }

    companion object {
        private const val CHANNEL_ID = "word_book_audio_gen"
        private const val NOTIF_ID = 7201
    }
}
