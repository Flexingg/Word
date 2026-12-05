package app.word.core.modules

import app.word.core.model.VerseId
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Builds small SWORD modules (as zips) and other sample files in test code. */
object Fixtures {
    /** One entry of a verse module: the text covers [start]..[end] (verses only). */
    class Span(val start: VerseId, val end: VerseId, val text: String) {
        constructor(id: VerseId, text: String) : this(id, id, text)
    }

    fun v(book: Int, chapter: Int, verse: Int) = VerseId.of(book, chapter, verse)

    fun conf(
        name: String,
        driver: String,
        dataPath: String,
        extra: Map<String, String> = mapOf("CompressType" to "ZIP", "BlockType" to "BOOK"),
    ): String = buildString {
        append("[$name]\nDescription=Test $name\nDataPath=$dataPath\nModDrv=$driver\nSourceType=OSIS\nEncoding=UTF-8\n")
        append("Lang=en\nAbout=Line one\\par Line two \\u8212? done\nDistributionLicense=Public Domain\n")
        extra.forEach { (k, val_) -> append("$k=$val_\n") }
    }

    /** The bytes of a SWORD verse module's data files for [spans], keyed by file name. */
    fun verseFiles(spans: List<Span>, compressed: Boolean, wide: Boolean = false): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        for (testament in 1..2) {
            val mine = spans.filter { (it.start.book > Canon.OT_BOOKS) == (testament == 2) }
            if (mine.isEmpty()) continue
            val slotText = HashMap<Int, Pair<Int, Int>>() // slot to (offset, size) in the block
            val block = ByteArrayOutputStream()
            for (s in mine) {
                val bytes = s.text.toByteArray()
                val offset = block.size()
                block.write(bytes)
                KjvIndex.walk(testament) { slot, id ->
                    if (id.verse > 0 && id.value in s.start.value..s.end.value) slotText[slot] = offset to bytes.size
                }
            }
            val name = if (testament == 1) "ot" else "nt"
            val slots = KjvIndex.slots(testament)
            val index = ByteBuffer.allocate(slots * (if (compressed) (if (wide) 12 else 10) else (if (wide) 8 else 6))).order(ByteOrder.LITTLE_ENDIAN)
            for (slot in 0 until slots) {
                val (offset, size) = slotText[slot] ?: (0 to 0)
                if (compressed) { index.putInt(0); index.putInt(offset) } else index.putInt(offset)
                if (wide) index.putInt(size) else index.putShort(size.toShort())
            }
            if (compressed) {
                val raw = block.toByteArray()
                val packed = deflate(raw)
                out["$name.bzv"] = index.array()
                out["$name.bzs"] = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(packed.size).putInt(raw.size).array()
                out["$name.bzz"] = packed
            } else {
                out["$name.vss"] = index.array()
                out[name] = block.toByteArray()
            }
        }
        return out
    }

    fun deflate(raw: ByteArray): ByteArray {
        val d = Deflater()
        d.setInput(raw)
        d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    fun zip(dir: File, name: String, files: Map<String, ByteArray>): File {
        val f = File(dir, name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((path, bytes) in files) {
                z.putNextEntry(ZipEntry(path))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return f
    }

    fun swordZip(
        dir: File,
        name: String,
        driver: String,
        spans: List<Span>,
        zipName: String = "$name.zip",
        extra: Map<String, String> = mapOf("CompressType" to "ZIP", "BlockType" to "BOOK"),
    ): File {
        val d = SwordDriverInfo.of(driver)
        val path = "./modules/texts/${driver.lowercase()}/${name.lowercase()}/"
        val files = LinkedHashMap<String, ByteArray>()
        files["mods.d/${name.lowercase()}.conf"] = conf(name, driver, path, extra).toByteArray()
        verseFiles(spans, d.first, d.second).forEach { (n, b) -> files["modules/texts/${driver.lowercase()}/${name.lowercase()}/$n"] = b }
        return zip(dir, zipName, files)
    }

    /** (compressed, wide) of a driver name. */
    private object SwordDriverInfo {
        fun of(driver: String): Pair<Boolean, Boolean> = driver.lowercase().let { (it.startsWith("z")) to it.endsWith("4") }
    }
}

/** Collects what an importer produces. */
class CollectingSink : ModuleSink {
    var meta: ModuleMeta? = null
    val entries = ArrayList<ModuleEntry>()
    val sections = ArrayList<BookSection>()

    override fun begin(meta: ModuleMeta) { this.meta = meta }
    override fun entry(start: VerseId, end: VerseId, text: String) { entries += ModuleEntry(start, end, text) }
    override fun section(level: Int, title: String, text: String) { sections += BookSection(sections.size, level, title, text) }

    fun textAt(id: VerseId): String? = entries.firstOrNull { id.value in it.start.value..it.end.value }?.text
}
