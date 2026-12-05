package app.word.core.modules

/**
 * Turns the tag soup of Bible sources (OSIS, ThML, GBF, a little HTML) into [Mk] markup. It is a lenient scanner,
 * not an XML parser: SWORD stores fragments (a verse is rarely well-formed on its own), so unknown tags are dropped
 * and their content kept, and unbalanced tags do no harm. Notes (footnotes, variant readings) are left out.
 */
class MarkupConverter(private val format: Format) {
    enum class Format { OSIS, THML, GBF, PLAIN;
        companion object {
            fun of(sourceType: String): Format = when (sourceType.uppercase()) {
                "OSIS" -> OSIS
                "THML" -> THML
                "GBF" -> GBF
                else -> PLAIN
            }
        }
    }

    fun convert(raw: String): String {
        val b = MarkupBuilder()
        var skip: Skip? = null
        var i = 0
        val n = raw.length
        while (i < n) {
            val c = raw[i]
            if (c == '<') {
                val end = findTagEnd(raw, i)
                if (end > 0) {
                    val tag = Tag.parse(raw.substring(i + 1, end), format == Format.GBF)
                    i = end + 1
                    val active = skip
                    if (active != null) {
                        if (active.ends(tag)) skip = null
                        continue
                    }
                    if (apply(tag, b) && !tag.selfClosing) skip = Skip(tag, format == Format.GBF)
                    continue
                }
            }
            if (skip != null) { i++; continue }
            if (c == '&') {
                val semi = raw.indexOf(';', i)
                if (semi in i + 2..i + 10) {
                    val decoded = Entities.decode(raw.substring(i + 1, semi))
                    if (decoded != null) { b.text(decoded); i = semi + 1; continue }
                }
            }
            // Copy the plain run up to the next tag or entity in one go.
            var j = i + 1
            while (j < n && raw[j] != '<' && raw[j] != '&') j++
            b.text(raw.substring(i, j))
            i = j
        }
        return b.build()
    }

    /**
     * Applies one element event of an XML parser (OSIS, ThML) to [b]: [name] opened or, when [closing], ended, with
     * its [attrs]. Returns true when the element's content is to be skipped (a note, say) until it ends.
     */
    fun applyElement(name: String, closing: Boolean, attrs: Map<String, String>, b: MarkupBuilder): Boolean =
        applyMarkup(Tag(name, closing, false, attrs), b)

    /** Index of the `>` closing the tag that starts at [from], honouring quoted attribute values; -1 if none. */
    private fun findTagEnd(s: String, from: Int): Int {
        var quote = NO_QUOTE
        var i = from + 1
        if (i >= s.length || !(s[i].isLetter() || s[i] == '/' || s[i] == '!' || s[i] == '?')) return -1
        while (i < s.length) {
            val c = s[i]
            when {
                quote != NO_QUOTE -> if (c == quote) quote = NO_QUOTE
                c == '"' || c == '\'' -> quote = c
                c == '>' -> return i
            }
            i++
        }
        return -1
    }

    /** Applies [tag] to [b]; returns true when the content that follows (up to the matching end) is to be skipped. */
    private fun apply(tag: Tag, b: MarkupBuilder): Boolean =
        if (format == Format.GBF) applyGbf(tag, b) else applyMarkup(tag, b)

    private fun applyMarkup(tag: Tag, b: MarkupBuilder): Boolean {
        if (tag.closing && tag.name in NOTE_TAGS) return false
        when (val name = tag.name) {
            in NOTE_TAGS -> return true
            "p", "lg", "br", "lb", "list", "ul", "ol", "tr", "blockquote" -> b.block()
            "div" -> if (!tag.isMilestone() || tag.attr("type") in PARAGRAPH_TYPES) b.block()
            "l" -> b.block(if (tag.closing) BlockKind.PARAGRAPH else BlockKind.POETRY)
            "li", "item" -> b.block()
            "title", "h1", "h2", "h3", "h4", "h5", "h6" -> {
                if (name == "title" && !tag.closing && tag.attr("type") in RUNNING_TITLES) return true
                b.block(
                    when {
                        tag.closing -> BlockKind.PARAGRAPH
                        name == "h4" || name == "h5" || name == "h6" -> BlockKind.SUBHEADING
                        else -> BlockKind.HEADING
                    },
                )
            }
            "b", "strong" -> b.style(Mk.BOLD)
            "i", "em", "emph", "foreign", "cite" -> b.style(Mk.ITALIC)
            "transchange" -> if (format == Format.OSIS) b.style(Mk.ITALIC)
            "sc", "divinename" -> b.style(Mk.SMALL_CAPS)
            "sup" -> b.style(Mk.SUPER)
            "hi" -> when (tag.attr("type")?.lowercase()) {
                "bold" -> b.style(Mk.BOLD)
                "italic", "emphasis" -> b.style(Mk.ITALIC)
                "small-caps" -> b.style(Mk.SMALL_CAPS)
                "super" -> b.style(Mk.SUPER)
            }
        }
        return false
    }

