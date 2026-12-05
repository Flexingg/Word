package app.word.core.modules.markdown

import app.word.core.modules.BlockKind
import app.word.core.modules.ImportException
import app.word.core.modules.ImportSource
import app.word.core.modules.MarkupBuilder
import app.word.core.modules.Mk
import app.word.core.modules.ModuleImporter
import app.word.core.modules.ModuleMeta
import app.word.core.modules.ModuleSink
import app.word.core.modules.ModuleType
import app.word.core.modules.Progress

/**
 * A Markdown or plain text document as a book: every heading (`#` to `######`) starts a section, and the headings
 * make the table of contents. Supported inline: `**bold**`, `*italic*` / `_italic_`, links (shown as their text),
 * lists and block quotes. A document without headings is one section titled like the file.
 */
class MarkdownImporter : ModuleImporter {
    override fun accepts(source: ImportSource): Boolean = source.extension in setOf("md", "markdown", "txt")

    override fun import(source: ImportSource, sink: ModuleSink, progress: Progress) {
        val text = source.file.readText(Charsets.UTF_8).removePrefix("﻿")
        if (text.isBlank()) throw ImportException("This file is empty.")
        val title = source.displayName.substringBeforeLast('.')
        val sections = split(text, title)
        // A document with a single top level heading is named by it, otherwise by its file.
        val topLevel = sections.filter { it.level == 1 }
        val docTitle = if (text.trimStart().startsWith("#") && topLevel.size == 1) topLevel[0].title else title
        sink.begin(
            ModuleMeta(
                id = title.lowercase().replace(Regex("[^a-z0-9_-]"), "_"),
                name = docTitle,
                type = ModuleType.BOOK,
                about = "Imported from ${source.displayName}. No license text came with this file; check the source for its terms.",
                format = "markdown",
            ),
        )
        sections.forEachIndexed { i, s ->
            sink.section(s.level, s.title, s.body)
            progress.report((i + 1f) / sections.size)
        }
    }

    class Section(val index: Int, val level: Int, val title: String, val body: String)

    companion object {
        private val HEADING = Regex("^(#{1,6})\\s+(.+?)\\s*#*\\s*$")

        /** Splits [text] at headings; text before the first one becomes a section titled [fallbackTitle]. */
        fun split(text: String, fallbackTitle: String): List<Section> {
            val out = ArrayList<Section>()
            var level = 1
            var title = fallbackTitle
            var body = StringBuilder()
            var inFence = false
            var started = false
            fun close() {
                val rendered = render(body.toString())
                // The lead-in before the first heading only counts when it has text.
                if (started || rendered.isNotBlank()) out += Section(out.size, level, if (started) plainTitle(title) else title, rendered)
                body = StringBuilder()
            }
            for (line in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
                if (line.trimStart().startsWith("```")) inFence = !inFence
                val m = if (inFence) null else HEADING.matchEntire(line.trimEnd())
                if (m != null) {
                    close()
                    level = m.groupValues[1].length
                    title = m.groupValues[2]
                    started = true
                } else {
                    body.append(line).append('\n')
                }
            }
            close()
            return out
        }

        private fun plainTitle(raw: String) = Regex("[*_`]").replace(raw, "").replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1").trim()

        private val BULLET = Regex("^([-*+]|\\d+[.)])\\s+(.*)$")
        private val RULE = Regex("^([-*_]\\s*){3,}$")

        /** Markdown body to [Mk] markup: blank lines separate paragraphs, quotes are indented. */
        fun render(md: String): String {
            val b = MarkupBuilder()
            var inParagraph = false
            var inQuote = false
            for (raw in md.split('\n')) {
                val line = raw.trim()
                val bullet = BULLET.find(line)
                when {
                    line.isEmpty() || line.startsWith("```") || RULE.matches(line) -> { b.block(); inParagraph = false; inQuote = false }
                    bullet != null -> {
                        b.block()
                        inParagraph = false
                        inQuote = false
                        val mark = bullet.groupValues[1]
                        b.text(if (mark.first().isDigit()) "$mark " else "\u2022 ")
                        inline(bullet.groupValues[2], b)
                    }
                    line.startsWith(">") -> {
                        if (!inQuote) b.block(BlockKind.POETRY)
                        inQuote = true
                        inParagraph = false
                        b.text(" ")
                        inline(line.trimStart('>', ' '), b)
                    }
                    else -> {
                        if (!inParagraph) b.block()
                        inParagraph = true
                        inQuote = false
                        b.text(" ")
                        inline(line, b)
                    }
                }
            }
            return b.build()
        }

        private val LINK = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")

        /** Handles `**`, `*`, `_` and links within one line. */
        private fun inline(line: String, b: MarkupBuilder) {
            val s = LINK.replace(line) { it.groupValues[1] }.replace("`", "")
            var i = 0
            while (i < s.length) {
                when {
                    s.startsWith("**", i) || s.startsWith("__", i) -> { b.style(Mk.BOLD); i += 2 }
                    (s[i] == '*' || (s[i] == '_' && isWordEdge(s, i))) -> { b.style(Mk.ITALIC); i++ }
                    s[i] == '\\' && i + 1 < s.length -> { b.text(s[i + 1].toString()); i += 2 }
                    else -> { b.text(s[i].toString()); i++ }
                }
            }
        }

        /** An underscore only styles at a word edge, so snake_case stays as it is. */
        private fun isWordEdge(s: String, i: Int): Boolean {
            val before = s.getOrNull(i - 1)
            val after = s.getOrNull(i + 1)
            return (before == null || !before.isLetterOrDigit()) || (after == null || !after.isLetterOrDigit())
        }
    }
}
