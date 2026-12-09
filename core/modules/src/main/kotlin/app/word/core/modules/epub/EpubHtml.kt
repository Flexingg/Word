package app.word.core.modules.epub

import app.word.core.modules.BlockKind
import app.word.core.modules.MarkupBuilder
import app.word.core.modules.Mk

/**
 * Converts EPUB XHTML/HTML content into Word's internal [Mk] markup, handling both strict XHTML and lenient
 * HTML5 entities/void tags, and optionally splitting a single HTML document at requested `#fragment` IDs.
 */
object EpubHtml {
    private val SKIP_TAGS = setOf("head", "script", "style", "svg", "noscript", "template", "math")
    private val VOID_TAGS = setOf("br", "hr", "img", "meta", "link", "input", "source", "track", "wbr", "area", "base", "col", "embed", "param")
    private val HEADING_TAGS = setOf("h1", "h2")
    private val SUBHEADING_TAGS = setOf("h3", "h4", "h5", "h6")
    private val POETRY_TAGS = setOf("blockquote", "pre")
    private val BLOCK_TAGS = setOf(
        "h1", "h2", "h3", "h4", "h5", "h6", "p", "div", "section", "article", "aside",
        "blockquote", "pre", "li", "tr", "dt", "dd", "figcaption", "header", "footer",
    )

    private data class TagFrame(
        val tag: String,
        val isBlock: Boolean,
        val blockKind: BlockKind?,
        val styles: List<Char>,
        val listType: String? = null, // "ul" or "ol"
        var olCounter: Int = 0,
    )

    fun toMarkup(html: String): String = splitByFragments(html, emptySet()).firstOrNull()?.second.orEmpty()

