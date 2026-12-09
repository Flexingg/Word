package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser

/** Inline piece of a note. */
sealed interface MdSpan {
    data class Text(val text: String, val bold: Boolean = false, val italic: Boolean = false) : MdSpan
    data class Code(val text: String) : MdSpan
    data class Link(val label: String, val url: String) : MdSpan

    /** `[[John 3#16]]` or `[[book:id/0:3]]`; [ref] / [bookRef] is non-null when resolved. */
    data class Wiki(
        val target: String,
        val label: String,
        val ref: BibleRef?,
        val bookRef: WikiSyntax.BookWikiRef? = null,
    ) : MdSpan

    /** A reference found in plain text, e.g. "John 3:16". */
    data class Ref(val text: String, val ref: BibleRef, val bold: Boolean = false, val italic: Boolean = false) : MdSpan
}

sealed interface MdBlock {
    data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
    data class Paragraph(val spans: List<MdSpan>) : MdBlock
    data class Bullet(val depth: Int, val spans: List<MdSpan>) : MdBlock
    data class Numbered(val number: Int, val depth: Int, val spans: List<MdSpan>) : MdBlock

    /** Checklist item; [line] is the 0-based source line so the UI can toggle it. */
    data class Task(val checked: Boolean, val depth: Int, val spans: List<MdSpan>, val line: Int) : MdBlock
    data class Quote(val spans: List<MdSpan>) : MdBlock
    data class Code(val text: String) : MdBlock
    data object Rule : MdBlock
}

/**
 * Markdown subset for notes: headings, **bold**, *italic*, `code`, bullet / numbered / task lists,
 * quotes, fenced code, rules, `[text](url)` links and `[[wikilinks]]`. With a [ReferenceParser], wikilinks to
 * scripture and plain references ("John 3:16") become [MdSpan.Wiki] / [MdSpan.Ref] with a resolved [BibleRef].
 */
object MarkdownDoc {
    internal val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    internal val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    internal val TASK = Regex("^(\\s*)[-*+]\\s+\\[([ xX])]\\s+(.*)$")
    internal val BULLET = Regex("^(\\s*)[-*+•]\\s+(.*)$")
    internal val NUMBERED = Regex("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$")
    internal val QUOTE = Regex("^\\s{0,3}>\\s?(.*)$")

