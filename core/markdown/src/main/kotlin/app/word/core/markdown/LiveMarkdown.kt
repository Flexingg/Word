package app.word.core.markdown

import app.word.core.model.ReferenceParser

/**
 * Live Markdown for an editor: styles the raw text where it stands and hides the syntax markers on every line
 * the cursor is not on, so a note reads like the rendered page until you edit a line.
 *
 * Pure: [analyze] reports style [Run]s and the marker [Edit]s (all in offsets of the raw text), and [Projection]
 * applies a chosen set of edits and maps cursor offsets both ways. The editor decides which lines stay raw.
 */
object LiveMarkdown {
    enum class Style {
        Bold, Italic, Code, CodeBlock, Link, Ref,
        /** `[[Target]]` that matches no note yet (a topic), and an inline `#tag`. */
        Topic, Tag,
        Heading1, Heading2, Heading3, Heading4,
        Quote, QuoteBar, Marker, ListMarker, TaskDone, Rule,
    }

    /** [style] applies to raw offsets [start, end). */
    data class Run(val start: Int, val end: Int, val style: Style)

    /**
     * Replaces raw [start, end) with [replacement] (empty hides it) while its [line] is not being edited.
     * Edits never overlap and each lies within one line.
     */
    data class Edit(val start: Int, val end: Int, val replacement: String, val line: Int)

    class Analysis(val runs: List<Run>, val edits: List<Edit>)

    /**
     * [noteExists] (wiki links, off when null) says whether a `[[Target]]` page is a note; the ones that are not are
     * styled [Style.Topic], and inline `#tags` are styled [Style.Tag].
     */
    fun analyze(text: String, parser: ReferenceParser? = null, noteExists: ((String) -> Boolean)? = null): Analysis {
        val runs = ArrayList<Run>()
        val edits = ArrayList<Edit>()
        var offset = 0
        var inFence = false
        text.split('\n').forEachIndexed { index, raw ->
            val line = raw.trimEnd('\r')
            val at = offset
            offset += raw.length + 1
            if (line.trimStart().startsWith("```")) {
                if (line.isNotEmpty()) runs += Run(at, at + line.length, Style.Marker)
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) {
                if (line.isNotEmpty()) runs += Run(at, at + line.length, Style.CodeBlock)
                return@forEachIndexed
            }
            if (line.isBlank()) return@forEachIndexed
            lineMarkup(line, at, index, parser, noteExists, runs, edits)
        }
        edits.sortBy { it.start }
        return Analysis(runs, edits)
    }

    private fun lineMarkup(line: String, at: Int, index: Int, parser: ReferenceParser?, noteExists: ((String) -> Boolean)?, runs: MutableList<Run>, edits: MutableList<Edit>) {
        fun hide(from: Int, to: Int) {
            if (to <= from) return
            edits += Edit(at + from, at + to, "", index)
            runs += Run(at + from, at + to, Style.Marker)
        }
        fun swap(from: Int, to: Int, shown: String, style: Style) {
            edits += Edit(at + from, at + to, shown, index)
            runs += Run(at + from, at + to, style)
        }

        val quote = MarkdownDoc.QUOTE.matchEntire(line)
        if (quote != null) {
            val bar = line.indexOf('>')
            swap(bar, bar + 1, "▎", Style.QuoteBar)
            val content = quote.groups[1]!!.range.first.coerceAtLeast(bar + 1)
            runs += Run(at + content, at + line.length, Style.Quote)
            inline(line.substring(content), at + content, index, parser, noteExists, true, runs, edits)
            return
        }
        val heading = MarkdownDoc.HEADING.matchEntire(line)
        if (heading != null) {
            val level = heading.groupValues[1].length
            val prefix = Regex("^#{1,6}[ \\t]+").find(line)!!.value.length
            hide(0, prefix)
            val style = when (level) { 1 -> Style.Heading1; 2 -> Style.Heading2; 3 -> Style.Heading3; else -> Style.Heading4 }
            runs += Run(at + prefix, at + line.length, style)
            inline(line.substring(prefix), at + prefix, index, parser, noteExists, false, runs, edits)
            return
        }
        if (MarkdownDoc.RULE.matches(line) && !line.trimStart().startsWith("- ")) {
            runs += Run(at, at + line.length, Style.Rule)
            line.forEachIndexed { i, c -> if (!c.isWhitespace()) edits += Edit(at + i, at + i + 1, "─", index) }
            return
        }
        val task = MarkdownDoc.TASK.matchEntire(line)
        if (task != null) {
            val indent = task.groupValues[1].length
            val contentStart = task.groups[3]!!.range.first
            val checked = task.groupValues[2] != " "
            swap(indent, contentStart, if (checked) "☑ " else "☐ ", Style.ListMarker)
            if (checked) runs += Run(at + contentStart, at + line.length, Style.TaskDone)
            inline(line.substring(contentStart), at + contentStart, index, parser, noteExists, true, runs, edits)
            return
        }
        val bullet = MarkdownDoc.BULLET.matchEntire(line)
        if (bullet != null) {
            val marker = bullet.groups[1]!!.range.let { if (it.isEmpty()) 0 else it.last + 1 }
            swap(marker, marker + 1, "•", Style.ListMarker)
            val contentStart = bullet.groups[2]!!.range.first
            inline(line.substring(contentStart), at + contentStart, index, parser, noteExists, true, runs, edits)
            return
        }
        val numbered = MarkdownDoc.NUMBERED.matchEntire(line)
        if (numbered != null) {
            val numStart = numbered.groups[1]!!.range.let { if (it.isEmpty()) 0 else it.last + 1 }
            val contentStart = numbered.groups[3]!!.range.first
            runs += Run(at + numStart, at + contentStart, Style.ListMarker)
            inline(line.substring(contentStart), at + contentStart, index, parser, noteExists, true, runs, edits)
            return
        }
        inline(line, at, index, parser, noteExists, true, runs, edits)
    }

