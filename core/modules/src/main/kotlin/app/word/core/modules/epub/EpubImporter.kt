package app.word.core.modules.epub

import app.word.core.modules.ImportException
import app.word.core.modules.ImportSource
import app.word.core.modules.ModuleImporter
import app.word.core.modules.ModuleMeta
import app.word.core.modules.ModuleSink
import app.word.core.modules.ModuleType
import app.word.core.modules.Progress
import app.word.core.modules.StyledText
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * EPUB 2 / EPUB 3 importer: validates ZIP limits and DRM, reads OPF metadata/manifest/spine + nav/NCX TOC,
 * splits `#fragment` TOC targets within shared XHTML files, and emits `Mk`-styled sections with a canonical
 * SHA-256 [ModuleMeta.contentHash].
 */
class EpubImporter : ModuleImporter {
    override fun accepts(source: ImportSource): Boolean = source.extension == "epub"

    override fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        var totalBytesRead = 0L
        ZipFile(source.file).use { zip ->
            val entriesByPath = HashMap<String, ZipEntry>()
            val zipEntries = zip.entries()
            while (zipEntries.hasMoreElements()) {
                val entry = zipEntries.nextElement()
                if (entry.isDirectory) continue
                val norm = normalizeZipPath(entry.name)
                    ?: throw ImportException("Unsafe path in EPUB archive.")
                entriesByPath[norm] = entry
            }

            fun readBytesLimited(path: String): ByteArray {
                val norm = normalizeZipPath(path) ?: throw ImportException("Invalid path in EPUB.")
                val entry = entriesByPath[norm] ?: throw ImportException("Missing entry in EPUB: $norm")
                if (entry.size > MAX_ENTRY_BYTES) throw ImportException("EPUB entry too large: $norm")
                zip.getInputStream(entry).use { stream ->
                    val buf = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var entryTotal = 0L
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        entryTotal += n
                        totalBytesRead += n
                        if (entryTotal > MAX_ENTRY_BYTES) throw ImportException("EPUB entry exceeds size limit: $norm")
                        if (totalBytesRead > MAX_TOTAL_BYTES) throw ImportException("EPUB exceeds maximum uncompressed size.")
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
            }

            if (entriesByPath.containsKey("META-INF/encryption.xml")) {
                val encXml = readBytesLimited("META-INF/encryption.xml").toString(Charsets.UTF_8)
                checkDrm(encXml)
            }

            if (!entriesByPath.containsKey("META-INF/container.xml")) {
                throw ImportException("Not a valid EPUB (missing META-INF/container.xml).")
            }
            val containerXml = readBytesLimited("META-INF/container.xml").toString(Charsets.UTF_8)
            val opfPath = parseContainerOpfPath(containerXml)
                ?: throw ImportException("Not a valid EPUB (no OPF rootfile in container.xml).")
            val opfDir = parentDir(opfPath)
            val opfXml = readBytesLimited(opfPath).toString(Charsets.UTF_8)
            val opf = parseOpf(opfXml, opfDir)

            if (opf.spine.isEmpty()) throw ImportException("This EPUB has no spine chapters.")

            val tocEntries = extractToc(opf, entriesByPath, ::readBytesLimited)
            val tocByPath = tocEntries.groupBy { it.path }

            data class RawSec(val level: Int, val title: String, val text: String)
            val sections = ArrayList<RawSec>()
            val spineItems = opf.spine.mapNotNull { idref -> opf.manifest[idref] }

            spineItems.forEachIndexed { idx, item ->
                if (!entriesByPath.containsKey(item.path)) return@forEachIndexed
                if (!isHtmlMediaType(item.mediaType, item.path)) return@forEachIndexed
                val html = readBytesLimited(item.path).toString(Charsets.UTF_8)
                val tocHits = tocByPath[item.path].orEmpty()
                val fragTargets = tocHits.mapNotNull { it.fragment?.takeIf { f -> f.isNotEmpty() } }.distinct()

                if (fragTargets.isNotEmpty()) {
                    val split = EpubHtml.splitByFragments(html, fragTargets.toSet())
                    val tocByFrag = tocHits.filter { !it.fragment.isNullOrEmpty() }.associateBy { it.fragment!! }
                    for ((frag, mkText) in split) {
                        if (mkText.isBlank()) continue
                        val entry = if (frag != null) tocByFrag[frag] else tocHits.firstOrNull { it.fragment.isNullOrEmpty() }
                        val level = entry?.level ?: tocHits.firstOrNull()?.level ?: 1
                        val title = (entry?.title ?: firstHeadingTitle(mkText) ?: fallbackTitle(sections.size)).take(200)
                        sections += RawSec(level, title, mkText)
                    }
                } else {
                    val mkText = EpubHtml.toMarkup(html)
                    if (mkText.isNotBlank()) {
                        val firstToc = tocHits.firstOrNull()
                        val level = firstToc?.level ?: 1
                        val title = (firstToc?.title ?: firstHeadingTitle(mkText) ?: fallbackTitle(sections.size)).take(200)
                        sections += RawSec(level, title, mkText)
                    }
                }
                progress.report(((idx + 1).toFloat() / spineItems.size).coerceIn(0f, 0.99f))
            }

            if (sections.isEmpty()) throw ImportException("No readable text found in this EPUB.")

            val digest = MessageDigest.getInstance("SHA-256")
            for (s in sections) {
                digest.update(s.title.toByteArray(Charsets.UTF_8))
                digest.update('\n'.code.toByte())
                digest.update(s.text.toByteArray(Charsets.UTF_8))
                digest.update('\n'.code.toByte())
            }
            val contentHash = digest.digest().joinToString("") { "%02x".format(it) }
            val fallbackName = source.displayName.substringBeforeLast('.').ifBlank { "Book" }
            val bookTitle = opf.title.ifBlank { fallbackName }.take(200)

            sink.begin(
                ModuleMeta(
                    id = idOf(bookTitle, source.displayName),
                    name = bookTitle,
                    type = ModuleType.BOOK,
                    language = opf.language.take(32),
                    about = opf.about.ifBlank {
                        buildString {
                            if (opf.author.isNotBlank()) append("By ${opf.author}. ")
                            append("Imported from ${source.displayName}.")
                        }
                    }.take(4000),
                    format = "epub",
                    author = opf.author.take(200),
                    contentHash = contentHash,
                ),
            )
            for (s in sections) {
                sink.section(s.level.coerceAtLeast(1), s.title, s.text)
            }
            progress.report(1f)
        }
    }

