package app.word.feature.reader

/** Inline piece of a lexicon definition. */
sealed interface Inline {
    data class Text(val text: String) : Inline
    data class Italic(val text: String) : Inline
    data class Bold(val text: String) : Inline
    /** `[[G906]]` link to another lexicon entry. */
    data class StrongsLink(val code: String) : Inline
}

sealed interface MdBlock {
    val inlines: List<Inline>
    data class Paragraph(override val inlines: List<Inline>) : MdBlock
    data class Bullet(override val inlines: List<Inline>) : MdBlock
}

/** Minimal Markdown subset used by the lexicon: paragraphs, "- " bullets, *italic*, **bold**, [[G906]] links. */
object Markdown {
    fun parse(md: String): List<MdBlock> {
        val blocks = ArrayList<MdBlock>()
        val para = StringBuilder()
        fun flushPara() {
            if (para.isNotBlank()) blocks += MdBlock.Paragraph(inline(para.toString().trim()))
            para.clear()
        }
        for (raw in md.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> flushPara()
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                    flushPara()
                    blocks += MdBlock.Bullet(inline(line.substring(2).trim()))
                }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(line) }
            }
        }
        flushPara()
        return blocks
    }

    private val TOKEN = Regex("""\[\[([HG]\d+[a-z]?)]]|\*\*(.+?)\*\*|(?<![\w*])[*_](?=\S)(.+?)(?<=\S)[*_](?![\w*])""")

    fun inline(s: String): List<Inline> {
        val out = ArrayList<Inline>()
        var last = 0
        for (m in TOKEN.findAll(s)) {
            if (m.range.first > last) out += Inline.Text(s.substring(last, m.range.first))
            when {
                m.groups[1] != null -> out += Inline.StrongsLink(m.groupValues[1])
                m.groups[2] != null -> out += Inline.Bold(m.groupValues[2])
                else -> out += Inline.Italic(m.groupValues[3])
            }
            last = m.range.last + 1
        }
        if (last < s.length) out += Inline.Text(s.substring(last))
        return out
    }
}
