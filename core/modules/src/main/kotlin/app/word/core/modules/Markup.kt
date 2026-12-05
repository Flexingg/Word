package app.word.core.modules

/**
 * The text markup module entries are stored in: plain text where single private-use characters carry the little
 * styling a Bible reader needs. Style markers toggle (the same character opens and closes a run); a block is a
 * line, optionally starting with a kind marker. Anything else from a source is stripped by [MarkupBuilder], so a
 * module can never inject markup of its own.
 */
object Mk {
    const val BOLD = ''
    const val ITALIC = ''
    const val SMALL_CAPS = ''
    const val SUPER = ''

    /** First character of a heading line. */
    const val HEADING = ''
    const val SUBHEADING = ''

    /** First character of an indented (poetry) line. */
    const val POETRY = ''

    private const val FIRST = ''
    private const val LAST = ''

    fun isMarker(c: Char) = c in FIRST..LAST
}

enum class Style { BOLD, ITALIC, SMALL_CAPS, SUPER }

enum class BlockKind { PARAGRAPH, HEADING, SUBHEADING, POETRY }

data class StyleSpan(val start: Int, val end: Int, val style: Style)

/** A paragraph of [text] with the styled runs in it. */
data class Block(val kind: BlockKind, val text: String, val spans: List<StyleSpan>)

object StyledText {
    private val styleOf = mapOf(
        Mk.BOLD to Style.BOLD, Mk.ITALIC to Style.ITALIC, Mk.SMALL_CAPS to Style.SMALL_CAPS, Mk.SUPER to Style.SUPER,
    )

    fun blocks(raw: String): List<Block> = raw.split('\n').mapNotNull { line ->
        var kind = BlockKind.PARAGRAPH
        var rest = line
        when (line.firstOrNull()) {
            Mk.HEADING -> { kind = BlockKind.HEADING; rest = line.substring(1) }
            Mk.SUBHEADING -> { kind = BlockKind.SUBHEADING; rest = line.substring(1) }
            Mk.POETRY -> { kind = BlockKind.POETRY; rest = line.substring(1) }
        }
        val text = StringBuilder()
        val spans = ArrayList<StyleSpan>()
        val openAt = HashMap<Style, Int>()
        for (c in rest) {
            val style = styleOf[c]
            when {
                style == null -> if (!Mk.isMarker(c)) text.append(c)
                openAt.containsKey(style) -> {
                    val from = openAt.remove(style)!!
                    if (text.length > from) spans += StyleSpan(from, text.length, style)
                }
                else -> openAt[style] = text.length
            }
        }
        openAt.forEach { (style, from) -> if (text.length > from) spans += StyleSpan(from, text.length, style) }
        if (text.isBlank()) null else Block(kind, text.toString(), spans)
    }

    /** The text without any styling, blocks separated by a space. */
    fun plain(raw: String): String = blocks(raw).joinToString(" ") { it.text }

    /** Strips every marker from [s] (for text that did not come from [MarkupBuilder]). */
    fun strip(s: String): String = s.filterNot(Mk::isMarker)
}

/**
 * Builds marked-up text. Whitespace is collapsed, empty blocks dropped, and styles that cover no text leave no
 * markers behind. Call [text] / [style] / [block] while walking a source, then [build].
 */
class MarkupBuilder {
    private val out = StringBuilder()
    private val wanted = HashSet<Char>()
    private val emitted = HashSet<Char>()
    private var prefix: Char? = null
    private var blockHasText = false
    private var pendingSpace = false

    /** Appends [s] with its whitespace collapsed to single spaces; markers inside [s] are dropped. */
    fun text(s: String) {
        for (c in s) {
            when {
                Mk.isMarker(c) -> {}
                c.isWhitespace() || c == ' ' -> if (blockHasText) pendingSpace = true
                else -> {
                    if (!blockHasText) startText()
                    closeStyles()
                    if (pendingSpace) { out.append(' '); pendingSpace = false }
                    openStyles()
                    out.append(c)
                }
            }
        }
    }

    /** Opens or closes a style run (toggles). */
    fun style(marker: Char) {
        if (!wanted.remove(marker)) wanted += marker
    }

    fun style(marker: Char, run: () -> Unit) {
        style(marker)
        run()
        style(marker)
    }

    /** Ends the current block (if it has text) and starts the next one of [kind]. */
    fun block(kind: BlockKind = BlockKind.PARAGRAPH) {
        endBlock()
        prefix = when (kind) {
            BlockKind.PARAGRAPH -> null
            BlockKind.HEADING -> Mk.HEADING
            BlockKind.SUBHEADING -> Mk.SUBHEADING
            BlockKind.POETRY -> Mk.POETRY
        }
    }

    /** True once any text has been appended. */
    val isEmpty: Boolean get() = out.isEmpty() && !blockHasText

    private fun startText() {
        prefix?.let { out.append(it) }
        blockHasText = true
        pendingSpace = false
    }

    /** Closes runs that ended, before any space between words, so a space never ends up inside a style. */
    private fun closeStyles() {
        for (m in emitted.toList()) if (m !in wanted) { out.append(m); emitted.remove(m) }
    }

    private fun openStyles() {
        for (m in wanted) if (emitted.add(m)) out.append(m)
    }

    private fun endBlock() {
        if (!blockHasText) { pendingSpace = false; return }
        for (m in emitted) out.append(m)
        emitted.clear()
        out.append('\n')
        blockHasText = false
        pendingSpace = false
        prefix = null
    }

    fun build(): String {
        endBlock()
        return out.toString().trimEnd('\n')
    }
}