    /** Styles and marks up the inline syntax of [s], which starts at raw offset [base]. */
    private fun inline(s: String, base: Int, line: Int, parser: ReferenceParser?, noteExists: ((String) -> Boolean)?, tags: Boolean, runs: MutableList<Run>, edits: MutableList<Edit>) {
        fun hide(from: Int, to: Int) {
            if (to <= from) return
            edits += Edit(base + from, base + to, "", line)
            runs += Run(base + from, base + to, Style.Marker)
        }
        var last = 0
        fun plain(from: Int, to: Int) {
            if (to <= from) return
            if (parser != null) for ((range, _) in parser.findReferences(s.substring(from, to))) {
                runs += Run(base + from + range.first, base + from + range.last + 1, Style.Ref)
            }
            if (noteExists != null && tags) for (t in WikiSyntax.tagRanges(s.substring(from, to))) {
                // The start of a run after a marker (`**x**#tag`) is not a word boundary; the previous raw char decides.
                if (from > 0 && t.start == 0 && !s[from - 1].isWhitespace()) continue
                runs += Run(base + from + t.start, base + from + t.end, Style.Tag)
            }
        }
        for (m in MarkdownDoc.TOKEN.findAll(s)) {
            plain(last, m.range.first)
            val a = m.range.first
            val b = m.range.last + 1
            val g = m.groups
            when {
                g[1] != null -> {
                    val target = g[1]!!.range
                    val label = g[2]?.range
                    if (label != null) {
                        hide(a, label.first)
                        hide(b - 2, b)
                        runs += Run(base + label.first, base + label.last + 1, wikiStyle(s.substring(target), parser, noteExists))
                    } else {
                        hide(a, a + 2)
                        hide(b - 2, b)
                        runs += Run(base + target.first, base + target.last + 1, wikiStyle(s.substring(target), parser, noteExists))
                        val shown = s.substring(target)
                        if (parser?.parseWikilink(shown.trim()) != null) {
                            val hash = shown.indexOf('#')
                            if (hash >= 0) edits += Edit(base + target.first + hash, base + target.first + hash + 1, ":", line)
                        }
                    }
                }
                g[3] != null -> {
                    val label = g[3]!!.range
                    hide(a, label.first)
                    hide(label.last + 1, b)
                    runs += Run(base + label.first, base + label.last + 1, Style.Link)
                }
                g[5] != null -> {
                    val code = g[5]!!.range
                    hide(a, code.first)
                    hide(code.last + 1, b)
                    runs += Run(base + code.first, base + code.last + 1, Style.Code)
                }
                else -> {
                    val bold = g[6] != null || g[7] != null
                    val inner = (g[6] ?: g[7] ?: g[8] ?: g[9])!!.range
                    hide(a, inner.first)
                    hide(inner.last + 1, b)
                    runs += Run(base + inner.first, base + inner.last + 1, if (bold) Style.Bold else Style.Italic)
                    inline(s.substring(inner), base + inner.first, line, parser, noteExists, tags, runs, edits)
                }
            }
            last = b
        }
        plain(last, s.length)
    }

    /** Link style of a `[[target]]`: verses and existing notes read as links, a target nobody has written yet as a topic. */
    private fun wikiStyle(target: String, parser: ReferenceParser?, noteExists: ((String) -> Boolean)?): Style {
        if (noteExists == null) return Style.Link
        val page = target.trim().substringBefore('#').trim()
        if (page.isEmpty() || (parser != null && WikiSyntax.verseRef(parser, target) != null)) return Style.Link
        return if (noteExists(page)) Style.Link else Style.Topic
    }

    /**
     * [original] with [edits] applied (they must be sorted and non-overlapping), plus cursor-offset mapping both
     * ways. Offsets inside a replaced span snap to its edges; a visible character always maps back to itself.
     */
    class Projection(val original: String, private val edits: List<Edit>) {
        val text: String = buildString {
            var at = 0
            for (e in edits) {
                append(original, at, e.start)
                append(e.replacement)
                at = e.end
            }
            append(original, at, original.length)
        }

        fun toTransformed(offset: Int): Int {
            var delta = 0
            for (e in edits) {
                if (offset <= e.start) break
                if (offset >= e.end) { delta += e.replacement.length - (e.end - e.start); continue }
                return e.start + delta + minOf(offset - e.start, e.replacement.length)
            }
            return (offset + delta).coerceIn(0, text.length)
        }

        fun toOriginal(offset: Int): Int {
            var delta = 0
            for (e in edits) {
                val start = e.start + delta
                val end = start + e.replacement.length
                // A position at a hidden span's edge belongs after it, so the character there maps to itself.
                if (offset < start) break
                if (offset >= end) { delta += e.replacement.length - (e.end - e.start); continue }
                return e.start + minOf(offset - start, e.end - e.start)
            }
            return (offset - delta).coerceIn(0, original.length)
        }
    }
}
