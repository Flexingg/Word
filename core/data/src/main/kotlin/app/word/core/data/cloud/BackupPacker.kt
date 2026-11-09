package app.word.core.data.cloud

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Turns a backup (JSON text) into pieces small enough for Firestore documents (1 MiB each) and back: gzip, base64, then
 * split. Text compresses well, so a backup of years of reading history is usually a single piece.
 */
object BackupPacker {
    /** Characters per piece. Well under the 1 MiB document limit once the rest of the document is counted. */
    const val CHUNK_CHARS = 600_000

    /** A backup larger than this when unpacked is refused, so a damaged or hostile upload cannot exhaust memory. */
    const val MAX_UNPACKED_BYTES = 64 * 1024 * 1024

    data class Packed(val chunks: List<String>, val rawBytes: Int, val packedBytes: Int)

    fun pack(json: String): Packed {
        val raw = json.toByteArray(Charsets.UTF_8)
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(raw) } }.toByteArray()
        val text = Base64.getEncoder().encodeToString(gz)
        val chunks = if (text.isEmpty()) listOf("") else text.chunked(CHUNK_CHARS)
        return Packed(chunks, raw.size, gz.size)
    }

    /** The original JSON, or null when the pieces are missing, damaged or absurdly large. */
    fun unpack(chunks: List<String>): String? = runCatching {
        if (chunks.isEmpty()) return null
        val gz = Base64.getDecoder().decode(chunks.joinToString(""))
        GZIPInputStream(ByteArrayInputStream(gz)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > MAX_UNPACKED_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }.getOrNull()
}
