package app.word.core.modules.osis

import android.util.Xml
import app.word.core.model.VerseId
import app.word.core.modules.ImportException
import app.word.core.modules.ImportSource
import app.word.core.modules.MarkupBuilder
import app.word.core.modules.MarkupConverter
import app.word.core.modules.ModuleImporter
import app.word.core.modules.ModuleMeta
import app.word.core.modules.ModuleSink
import app.word.core.modules.ModuleType
import app.word.core.modules.Progress
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * OSIS XML, streamed with [XmlPullParser] so a whole-Bible file never sits in memory.
 *
 * Bibles: `<verse osisID="Gen.1.1">...</verse>` and the milestone form `<verse sID=.../>...<verse eID=.../>`.
 * Commentaries: `<div annotateRef="Gen.1.1-Gen.1.5">...</div>` (also `type="commentary"` divs keyed by osisID).
 * Whatever comes first decides the module's type. Headings between Bible verses are dropped; notes are skipped.
 */
class OsisImporter(private val newParser: () -> XmlPullParser = { Xml.newPullParser() }) : ModuleImporter {

    override fun accepts(source: ImportSource): Boolean = when (source.extension) {
        "osis" -> true
        "xml" -> peek(source.file.inputStream())
        "zip" -> runCatching { ZipFile(source.file).use { z -> osisEntry(z)?.let { peek(z.getInputStream(it)) } == true } }.getOrDefault(false)
        else -> false
    }