    /**
     * Converts [html] to [Mk] markup, splitting whenever an element carries an `id` in [fragmentIds].
     * Returns ordered pairs `(fragmentIdOrNull, mkText)` keeping only non-blank segments.
     */
    fun splitByFragments(html: String, fragmentIds: Set<String>): List<Pair<String?, String>> {
        val clean = stripPrologAndComments(html)
        val segments = ArrayList<Pair<String?, String>>()
        var currentFrag: String? = null
        var mb = MarkupBuilder()

        fun flushSegment() {
            val built = mb.build()
            if (built.isNotBlank()) segments += currentFrag to built
            mb = MarkupBuilder()
        }

        val stack = ArrayList<TagFrame>()
        val activeStyles = HashSet<Char>()
        var skipDepth = 0

        fun syncStyle(c: Char, wantOn: Boolean) {
            val isOn = c in activeStyles
            if (wantOn != isOn) {
                mb.style(c)
                if (wantOn) activeStyles.add(c) else activeStyles.remove(c)
            }
        }

        fun closeTopFrame() {
            if (stack.isEmpty()) return
            val frame = stack.removeAt(stack.lastIndex)
            for (c in frame.styles) {
                val stillOpen = stack.any { c in it.styles }
                if (!stillOpen) syncStyle(c, false)
            }
            if (frame.isBlock) {
                val enclosingKind = stack.lastOrNull { it.blockKind != null }?.blockKind ?: BlockKind.PARAGRAPH
                mb.block(enclosingKind)
            }
        }

        fun currentBlockKind(): BlockKind = stack.lastOrNull { it.blockKind != null }?.blockKind ?: BlockKind.PARAGRAPH

        var i = 0
        val n = clean.length
        while (i < n) {
            val lt = clean.indexOf('<', i)
            if (lt < 0) {
                if (skipDepth == 0) emitText(clean.substring(i), mb, inPre = stack.any { it.tag == "pre" })
                break
            }
            if (lt > i && skipDepth == 0) {
                emitText(clean.substring(i, lt), mb, inPre = stack.any { it.tag == "pre" })
            }
            val gt = findTagEnd(clean, lt + 1)
            if (gt < 0) {
                if (skipDepth == 0) emitText(clean.substring(lt), mb, inPre = stack.any { it.tag == "pre" })
                break
            }
            val rawTag = clean.substring(lt + 1, gt).trim()
            i = gt + 1
            if (rawTag.isEmpty() || rawTag.startsWith("!") || rawTag.startsWith("?")) continue

            if (rawTag.startsWith("/")) {
                val closeName = rawTag.substring(1).trim().substringBefore(' ').substringAfter(':').lowercase()
                if (skipDepth > 0) {
                    if (closeName in SKIP_TAGS) skipDepth = (skipDepth - 1).coerceAtLeast(0)
                    continue
                }
                val matchIdx = stack.indexOfLast { it.tag == closeName }
                if (matchIdx >= 0) {
                    while (stack.size > matchIdx) closeTopFrame()
                }
                continue
            }

            val selfClosing = rawTag.endsWith("/")
            val tagBody = if (selfClosing) rawTag.dropLast(1).trimEnd() else rawTag
            val spaceIdx = tagBody.indexOfFirst { it.isWhitespace() }
            val fullTagName = (if (spaceIdx < 0) tagBody else tagBody.substring(0, spaceIdx)).lowercase()
            val tagName = fullTagName.substringAfter(':')
            val attrStr = if (spaceIdx < 0) "" else tagBody.substring(spaceIdx + 1)

            if (skipDepth > 0) {
                if (!selfClosing && tagName in SKIP_TAGS) skipDepth++
                continue
            }

            val idAttr = extractAttr(attrStr, "id")
            if (idAttr != null && idAttr in fragmentIds) {
                // Close styles momentarily before splitting so each fragment stays self-contained.
                val reopen = activeStyles.toList()
                for (c in reopen) mb.style(c)
                flushSegment()
                currentFrag = idAttr
                for (c in reopen) mb.style(c)
                mb.block(currentBlockKind())
            }

            if (tagName in SKIP_TAGS) {
                if (!selfClosing) skipDepth++
                continue
            }

            if (tagName == "br") {
                if (currentBlockKind() == BlockKind.POETRY) mb.block(BlockKind.POETRY) else mb.text(" ")
                continue
            }
            if (tagName == "hr") {
                mb.block(BlockKind.PARAGRAPH)
                continue
            }
            if (tagName in VOID_TAGS) continue

            val frameKind = when {
                tagName in HEADING_TAGS -> BlockKind.HEADING
                tagName in SUBHEADING_TAGS -> BlockKind.SUBHEADING
                tagName in POETRY_TAGS -> BlockKind.POETRY
                tagName in BLOCK_TAGS -> if (stack.any { it.tag in POETRY_TAGS }) BlockKind.POETRY else BlockKind.PARAGRAPH
                else -> null
            }
            val isBlock = frameKind != null
            if (frameKind != null) mb.block(frameKind)

            val styles = ArrayList<Char>(2)
            when (tagName) {
                "b", "strong" -> styles += Mk.BOLD
                "i", "em", "cite", "dfn", "var" -> styles += Mk.ITALIC
                "sup" -> styles += Mk.SUPER
            }
            val inlineCss = extractAttr(attrStr, "style")?.lowercase().orEmpty()
            if (inlineCss.contains("bold") && Mk.BOLD !in styles) styles += Mk.BOLD
            if (inlineCss.contains("italic") && Mk.ITALIC !in styles) styles += Mk.ITALIC
            if (inlineCss.contains("small-caps") && Mk.SMALL_CAPS !in styles) styles += Mk.SMALL_CAPS

            val listType = if (tagName == "ul" || tagName == "ol") tagName else null
            if (tagName == "li") {
                val listFrame = stack.lastOrNull { it.listType != null }
                if (listFrame?.listType == "ol") {
                    listFrame.olCounter++
                    mb.text("${listFrame.olCounter}. ")
                } else {
                    mb.text("\u2022 ")
                }
            }

            if (!selfClosing) {
                stack += TagFrame(tagName, isBlock, frameKind, styles, listType)
                for (c in styles) syncStyle(c, true)
            }
        }

        while (stack.isNotEmpty()) closeTopFrame()
        flushSegment()
        return segments
    }

    private fun emitText(raw: String, mb: MarkupBuilder, inPre: Boolean) {
        val decoded = decodeEntities(raw)
        if (!inPre) {
            mb.text(decoded)
            return
        }
        val lines = decoded.split('\n')
        lines.forEachIndexed { idx, line ->
            if (idx > 0) mb.block(BlockKind.POETRY)
            mb.text(line)
        }
    }

