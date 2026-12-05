package app.word.core.modules.sword

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Random access to a file's bytes. */
interface Blob : Closeable {
    val length: Long
    fun read(offset: Long, size: Int): ByteArray
}

class BytesBlob(private val bytes: ByteArray) : Blob {
    override val length: Long get() = bytes.size.toLong()
    override fun read(offset: Long, size: Int): ByteArray {
        if (offset < 0 || offset + size > bytes.size) throw java.io.IOException("Read past the end of the file")
        return bytes.copyOfRange(offset.toInt(), offset.toInt() + size)
    }
    override fun close() {}
}

class FileBlob(private val file: File, private val deleteOnClose: Boolean = false) : Blob {
    private val raf = RandomAccessFile(file, "r")
    override val length: Long get() = raf.length()
    override fun read(offset: Long, size: Int): ByteArray {
        if (offset < 0 || offset + size > raf.length()) throw java.io.IOException("Read past the end of the file")
        val out = ByteArray(size)
        raf.seek(offset)
        raf.readFully(out)
        return out
    }
    override fun close() {
        raf.close()
        if (deleteOnClose) file.delete()
    }
}

/** The files of a SWORD module, looked up by path relative to the module library root (case-insensitive). */
interface SwordFiles : Closeable {
    fun open(path: String): Blob?
    fun list(prefix: String): List<String>
    fun readText(path: String): ByteArray?
}

/** A SWORD zip. Big members are spilled to [scratch] so only the pages being read are in memory. */
class ZipSwordFiles(private val zip: ZipFile, private val scratch: File) : SwordFiles {
    private val byName = zip.entries().asSequence().filter { !it.isDirectory }.associateBy { it.name.lowercase().trimStart('/') }
    private val opened = ArrayList<Blob>()

    override fun list(prefix: String): List<String> =
        byName.keys.filter { it.startsWith(prefix.lowercase()) }.map { byName.getValue(it).name }

    override fun readText(path: String): ByteArray? =
        byName[path.lowercase()]?.let { e -> zip.getInputStream(e).use { it.readBytes() } }

    override fun open(path: String): Blob? {
        val entry = byName[path.lowercase()] ?: return null
        val blob = if (entry.size in 0..IN_MEMORY_LIMIT) {
            BytesBlob(zip.getInputStream(entry).use { it.readBytes() })
        } else {
            scratch.mkdirs()
            val tmp = File.createTempFile("sword", ".part", scratch)
            zip.getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            FileBlob(tmp, deleteOnClose = true)
        }
        opened += blob
        return blob
    }

    override fun close() {
        opened.forEach { runCatching { it.close() } }
        zip.close()
    }

    private companion object {
        const val IN_MEMORY_LIMIT = 8L * 1024 * 1024
    }
}
