package app.word.core.modules.sword

import app.word.core.model.VerseId
import app.word.core.modules.ImportException
import app.word.core.modules.KjvIndex
import app.word.core.modules.ModuleType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** The SWORD verse-module drivers this reader understands. */
enum class SwordDriver(val confName: String, val type: ModuleType, val compressed: Boolean, val wide: Boolean) {
    Z_TEXT("zText", ModuleType.BIBLE, compressed = true, wide = false),
    Z_COM("zCom", ModuleType.COMMENTARY, compressed = true, wide = false),
    Z_TEXT4("zText4", ModuleType.BIBLE, compressed = true, wide = true),
    Z_COM4("zCom4", ModuleType.COMMENTARY, compressed = true, wide = true),
    RAW_TEXT("RawText", ModuleType.BIBLE, compressed = false, wide = false),
    RAW_COM("RawCom", ModuleType.COMMENTARY, compressed = false, wide = false),
    RAW_TEXT4("RawText4", ModuleType.BIBLE, compressed = false, wide = true),
    RAW_COM4("RawCom4", ModuleType.COMMENTARY, compressed = false, wide = true),
    ;

    companion object {
        fun of(name: String): SwordDriver? = entries.firstOrNull { it.confName.equals(name, ignoreCase = true) }
    }
}

/** One non-empty slot of a testament: the verse it belongs to, the identity of its bytes, and the bytes. */
class SwordRecord(val id: VerseId, val key: String, val bytes: ByteArray)

/**
 * Reads the verse records of a SWORD module in file order. Index records are little endian:
 * raw modules (`ot`, `ot.vss`): offset u32, size u16 (u32 for the "4" drivers);
 * compressed modules (`ot.bzv`, `ot.bzs`, `ot.bzz`): verse record = block number u32, offset in the unpacked block
 * u32, size u16 (u32); block record = offset in .bzz u32, packed size u32, unpacked size u32.
 */
class SwordReader(private val files: SwordFiles, private val dataPath: String, private val driver: SwordDriver) {

    /** Streams every non-empty record of [testament] (1 = OT, 2 = NT); false when the module has no such file. */
    fun read(testament: Int, onRecord: (SwordRecord) -> Unit): Boolean {
        val base = dataPath + if (testament == 1) "ot" else "nt"
        return if (driver.compressed) readCompressed(testament, base, onRecord) else readRaw(testament, base, onRecord)
    }

    private fun readRaw(testament: Int, base: String, onRecord: (SwordRecord) -> Unit): Boolean {
        val index = files.open("$base.vss") ?: return false
        val data = files.open(base) ?: return false
        val recSize = if (driver.wide) 8 else 6
        val total = (index.length / recSize).toInt()
        KjvIndex.walk(testament) { slot, id ->
            if (slot >= total) return@walk
            val rec = ByteBuffer.wrap(index.read(slot.toLong() * recSize, recSize)).order(ByteOrder.LITTLE_ENDIAN)
            val offset = rec.int.toLong() and 0xFFFFFFFFL
            val size = if (driver.wide) rec.int else rec.short.toInt() and 0xFFFF
            if (size > 0 && offset + size <= data.length) onRecord(SwordRecord(id, "$offset:$size", data.read(offset, size)))
        }
        return true
    }

    private fun readCompressed(testament: Int, base: String, onRecord: (SwordRecord) -> Unit): Boolean {
        val verses = files.open("$base.bzv") ?: return false
        val blocks = files.open("$base.bzs") ?: return false
        val data = files.open("$base.bzz") ?: return false
        val recSize = if (driver.wide) 12 else 10
        val total = (verses.length / recSize).toInt()
        var cachedNumber = -1L
        var cached = ByteArray(0)
        KjvIndex.walk(testament) { slot, id ->
            if (slot >= total) return@walk
            val rec = ByteBuffer.wrap(verses.read(slot.toLong() * recSize, recSize)).order(ByteOrder.LITTLE_ENDIAN)
            val blockNumber = rec.int.toLong() and 0xFFFFFFFFL
            val start = rec.int
            val size = if (driver.wide) rec.int else rec.short.toInt() and 0xFFFF
            if (size <= 0) return@walk
            if (blockNumber != cachedNumber) {
                val b = ByteBuffer.wrap(blocks.read(blockNumber * 12, 12)).order(ByteOrder.LITTLE_ENDIAN)
                val offset = b.int.toLong() and 0xFFFFFFFFL
                val packed = b.int
                val unpacked = b.int
                cached = inflate(data.read(offset, packed), unpacked)
                cachedNumber = blockNumber
            }
            if (start < 0 || start + size > cached.size) return@walk
            onRecord(SwordRecord(id, "$blockNumber:$start:$size", cached.copyOfRange(start, start + size)))
        }
        return true
    }

    private fun inflate(packed: ByteArray, expected: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            val out = java.io.ByteArrayOutputStream(maxOf(expected, 1024))
            val buf = ByteArray(16 * 1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw ImportException("A compressed block in this module is damaged.", e)
        } finally {
            inflater.end()
        }
    }
}