    fun parse(md: String, parser: ReferenceParser? = null): List<MdBlock> {
        val blocks = ArrayList<MdBlock>()
        val para = StringBuilder()
        val quote = StringBuilder()
        fun flushPara() {
            if (para.isNotBlank()) blocks += MdBlock.Paragraph(spans(para.toString().trim(), parser))
            para.clear()
        }
        fun flushQuote() {
            if (quote.isNotBlank()) blocks += MdBlock.Quote(spans(quote.toString().trim(), parser))
            quote.clear()
        }
        var inFence = false
        val fence = StringBuilder()
        md.replace("\r\n", "\n").lines().forEachIndexed { index, raw ->
            if (raw.trimStart().startsWith("```")) {
                if (inFence) { blocks += MdBlock.Code(fence.toString().trimEnd('\n')); fence.clear() }
                else { flushPara(); flushQuote() }
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) { fence.append(raw).append('\n'); return@forEachIndexed }
            val line = raw.trimEnd()
            val quoteM = QUOTE.matchEntire(line)
            if (quoteM == null) flushQuote()
            when {
                line.isBlank() -> flushPara()
                quoteM != null -> {
                    flushPara()
                    if (quote.isNotEmpty()) quote.append(' ')
                    quote.append(quoteM.groupValues[1])
                }
                HEADING.matches(line) -> {
                    flushPara()
                    val m = HEADING.matchEntire(line)!!
                    blocks += MdBlock.Heading(m.groupValues[1].length, spans(m.groupValues[2], parser))
                }
                RULE.matches(line) && !line.trimStart().startsWith("- ") -> { flushPara(); blocks += MdBlock.Rule }
                TASK.matches(line) -> {
                    flushPara()
                    val m = TASK.matchEntire(line)!!
                    blocks += MdBlock.Task(m.groupValues[2] != " ", depth(m.groupValues[1]), spans(m.groupValues[3], parser), index)
                }
                BULLET.matches(line) -> {
                    flushPara()
                    val m = BULLET.matchEntire(line)!!
                    blocks += MdBlock.Bullet(depth(m.groupValues[1]), spans(m.groupValues[2], parser))
                }
                NUMBERED.matches(line) -> {
                    flushPara()
                    val m = NUMBERED.matchEntire(line)!!
                    blocks += MdBlock.Numbered(m.groupValues[2].toInt(), depth(m.groupValues[1]), spans(m.groupValues[3], parser))
                }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(line.trim()) }
            }
        }
        if (inFence && fence.isNotEmpty()) blocks += MdBlock.Code(fence.toString().trimEnd('\n'))
        flushPara()
        flushQuote()
        return blocks
    }

    private fun depth(indent: String) = indent.replace("\t", "    ").length / 2

    internal val TOKEN = Regex(
        "\\[\\[([^\\]|\\n]+)(?:\\|([^\\]\\n]+))?]]" + // 1 target, 2 label
            "|\\[([^\\]\\n]+)]\\(([^)\\s]+)\\)" + // 3 label, 4 url
            "|`([^`\\n]+)`" + // 5 code
            "|\\*\\*(.+?)\\*\\*|__(.+?)__" + // 6, 7 bold
            "|(?<![\\w*])\\*(?=\\S)(.+?)(?<=\\S)\\*(?![\\w*])" + // 8 italic
            "|(?<![\\w_])_(?=\\S)(.+?)(?<=\\S)_(?![\\w_])", // 9 italic
    )

    fun spans(s: String, parser: ReferenceParser? = null): List<MdSpan> {
        val out = ArrayList<MdSpan>()
        inline(s, false, false, parser, out)
        return out
    }

    private fun inline(s: String, bold: Boolean, italic: Boolean, parser: ReferenceParser?, out: MutableList<MdSpan>) {
        var last = 0
        for (m in TOKEN.findAll(s)) {
            if (m.range.first > last) plain(s.substring(last, m.range.first), bold, italic, parser, out)
            val g = m.groups
            when {
                g[1] != null -> {
                    val target = m.groupValues[1].trim()
                    val label = m.groupValues[2].ifEmpty { target }
                    val bookRef = WikiSyntax.parseBookTarget(target)
                    val bibleRef = if (bookRef == null) parser?.parseWikilink(target) else null
                    out += MdSpan.Wiki(target, label, bibleRef, bookRef)
                }
                g[3] != null -> out += MdSpan.Link(m.groupValues[3], m.groupValues[4])
                g[5] != null -> out += MdSpan.Code(m.groupValues[5])
                g[6] != null -> inline(m.groupValues[6], true, italic, parser, out)
                g[7] != null -> inline(m.groupValues[7], true, italic, parser, out)
                g[8] != null -> inline(m.groupValues[8], bold, true, parser, out)
                else -> inline(m.groupValues[9], bold, true, parser, out)
            }
            last = m.range.last + 1
        }
        if (last < s.length) plain(s.substring(last), bold, italic, parser, out)
    }

    private fun plain(text: String, bold: Boolean, italic: Boolean, parser: ReferenceParser?, out: MutableList<MdSpan>) {
        if (text.isEmpty()) return
        if (parser == null) { out += MdSpan.Text(text, bold, italic); return }
        var last = 0
        for ((range, ref) in parser.findReferences(text)) {
            if (range.first > last) out += MdSpan.Text(text.substring(last, range.first), bold, italic)
            out += MdSpan.Ref(text.substring(range), ref, bold, italic)
            last = range.last + 1
        }
        if (last < text.length) out += MdSpan.Text(text.substring(last), bold, italic)
    }

    /** Plain text of [spans] (markers dropped), used for list previews. */
    fun plainText(spans: List<MdSpan>): String = spans.joinToString("") {
        when (it) {
            is MdSpan.Text -> it.text
            is MdSpan.Code -> it.text
            is MdSpan.Link -> it.label
            is MdSpan.Wiki -> it.label
            is MdSpan.Ref -> it.text
        }
    }

    /** Markdown stripped to prose, blocks separated by a space; at most [max] characters. */
    fun preview(md: String, max: Int = 200): String {
        val sb = StringBuilder()
        for (b in parse(md)) {
            val t = when (b) {
                is MdBlock.Heading -> plainText(b.spans)
                is MdBlock.Paragraph -> plainText(b.spans)
                is MdBlock.Bullet -> "• " + plainText(b.spans)
                is MdBlock.Numbered -> "${b.number}. " + plainText(b.spans)
                is MdBlock.Task -> (if (b.checked) "☑ " else "☐ ") + plainText(b.spans)
                is MdBlock.Quote -> plainText(b.spans)
                is MdBlock.Code -> b.text.replace('\n', ' ')
                MdBlock.Rule -> ""
            }
            if (t.isBlank()) continue
            if (sb.isNotEmpty()) sb.append("  ")
            sb.append(t.trim())
            if (sb.length >= max) break
        }
        return if (sb.length > max) sb.substring(0, max).trimEnd() + "…" else sb.toString()
    }

    /** Flips the `[ ]` / `[x]` marker on source line [line]; returns [md] unchanged if it is not a task line. */
    fun toggleTask(md: String, line: Int): String {
        val lines = md.split("\n").toMutableList()
        val l = lines.getOrNull(line) ?: return md
        val m = Regex("^(\\s*[-*+]\\s+\\[)([ xX])(].*)$").matchEntire(l) ?: return md
        lines[line] = m.groupValues[1] + (if (m.groupValues[2] == " ") "x" else " ") + m.groupValues[3]
        return lines.joinToString("\n")
    }
}
