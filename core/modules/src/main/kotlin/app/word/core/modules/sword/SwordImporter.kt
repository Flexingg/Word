package app.word.core.modules.sword

import app.word.core.model.VerseId
import app.word.core.modules.Canon
import app.word.core.modules.ImportException
import app.word.core.modules.ImportSource
import app.word.core.modules.MarkupConverter
import app.word.core.modules.ModuleImporter
import app.word.core.modules.ModuleMeta
import app.word.core.modules.ModuleSink
import app.word.core.modules.ModuleType
import app.word.core.modules.Progress
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

/**
 * CrossWire SWORD modules as a zip (`mods.d/<name>.conf` plus `modules/...`). Our own reader, no JSword: the
 * four verse drivers (zText, zCom, RawText, RawCom; and their 4-byte "4" variants) with ZIP (zlib) or no
 * compression and the KJV versification. Everything else is refused with a message saying why.
 */
class SwordImporter(private val scratch: File) : ModuleImporter {

    override fun accepts(source: ImportSource): Boolean {
        if (source.extension != "zip") return false
        return runCatching { ZipFile(source.file).use { z -> z.entries().asSequence().any { isConf(it.name) } } }.getOrDefault(false)
    }

    override fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        val zip = try {
            ZipFile(source.file)
        } catch (e: java.io.IOException) {
            throw ImportException("This zip file cannot be opened.", e)
        }
        ZipSwordFiles(zip, scratch).use { files ->
            val confName = files.list("mods.d/").firstOrNull { isConf(it) }
                ?: throw ImportException("No mods.d/*.conf in this zip, so it is not a SWORD module.")
            val conf = SwordConf.parse(decodeConf(files.readText(confName)!!))
            importModule(files, conf, sink, progress)
        }
    }

    private fun importModule(files: SwordFiles, conf: SwordConf, sink: ModuleSink, progress: Progress) {
        checkSupported(conf)
        val driver = SwordDriver.of(conf.driver)!!
        val charset = charsetOf(conf)
        val converter = MarkupConverter(MarkupConverter.Format.of(conf.sourceType))
        val dataPath = conf.dataPath.removePrefix("./").trim('/').let { if (it.isEmpty()) "" else "$it/" }

        sink.begin(
            ModuleMeta(
                id = idOf(conf.moduleName),
                name = conf.description.ifBlank { conf.moduleName },
                type = driver.type,
                language = conf.lang,
                about = conf.aboutText(),
                versification = "KJV",
                format = "sword",
            ),
        )

        val reader = SwordReader(files, dataPath, driver)
        val merger = RangeMerger(driver.type == ModuleType.COMMENTARY) { start, end, bytes ->
            val text = converter.convert(decode(bytes, charset))
            if (text.isNotBlank()) sink.entry(start, end, text)
        }
        var found = false
        for (testament in 1..2) {
            found = reader.read(testament) { rec ->
                if (driver.type == ModuleType.BIBLE && rec.id.verse == 0) return@read
                merger.add(rec)
                progress.report(rec.id.book / 66f)
            } || found
            merger.flush()
        }
        if (!found) throw ImportException("The data files named by DataPath (${conf.dataPath}) are not in this zip.")
        progress.report(1f)
    }

    /**
     * Joins consecutive records that point at the same bytes: a commentary entry that covers several verses.
     * For commentaries it also stretches an entry over the empty verses that follow it in the same chapter: modules
     * such as MHCC store "Verses 1-8" and "Verses 9-21" in John 3:1's entry and leave 3:9-21 empty, so without this
     * John 3:16 would show no comment at all.
     */
    internal class RangeMerger(private val merge: Boolean, private val emit: (VerseId, VerseId, ByteArray) -> Unit) {
        private var start: VerseId? = null
        private var end: VerseId? = null
        private var key: String? = null
        private var bytes: ByteArray = ByteArray(0)

        fun add(rec: SwordRecord) {
            val s = start
            if (merge && s != null && rec.key == key && s.verse > 0 && rec.id.verse > 0) {
                end = rec.id
                return
            }
            flush(next = rec.id)
            start = rec.id
            end = rec.id
            key = rec.key
            bytes = rec.bytes
        }

        /** Extends a commentary verse entry up to the verse before [next], or to the chapter's end. */
        private fun fillGap(next: VerseId?) {
            val e = end ?: return
            if (!merge || start?.verse == 0 || e.verse == 0) return
            val last = if (next != null && next.book == e.book && next.chapter == e.chapter) next.verse - 1
            else Canon.verseCount(e.book, e.chapter)
            if (last > e.verse) end = VerseId.of(e.book, e.chapter, last)
        }

        /** Emits the pending entry; [next] is the following record, or null at the end of a testament. */
        fun flush(next: VerseId? = null) {
            val s = start ?: return
            fillGap(next)
            emit(s, end!!, bytes)
            start = null
            key = null
        }
    }

    companion object {
        private fun isConf(name: String) = name.lowercase().let { it.startsWith("mods.d/") && it.endsWith(".conf") }

        fun idOf(moduleName: String): String = moduleName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")

        /** Throws [ImportException] for encrypted modules and for drivers, compression or versification we lack. */
        fun checkSupported(conf: SwordConf) {
            if (conf.isEncrypted) {
                throw ImportException("${conf.moduleName} is encrypted (it needs an unlock key). Encrypted modules are not supported.")
            }
            val driver = SwordDriver.of(conf.driver) ?: throw ImportException(
                when (conf.driver.lowercase()) {
                    "rawgenbook", "rawld", "rawld4", "zld" -> "The ${conf.driver} driver (dictionaries and general books) is not supported yet. Supported: zText, zCom, RawText, RawCom."
                    "" -> "This module's .conf has no ModDrv."
                    else -> "The ${conf.driver} driver is not supported. Supported: zText, zCom, RawText, RawCom."
                },
            )
            if (driver.compressed) {
                when (conf.compressType) {
                    "ZIP" -> {}
                    "" , "LZSS" -> throw ImportException("This module uses LZSS compression, which is not supported. Only ZIP-compressed modules can be imported.")
                    else -> throw ImportException("This module uses ${conf.compressType} compression, which is not supported. Only ZIP-compressed modules can be imported.")
                }
            }
            if (!conf.versification.equals("KJV", ignoreCase = true)) {
                throw ImportException("The ${conf.versification} versification is not supported yet; only KJV verse numbering is.")
            }
        }

        private fun decodeConf(bytes: ByteArray): String = decode(bytes, null)

        private fun charsetOf(conf: SwordConf): Charset? = when (conf.encoding.uppercase()) {
            "UTF-8", "UTF8" -> Charsets.UTF_8
            "LATIN-1", "ISO-8859-1", "ISO8859-1", "CP1252", "WINDOWS-1252" -> Charset.forName("windows-1252")
            else -> null // not stated: UTF-8 if it decodes, else Windows-1252
        }

        /** Decodes [bytes] with [charset], or by guessing (strict UTF-8, then Windows-1252) when it is null. */
        fun decode(bytes: ByteArray, charset: Charset?): String {
            if (charset != null) return String(bytes, charset)
            return try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
        }
    }
}
