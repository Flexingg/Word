package app.word.core.tts

import app.word.core.modules.ModuleInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class ImportAudioPackResult(
    val bookId: String,
    val bookTitle: String,
    val chapterCount: Int,
    val matchedInstalledBook: Boolean,
)

/**
 * Exports and imports portable `.wordaudio.zip` audiobook packs so a book generated on one device
 * (e.g. using an OpenAI/Google API key or Kokoro) can be shared directly with family or another device.
 */
@Singleton
class BookAudioPackager @Inject constructor(
    private val store: BookAudioStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Packages all saved audio chapters for [bookId] plus `manifest.json` into a `.wordaudio.zip` stream.
     * Uses STORED (uncompressed) entries for audio files so export is instant and avoids wasting CPU on MP3/M4A.
     */
    suspend fun exportPack(bookId: String, output: OutputStream): Int = withContext(Dispatchers.IO) {
        val manifest = store.getManifest(bookId)
            ?: throw IllegalStateException("No generated audio found for this book yet.")
        val dir = store.bookDir(bookId)
        val existingChapters = manifest.chapters.filter { File(dir, it.fileName).isFile }
        if (existingChapters.isEmpty()) {
            throw IllegalStateException("No audio files found to export.")
        }
        val exportManifest = manifest.copy(chapters = existingChapters)
        val manifestBytes = json.encodeToString(BookAudioManifest.serializer(), exportManifest).toByteArray(Charsets.UTF_8)

        ZipOutputStream(BufferedOutputStream(output, 64 * 1024)).use { zos ->
            zos.putNextEntry(ZipEntry(BookAudioStore.MANIFEST_FILE))
            zos.write(manifestBytes)
            zos.closeEntry()

            val buf = ByteArray(64 * 1024)
            for (ch in existingChapters) {
                val file = File(dir, ch.fileName)
                val entry = ZipEntry(ch.fileName).apply {
                    method = ZipEntry.STORED
                    size = file.length()
                    compressedSize = file.length()
                    crc = crc32(file)
                }
                zos.putNextEntry(entry)
                FileInputStream(file).use { fis ->
                    while (true) {
                        val n = fis.read(buf)
                        if (n < 0) break
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
            }
        }
        existingChapters.size
    }

    /**
     * Imports a `.wordaudio.zip` pack into [BookAudioStore].
     * Matches an installed book by [targetBookIdOverride], then exact `bookId`, then `contentHash`;
     * if the book isn't installed yet, still saves under the pack's `bookId` so it activates once imported.
     */
    suspend fun importPack(
        input: InputStream,
        installedBooks: List<ModuleInfo>,
        targetBookIdOverride: String? = null,
    ): ImportAudioPackResult = withContext(Dispatchers.IO) {
        val staging = File(store.rootDir, "_import_${System.currentTimeMillis()}").apply { mkdirs() }
        val canonicalStaging = staging.canonicalFile
        try {
            var manifest: BookAudioManifest? = null
            val extractedFiles = HashSet<String>()
            val buf = ByteArray(64 * 1024)

            ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val safeName = entry.name.substringAfterLast('/')
                    if (safeName.isEmpty() || safeName.contains("..")) continue
                    val outFile = File(canonicalStaging, safeName).canonicalFile
                    if (!outFile.path.startsWith(canonicalStaging.path + File.separator)) {
                        throw SecurityException("Unsafe zip entry: ${entry.name}")
                    }
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                    if (safeName == BookAudioStore.MANIFEST_FILE) {
                        manifest = json.decodeFromString<BookAudioManifest>(outFile.readText())
                    } else {
                        extractedFiles += safeName
                    }
                }
            }

            val parsed = manifest
                ?: throw IllegalArgumentException("Not a valid Word audio pack (missing manifest.json).")
            val validChapters = parsed.chapters.filter { it.fileName in extractedFiles }
            if (validChapters.isEmpty()) {
                throw IllegalArgumentException("This audio pack contains no chapter audio files.")
            }

            val matched = when {
                !targetBookIdOverride.isNullOrBlank() -> installedBooks.firstOrNull { it.id == targetBookIdOverride }
                else -> installedBooks.firstOrNull { it.id == parsed.bookId }
                    ?: parsed.contentHash.takeIf { it.isNotBlank() }?.let { h ->
                        installedBooks.firstOrNull { it.contentHash == h }
                    }
            }
            val destBookId = targetBookIdOverride?.takeIf { it.isNotBlank() } ?: matched?.id ?: parsed.bookId
            val destDir = store.bookDir(destBookId).apply { mkdirs() }

            for (ch in validChapters) {
                val src = File(canonicalStaging, ch.fileName)
                val dst = File(destDir, ch.fileName)
                src.copyTo(dst, overwrite = true)
            }

            // Merge with any already-cached chapters for this book
            val prev = store.getManifest(destBookId)
            val importedIdx = validChapters.map { it.sectionIdx }.toSet()
            val mergedChapters = prev?.chapters.orEmpty()
                .filterNot { it.sectionIdx in importedIdx }
                .plus(validChapters)
                .sortedBy { it.sectionIdx }

            val finalManifest = parsed.copy(
                bookId = destBookId,
                bookTitle = matched?.name ?: parsed.bookTitle,
                chapters = mergedChapters,
            )
            store.saveFullManifest(destBookId, finalManifest)

            ImportAudioPackResult(
                bookId = destBookId,
                bookTitle = finalManifest.bookTitle,
                chapterCount = validChapters.size,
                matchedInstalledBook = matched != null,
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun crc32(file: File): Long {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n < 0) break
                crc.update(buf, 0, n)
            }
        }
        return crc.value
    }

    companion object {
        fun suggestedFileName(bookTitle: String): String {
            val slug = bookTitle.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "audiobook" }.take(48)
            return "$slug.wordaudio.zip"
        }
    }
}