    private fun stripPrologAndComments(html: String): String {
        var s = html.removePrefix("\uFEFF")
        s = s.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        s = s.replace(Regex("<\\?xml.*?\\?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<!DOCTYPE.*?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        return s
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

    private val ATTR_RE = Regex("""\b([a-zA-Z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    private fun extractAttr(attrs: String, name: String): String? {
        if (attrs.isBlank()) return null
        for (m in ATTR_RE.findAll(attrs)) {
            if (m.groupValues[1].equals(name, ignoreCase = true)) {
                val raw = m.groupValues[2].ifEmpty { m.groupValues[3] }
                return decodeEntities(raw).trim()
            }
        }
        return null
    }

    private val ENTITY_RE = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]*);""")

    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return ENTITY_RE.replace(s) { m ->
            val body = m.groupValues[1]
            when {
                body.startsWith("#x", ignoreCase = true) -> {
                    val code = body.substring(2).toIntOrNull(16)
                    if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
                }
                body.startsWith("#") -> {
                    val code = body.substring(1).toIntOrNull()
                    if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
                }
                else -> NAMED_ENTITIES[body] ?: m.value
            }
        }
    }

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "ensp" to " ", "emsp" to " ", "thinsp" to " ", "shy" to "",
        "zwnj" to "", "zwj" to "", "lrm" to "", "rlm" to "",
        "ndash" to "\u2013", "mdash" to "\u2014", "minus" to "\u2212", "hellip" to "\u2026",
        "lsquo" to "\u2018", "rsquo" to "\u2019", "sbquo" to "\u201A",
        "ldquo" to "\u201C", "rdquo" to "\u201D", "bdquo" to "\u201E",
        "laquo" to "\u00AB", "raquo" to "\u00BB", "lsaquo" to "\u2039", "rsaquo" to "\u203A",
        "bull" to "\u2022", "middot" to "\u00B7", "sect" to "\u00A7", "para" to "\u00B6",
        "dagger" to "\u2020", "Dagger" to "\u2021", "copy" to "\u00A9", "reg" to "\u00AE",
        "trade" to "\u2122", "deg" to "\u00B0", "plusmn" to "\u00B1", "times" to "\u00D7",
        "divide" to "\u00F7", "frac12" to "\u00BD", "frac14" to "\u00BC", "frac34" to "\u00BE",
        "prime" to "\u2032", "Prime" to "\u2033", "permil" to "\u2030",
        "Agrave" to "\u00C0", "Aacute" to "\u00C1", "Acirc" to "\u00C2", "Atilde" to "\u00C3", "Auml" to "\u00C4", "Aring" to "\u00C5", "AElig" to "\u00C6",
        "Ccedil" to "\u00C7", "Egrave" to "\u00C8", "Eacute" to "\u00C9", "Ecirc" to "\u00CA", "Euml" to "\u00CB",
        "Igrave" to "\u00CC", "Iacute" to "\u00CD", "Icirc" to "\u00CE", "Iuml" to "\u00CF",
        "Ntilde" to "\u00D1", "Ograve" to "\u00D2", "Oacute" to "\u00D3", "Ocirc" to "\u00D4", "Otilde" to "\u00D5", "Ouml" to "\u00D6", "Oslash" to "\u00D8",
        "Ugrave" to "\u00D9", "Uacute" to "\u00DA", "Ucirc" to "\u00DB", "Uuml" to "\u00DC", "Yacute" to "\u00DD", "szlig" to "\u00DF",
        "agrave" to "\u00E0", "aacute" to "\u00E1", "acirc" to "\u00E2", "atilde" to "\u00E3", "auml" to "\u00E4", "aring" to "\u00E5", "aelig" to "\u00E6",
        "ccedil" to "\u00E7", "egrave" to "\u00E8", "eacute" to "\u00E9", "ecirc" to "\u00EA", "euml" to "\u00EB",
        "igrave" to "\u00EC", "iacute" to "\u00ED", "icirc" to "\u00EE", "iuml" to "\u00EF",
        "ntilde" to "\u00F1", "ograve" to "\u00F2", "oacute" to "\u00F3", "ocirc" to "\u00F4", "otilde" to "\u00F5", "ouml" to "\u00F6", "oslash" to "\u00F8",
        "ugrave" to "\u00F9", "uacute" to "\u00FA", "ucirc" to "\u00FB", "uuml" to "\u00FC", "yacute" to "\u00FD", "yuml" to "\u00FF",
        "oelig" to "\u0153", "OElig" to "\u0152", "euro" to "\u20AC", "pound" to "\u00A3",
    )
}