    override fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        if (source.extension == "zip") {
            ZipFile(source.file).use { zip ->
                val entry = osisEntry(zip) ?: throw ImportException("No OSIS .xml or .osis file in this zip.")
                parse(zip.getInputStream(entry), maxOf(entry.size, 1L), source, sink, progress)
            }
        } else {
            parse(source.file.inputStream(), maxOf(source.file.length(), 1L), source, sink, progress)
        }
    }

    private fun osisEntry(zip: ZipFile) = zip.entries().asSequence()
        .firstOrNull { !it.isDirectory && it.name.lowercase().let { n -> n.endsWith(".osis") || n.endsWith(".xml") } }

    private fun peek(input: InputStream): Boolean = input.use { s ->
        val head = ByteArray(4096)
        val n = s.read(head).coerceAtLeast(0)
        String(head, 0, n, Charsets.UTF_8).contains("<osis", ignoreCase = true)
    }

    private fun parse(raw: InputStream, size: Long, source: ImportSource, sink: ModuleSink, progress: Progress) {
        val counted = CountingStream(raw)
        val parser = newParser()
        val styler = MarkupConverter(MarkupConverter.Format.OSIS)
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(counted, null)
            Walk(parser, styler, source, sink) { progress.report((counted.count.toFloat() / size).coerceIn(0f, 0.99f)) }.run()
        } catch (e: XmlPullParserException) {
            throw ImportException("This file is not valid XML: ${e.message?.take(120)}", e)
        } finally {
            counted.close()
        }
        progress.report(1f)
    }

    private class CountingStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }

    /** One pass over the document. */
    private class Walk(
        private val p: XmlPullParser,
        private val styler: MarkupConverter,
        private val source: ImportSource,
        private val sink: ModuleSink,
        private val onProgress: () -> Unit,
    ) {
        private val header = HashMap<String, String>()
        private var headerText: StringBuilder? = null
        private var inHeader = false
        private var workLang = ""
        private var osisWork = ""

        private var type: ModuleType? = null
        private var range: Pair<VerseId, VerseId>? = null
        private var builder = MarkupBuilder()
        private var containerVerse = false
        private var divDepth = 0
        private var skipName: String? = null
        private var skipDepth = 0
        private var tick = 0

        fun run() {
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> start()
                    XmlPullParser.END_TAG -> end()
                    XmlPullParser.TEXT -> text(p.text)
                }
                if (++tick % 4096 == 0) onProgress()
                event = p.next()
            }
            flush()
            if (type == null) throw ImportException("No verses (osisID) or commentary sections (annotateRef) found in this OSIS file.")
        }

        private fun attrs(): Map<String, String> = (0 until p.attributeCount).associate { p.getAttributeName(it) to p.getAttributeValue(it) }

        private fun start() {
            val name = p.name
            val attrs = attrs()
            if (inHeader) { headerText = StringBuilder(); return }
            when (name) {
                "header" -> inHeader = true
                "osisText" -> { workLang = attrs["xml:lang"].orEmpty(); osisWork = attrs["osisIDWork"].orEmpty() }
                "verse" -> startVerse(attrs)
                "div" -> when {
                    type == ModuleType.COMMENTARY && range != null -> { divDepth++; element(name, attrs) }
                    !startDiv(attrs) -> element(name, attrs)
                }
                else -> element(name, attrs)
            }
        }

        private fun startVerse(attrs: Map<String, String>) {
            if (type == ModuleType.COMMENTARY) return
            val eid = attrs["eID"]
            if (eid != null) { flush(); return }
            val ref = attrs["osisID"] ?: attrs["sID"] ?: return
            val r = OsisRef.parse(ref) ?: return
            flush()
            beginModule(ModuleType.BIBLE)
            range = r
            containerVerse = attrs["sID"] == null
        }

        /** Starts a commentary entry on a div that names verses; false when this div is not one. */
        private fun startDiv(attrs: Map<String, String>): Boolean {
            if (type == ModuleType.BIBLE) return false
            val annotate = attrs["annotateRef"]
            val keyed = attrs["osisID"]?.takeIf { attrs["type"] in COMMENTARY_TYPES }
            val r = OsisRef.parse(annotate ?: keyed ?: return false) ?: return false
            flush()
            beginModule(ModuleType.COMMENTARY)
            range = r
            containerVerse = false
            divDepth = 1
            return true
        }

        private fun element(name: String, attrs: Map<String, String>) {
            if (range == null) return
            if (skipName != null) { if (name == skipName) skipDepth++; return }
            if (styler.applyElement(name, false, attrs, builder)) { skipName = name; skipDepth = 1 }
        }

        private fun text(s: String) {
            if (inHeader) { headerText?.append(s); return }
            if (range != null && skipName == null) builder.text(s)
        }

        private fun end() {
            val name = p.name
            if (inHeader) {
                if (name == "header") inHeader = false
                else headerText?.let { t -> header.putIfAbsent(name, t.toString().trim()) }
                headerText = null
                return
            }
            if (skipName != null) {
                if (name == skipName && --skipDepth == 0) skipName = null
                return
            }
            when {
                range == null -> {}
                name == "verse" -> if (containerVerse) flush()
                name == "div" && type == ModuleType.COMMENTARY && !containerVerse -> if (--divDepth <= 0) flush() else styler.applyElement(name, true, emptyMap(), builder)
                else -> styler.applyElement(name, true, emptyMap(), builder)
            }
        }

        private fun flush() {
            val r = range ?: return
            val text = builder.build()
            range = null
            containerVerse = false
            divDepth = 0
            builder = MarkupBuilder()
            if (text.isBlank()) return
            if (type == ModuleType.BIBLE && r.first.verse == 0) return
            sink.entry(r.first, r.second, text)
        }

        private fun beginModule(t: ModuleType) {
            if (type != null) return
            type = t
            val id = osisWork.ifBlank { source.displayName.substringBeforeLast('.') }.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
            val about = listOfNotNull(
                header["description"]?.takeIf { it.isNotBlank() },
                header["rights"]?.takeIf { it.isNotBlank() }?.let { "Rights: $it" },
                header["publisher"]?.takeIf { it.isNotBlank() }?.let { "Publisher: $it" },
                header["identifier"]?.takeIf { it.isNotBlank() }?.let { "Identifier: $it" },
            ).joinToString("\n\n").ifBlank { "No license text in this file; check the source for its terms." }
            sink.begin(
                ModuleMeta(
                    id = id,
                    name = header["title"]?.takeIf { it.isNotBlank() } ?: osisWork.ifBlank { source.displayName.substringBeforeLast('.') },
                    type = t,
                    language = header["language"]?.takeIf { it.isNotBlank() } ?: workLang,
                    about = about,
                    versification = "KJV",
                    format = "osis",
                ),
            )
        }
    }

    private companion object {
        val COMMENTARY_TYPES = setOf("commentary", "x-commentary")
    }
}