    /** GBF: two-letter tags, an upper case one opens and the matching lower case one closes. */
    private fun applyGbf(tag: Tag, b: MarkupBuilder): Boolean {
        when (tag.rawName) {
            "FI", "Fi" -> b.style(Mk.ITALIC)
            "FB", "Fb" -> b.style(Mk.BOLD)
            "FS", "Fs" -> b.style(Mk.SUPER)
            "CM", "CL", "PP", "PI", "BA", "BB" -> b.block()
            "TS", "TS1", "TS2", "TS3" -> b.block(BlockKind.HEADING)
            "Ts" -> b.block()
            "RF", "RX" -> return true // footnotes and cross references, up to <Rf> / <Rx>
        }
        return false
    }

    /** What to skip: from a start [tag] to its end (a matching close for markup, the lower case twin for GBF). */
    private class Skip(start: Tag, private val gbf: Boolean) {
        private val rawName = start.rawName
        private val name = start.name
        private var depth = 1

        fun ends(tag: Tag): Boolean {
            if (gbf) return tag.rawName == rawName.take(1) + rawName.drop(1).lowercase()
            if (tag.name != name) return false
            if (!tag.closing) { if (!tag.selfClosing) depth++; return false }
            return --depth == 0
        }
    }

    private class Tag(val rawName: String, val closing: Boolean, val selfClosing: Boolean, private val attrs: Map<String, String>) {
        val name: String get() = rawName.lowercase()
        fun attr(key: String): String? = attrs[key]
        /** OSIS milestone-style `<div sID=.../>` or `<div eID=.../>` marks a boundary, not a block. */
        fun isMilestone(): Boolean = selfClosing || attrs.containsKey("eID") || attrs.containsKey("sID")

        companion object {
            private val ATTR = Regex("""([A-Za-z_:][-\w:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

            fun parse(body: String, caseSensitive: Boolean): Tag {
                var s = body.trim()
                val closing = s.startsWith("/")
                if (closing) s = s.substring(1).trim()
                val selfClosing = s.endsWith("/")
                if (selfClosing) s = s.dropLast(1).trim()
                val nameEnd = s.indexOfFirst { it.isWhitespace() }.let { if (it < 0) s.length else it }
                val raw = s.substring(0, nameEnd)
                val attrs = if (nameEnd < s.length) {
                    ATTR.findAll(s.substring(nameEnd)).associate { m ->
                        val key = if (caseSensitive) m.groupValues[1] else m.groupValues[1].let { k -> if (k == "sID" || k == "eID") k else k.lowercase() }
                        key to Entities.decodeAll(m.groupValues[2].ifEmpty { m.groupValues[3] })
                    }
                } else emptyMap()
                return Tag(raw, closing, selfClosing, attrs)
            }
        }
    }

    private companion object {
        const val NO_QUOTE = '\u0000'
        val NOTE_TAGS = setOf("note", "rdg", "figure", "head", "script", "style", "header")
        val PARAGRAPH_TYPES = setOf("x-p", "paragraph")

        /** OSIS title types that repeat the book name and add nothing inside an entry. */
        val RUNNING_TITLES = setOf("x-ms", "runningHead")
    }
}

object Entities {
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“",
        "rdquo" to "”", "hellip" to "…", "eacute" to "é", "egrave" to "è", "agrave" to "à",
        "aacute" to "á", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "ouml" to "ö",
        "uuml" to "ü", "auml" to "ä", "ccedil" to "ç", "ntilde" to "ñ", "para" to "¶",
        "sect" to "§", "middot" to "·", "deg" to "°", "frac12" to "½", "thinsp" to " ",
    )

    /** The text an entity body (the part between `&` and `;`) stands for, or null when unknown. */
    fun decode(body: String): String? {
        if (body.startsWith("#")) {
            val hex = body.startsWith("#x") || body.startsWith("#X")
            val code = if (hex) body.substring(2).toIntOrNull(16) else body.substring(1).toIntOrNull()
            return code?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) }
        }
        return named[body]
    }

    fun decodeAll(s: String): String {
        if ('&' !in s) return s
        return Regex("&([#\\w]+);").replace(s) { m -> decode(m.groupValues[1]) ?: m.value }
    }
}