    private data class ManifestItem(val id: String, val path: String, val mediaType: String, val properties: Set<String>)
    private data class OpfData(
        val title: String,
        val author: String,
        val language: String,
        val about: String,
        val manifest: Map<String, ManifestItem>,
        val spine: List<String>,
        val spineTocId: String?,
    )
    private data class TocEntry(val path: String, val fragment: String?, val title: String, val level: Int)

    private sealed interface XmlEv {
        data class Start(val tag: String, val attrs: Map<String, String>) : XmlEv
        data class End(val tag: String) : XmlEv
        data class Text(val text: String) : XmlEv
    }

    private fun scanXml(raw: String, onEvent: (XmlEv) -> Unit) {
        var s = raw.removePrefix("\uFEFF")
        s = s.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        s = s.replace(Regex("<\\?.*?\\?>", RegexOption.DOT_MATCHES_ALL), "")
        s = s.replace(Regex("<!DOCTYPE.*?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        var i = 0
        val n = s.length
        while (i < n) {
            val lt = s.indexOf('<', i)
            if (lt < 0) {
                if (i < n) onEvent(XmlEv.Text(s.substring(i)))
                break
            }
            if (lt > i) onEvent(XmlEv.Text(s.substring(i, lt)))
            val gt = findTagEnd(s, lt + 1)
            if (gt < 0) {
                onEvent(XmlEv.Text(s.substring(lt)))
                break
            }
            val body = s.substring(lt + 1, gt).trim()
            i = gt + 1
            if (body.isEmpty() || body.startsWith("!")) continue
            if (body.startsWith("/")) {
                val closeName = body.substring(1).trim().substringBefore(' ').substringAfter(':').lowercase()
                if (closeName.isNotEmpty()) onEvent(XmlEv.End(closeName))
            } else {
                val selfClosing = body.endsWith("/")
                val inner = if (selfClosing) body.dropLast(1).trimEnd() else body
                val sp = inner.indexOfFirst { it.isWhitespace() }
                val rawTag = (if (sp < 0) inner else inner.substring(0, sp)).substringAfter(':').lowercase()
                val attrStr = if (sp < 0) "" else inner.substring(sp + 1)
                val attrs = parseAttrs(attrStr)
                onEvent(XmlEv.Start(rawTag, attrs))
                if (selfClosing) onEvent(XmlEv.End(rawTag))
            }
        }
    }

    private fun findTagEnd(s: String, from: Int): Int {
        var quote: Char? = null
        var i = from
        while (i < s.length) {
            val c = s[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i
            }
            i++
        }
        return -1
    }

    private fun parseAttrs(attrStr: String): Map<String, String> {
        if (attrStr.isBlank()) return emptyMap()
        val out = HashMap<String, String>()
        for (m in ATTR_RE.findAll(attrStr)) {
            val k = m.groupValues[1].lowercase()
            val v = EpubHtml.decodeEntities(m.groupValues[2].ifEmpty { m.groupValues[3] }).trim()
            out[k] = v
            out[k.substringAfter(':')] = v
        }
        return out
    }

    private fun checkDrm(encXml: String) {
        var sawEncryptedData = false
        var sawMethod = false
        scanXml(encXml) { ev ->
            when (ev) {
                is XmlEv.Start -> when (ev.tag) {
                    "encrypteddata" -> { sawEncryptedData = true; sawMethod = false }
                    "encryptionmethod" -> {
                        sawMethod = true
                        val alg = ev.attrs["algorithm"].orEmpty()
                        if (alg !in ALLOWED_FONT_OBFUSCATION) {
                            throw ImportException("This EPUB is DRM-protected ($alg) and cannot be imported.")
                        }
                    }
                }
                is XmlEv.End -> if (ev.tag == "encrypteddata") {
                    if (sawEncryptedData && !sawMethod) {
                        throw ImportException("This EPUB is encrypted and cannot be imported.")
                    }
                    sawEncryptedData = false
                }
                is XmlEv.Text -> {}
            }
        }
    }

    private fun parseContainerOpfPath(containerXml: String): String? {
        var found: String? = null
        scanXml(containerXml) { ev ->
            if (ev is XmlEv.Start && ev.tag == "rootfile" && found == null) {
                val path = ev.attrs["full-path"]
                if (!path.isNullOrBlank()) found = normalizeZipPath(path)
            }
        }
        return found
    }

    private fun parseOpf(xml: String, opfDir: String): OpfData {
        var title = ""
        var author = ""
        var language = ""
        var about = ""
        val manifest = LinkedHashMap<String, ManifestItem>()
        val spine = ArrayList<String>()
        var spineTocId: String? = null
        var activeMetaTag: String? = null
        val textBuf = StringBuilder()

        scanXml(xml) { ev ->
            when (ev) {
                is XmlEv.Start -> when (ev.tag) {
                    "title", "creator", "language", "description" -> {
                        activeMetaTag = ev.tag
                        textBuf.setLength(0)
                    }
                    "item" -> {
                        val id = ev.attrs["id"]
                        val href = ev.attrs["href"]
                        val mt = ev.attrs["media-type"].orEmpty()
                        val props = ev.attrs["properties"]?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }?.toSet().orEmpty()
                        if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                            val resolved = resolveRelative(opfDir, href)
                            if (resolved != null) {
                                manifest[id] = ManifestItem(id, resolved, mt, props)
                            }
                        }
                    }
                    "spine" -> spineTocId = ev.attrs["toc"]
                    "itemref" -> {
                        val linear = ev.attrs["linear"]
                        val idref = ev.attrs["idref"]
                        if (!idref.isNullOrBlank() && !linear.equals("no", ignoreCase = true)) {
                            spine += idref
                        }
                    }
                }
                is XmlEv.Text -> if (activeMetaTag != null) textBuf.append(ev.text)
                is XmlEv.End -> if (ev.tag == activeMetaTag) {
                    val value = EpubHtml.decodeEntities(textBuf.toString()).trim()
                    when (ev.tag) {
                        "title" -> if (title.isEmpty()) title = value
                        "creator" -> if (author.isEmpty()) author = value else if (value.isNotEmpty()) author = "$author, $value"
                        "language" -> if (language.isEmpty()) language = value
                        "description" -> if (about.isEmpty()) about = EpubHtml.decodeEntities(value.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
                    }
                    activeMetaTag = null
                }
            }
        }
        return OpfData(title, author, language, about, manifest, spine, spineTocId)
    }

    private fun extractToc(
        opf: OpfData,
        entriesByPath: Map<String, ZipEntry>,
        readBytes: (String) -> ByteArray,
    ): List<TocEntry> {
        val navItem = opf.manifest.values.firstOrNull { "nav" in it.properties }
        if (navItem != null && entriesByPath.containsKey(navItem.path)) {
            val navHtml = readBytes(navItem.path).toString(Charsets.UTF_8)
            val entries = parseNavToc(navHtml, parentDir(navItem.path))
            if (entries.isNotEmpty()) return entries
        }
        val ncxItem = opf.spineTocId?.let { opf.manifest[it] }
            ?: opf.manifest.values.firstOrNull { it.mediaType.equals("application/x-dtbncx+xml", ignoreCase = true) || it.path.endsWith(".ncx", ignoreCase = true) }
        if (ncxItem != null && entriesByPath.containsKey(ncxItem.path)) {
            val ncxXml = readBytes(ncxItem.path).toString(Charsets.UTF_8)
            return parseNcxToc(ncxXml, parentDir(ncxItem.path))
        }
        return emptyList()
    }

    private fun parseNavToc(html: String, baseDir: String): List<TocEntry> {
        var inTocNav = false
        var fallbackNav = false
        val tocList = ArrayList<TocEntry>()
        val fallbackList = ArrayList<TocEntry>()
        var navDepth = 0
        var olDepth = 0
        var currentHref: String? = null
        val linkText = StringBuilder()

        fun targetList(): MutableList<TocEntry>? = when {
            inTocNav -> tocList
            fallbackNav -> fallbackList
            else -> null
        }

        scanXml(html) { ev ->
            when (ev) {
                is XmlEv.Start -> when (ev.tag) {
                    "nav" -> {
                        navDepth++
                        val epubType = ev.attrs["type"].orEmpty()
                        if (epubType.split(Regex("\\s+")).any { it.equals("toc", ignoreCase = true) }) {
                            inTocNav = true
                        } else if (fallbackList.isEmpty()) {
                            fallbackNav = true
                        }
                    }
                    "ol", "ul" -> if (targetList() != null) olDepth++
                    "a" -> if (targetList() != null) {
                        currentHref = ev.attrs["href"]
                        linkText.setLength(0)
                    }
                }
                is XmlEv.Text -> if (currentHref != null) linkText.append(ev.text)
                is XmlEv.End -> when (ev.tag) {
                    "a" -> {
                        val list = targetList()
                        val href = currentHref
                        if (list != null && href != null) {
                            val resolved = resolveTarget(baseDir, href)
                            val title = EpubHtml.decodeEntities(linkText.toString()).replace(Regex("\\s+"), " ").trim()
                            if (resolved != null && title.isNotEmpty()) {
                                list += TocEntry(resolved.first, resolved.second, title, olDepth.coerceAtLeast(1))
                            }
                        }
                        currentHref = null
                    }
                    "ol", "ul" -> if (targetList() != null) olDepth = (olDepth - 1).coerceAtLeast(0)
                    "nav" -> {
                        navDepth = (navDepth - 1).coerceAtLeast(0)
                        if (navDepth == 0) {
                            inTocNav = false
                            fallbackNav = false
                            olDepth = 0
                        }
                    }
                }
            }
        }
        return if (tocList.isNotEmpty()) tocList else fallbackList
    }

    private fun parseNcxToc(xml: String, baseDir: String): List<TocEntry> {
        val out = ArrayList<TocEntry>()
        var navPointDepth = 0
        var inLabelText = false
        val labelBuf = StringBuilder()
        var pendingLabel = ""
        var pendingSrc: String? = null

        scanXml(xml) { ev ->
            when (ev) {
                is XmlEv.Start -> when (ev.tag) {
                    "navpoint" -> {
                        navPointDepth++
                        pendingLabel = ""
                        pendingSrc = null
                    }
                    "text" -> if (navPointDepth > 0) {
                        inLabelText = true
                        labelBuf.setLength(0)
                    }
                    "content" -> if (navPointDepth > 0 && pendingSrc == null) {
                        pendingSrc = ev.attrs["src"]
                    }
                }
                is XmlEv.Text -> if (inLabelText) labelBuf.append(ev.text)
                is XmlEv.End -> when (ev.tag) {
                    "text" -> if (inLabelText) {
                        pendingLabel = EpubHtml.decodeEntities(labelBuf.toString()).replace(Regex("\\s+"), " ").trim()
                        inLabelText = false
                    }
                    "content" -> {
                        val src = pendingSrc
                        if (src != null && pendingLabel.isNotEmpty()) {
                            val resolved = resolveTarget(baseDir, src)
                            if (resolved != null) {
                                out += TocEntry(resolved.first, resolved.second, pendingLabel, navPointDepth.coerceAtLeast(1))
                            }
                            pendingLabel = ""
                            pendingSrc = null
                        }
                    }
                    "navpoint" -> navPointDepth = (navPointDepth - 1).coerceAtLeast(0)
                }
            }
        }
        return out
    }

    companion object {
        private const val MAX_ENTRY_BYTES = 10L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 80L * 1024 * 1024

        private val ATTR_RE = Regex("""\b([a-zA-Z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

        private val ALLOWED_FONT_OBFUSCATION = setOf(
            "http://www.idpf.org/2008/embedding",
            "http://ns.adobe.com/pdf/enc#RC",
        )

        private fun isHtmlMediaType(mediaType: String, path: String): Boolean {
            val mt = mediaType.lowercase()
            if (mt.contains("html") || mt.contains("xml")) return !mt.contains("ncx")
            val ext = path.substringAfterLast('.', "").lowercase()
            return ext in setOf("xhtml", "html", "htm", "xml")
        }

        private fun firstHeadingTitle(mkText: String): String? =
            StyledText.blocks(mkText).firstOrNull()?.text?.trim()?.takeIf { it.isNotEmpty() }

        private fun fallbackTitle(idx: Int): String = "Section ${idx + 1}"

        fun idOf(title: String, displayName: String): String {
            val base = title.ifBlank { displayName.substringBeforeLast('.') }
                .lowercase()
                .replace(Regex("[^a-z0-9_-]+"), "_")
                .trim('_')
            return base.ifEmpty { "book" }.take(64)
        }

        private fun parentDir(path: String): String = if ('/' in path) path.substringBeforeLast('/') else ""

        private fun resolveTarget(baseDir: String, rawHref: String): Pair<String, String?>? {
            val hashIdx = rawHref.indexOf('#')
            val hrefPart = (if (hashIdx >= 0) rawHref.substring(0, hashIdx) else rawHref).substringBefore('?')
            val fragment = if (hashIdx >= 0) rawHref.substring(hashIdx + 1).takeIf { it.isNotEmpty() } else null
            val path = resolveRelative(baseDir, hrefPart) ?: return null
            return path to fragment
        }

        private fun resolveRelative(baseDir: String, href: String): String? {
            val clean = href.substringBefore('#').substringBefore('?')
            if (clean.contains("://") || clean.startsWith("mailto:", ignoreCase = true)) return null
            val decoded = runCatching { URLDecoder.decode(clean, "UTF-8") }.getOrDefault(clean)
            val combined = if (baseDir.isEmpty() || decoded.startsWith("/")) decoded else "$baseDir/$decoded"
            return normalizeZipPath(combined)
        }

        private fun normalizeZipPath(raw: String): String? {
            val parts = ArrayList<String>()
            for (seg in raw.replace('\\', '/').split('/')) {
                when {
                    seg.isEmpty() || seg == "." -> {}
                    seg == ".." -> {
                        if (parts.isEmpty()) return null
                        parts.removeAt(parts.lastIndex)
                    }
                    else -> parts += seg
                }
            }
            return parts.joinToString("/")
        }
    }
}
