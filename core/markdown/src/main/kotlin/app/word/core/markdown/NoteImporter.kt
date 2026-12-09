package app.word.core.markdown

import app.word.core.model.NoteKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * A note file read back from the vault. Every field is optional because hand-written files (Obsidian, Logseq, a text
 * editor) carry little or no front matter. [body] has the generated heading and verse quote block removed, so for a
 * file written by [NoteExporter] it equals the exported note's body (line endings normalised, outer newlines trimmed).
 */
data class ImportedNote(
    val id: String?,
    val kind: NoteKind?,
    /** `title:` key, else the first heading, else null (the caller falls back to the file name). */
    val title: String?,
    val body: String,
    /** Front matter tags (`tags:` list or inline list, without `#`). Inline `#tags` of the body are not included. */
    val tags: List<String>,
    val created: Long?,
    val updated: Long?,
    val day: String?,
    val planId: String?,
    val planDay: Int?,
    /** Whether the file starts with a front matter block. */
    val hasFrontMatter: Boolean,
    /** Every front matter key as written (lower-cased) with its raw values; unknown keys such as `aliases` are kept here. */
    val extra: Map<String, List<String>>,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val bookSection: Int? = null,
    val bookStart: Int? = null,
    val bookEnd: Int? = null,
    val bookQuote: String? = null,
) {
    /** True for the aggregate files Word writes itself (highlights, bookmarks, README); they are never notes. */
    val isGenerated get() = extra.containsKey(GENERATOR_KEY)

    /** Front matter tags plus inline `#tags` of the body, de-duplicated case-insensitively. */
    fun allTags(): List<String> = WikiSyntax.distinctNames(tags + WikiSyntax.tagNames(body))

    /** Whether this file says the same thing as [note]: same title, body and tags (ids, dates and layout are ignored). */
    fun sameContentAs(note: ExportNote, ctx: ExportContext): Boolean {
        val shownTitle = NoteExporter.displayTitle(note, ctx)
        val titleOk = title == null || title == shownTitle || title == note.title.trim()
        val bodyOk = body == normalizeBody(note.body)
        val tagsOk = allTags().map(WikiSyntax::key).toSet() == (note.tags + WikiSyntax.tagNames(note.body)).map(WikiSyntax::key).toSet()
        return titleOk && bodyOk && tagsOk
    }

    companion object {
        const val GENERATOR_KEY = "generator"

        fun normalizeBody(body: String): String = body.replace("\r\n", "\n").trim('\n')
    }
}

/**
 * Reads note files back into [ImportedNote]s: the inverse of [NoteExporter.render], tolerant of hand-written files.
 * Pure Kotlin; understands the small subset of YAML front matter the exporter and Obsidian / Logseq write
 * (scalars, quoted strings, inline `[a, b]` lists and block `- item` lists).
 */
object NoteImporter {
    private const val BOM = '﻿'
    private val KEY_LINE = Regex("^([A-Za-z0-9_][A-Za-z0-9_. -]*?)\\s*:(?:\\s+(.*)|\\s*)$")
    private val LIST_ITEM = Regex("^\\s*-(?:\\s+(.*))?$")
    private val HEADING = Regex("^#[ \\t]+(.*?)(?:[ \\t]+#+)?[ \\t]*$")

    fun parse(raw: String): ImportedNote {
        val text = raw.removePrefix(BOM.toString()).replace("\r\n", "\n")
        val fm = splitFrontMatter(text)
        val meta = fm?.let { parseFrontMatter(it.lines) }.orEmpty()
        var rest = fm?.body ?: text

        val fmTitle = meta["title"]?.firstOrNull()?.trim()?.ifEmpty { null }
        var title = fmTitle
        rest = rest.dropWhile { it == '\n' }.let { stripped ->
            val first = stripped.substringBefore('\n')
            val exported = fmTitle?.let { "# " + it.replace('\n', ' ') }
            val heading = if (first == exported) fmTitle else HEADING.matchEntire(first)?.groupValues?.get(1)
            // The exporter always writes the title as the first heading; a differing heading belongs to the body.
            if (heading != null && (fmTitle == null || heading == fmTitle.replace('\n', ' ') || heading == fmTitle)) {
                if (title == null) title = heading.ifEmpty { null }
                stripped.substring(first.length).dropWhile { it == '\n' }
            } else stripped
        }
        if (meta["refs"].orEmpty().any { it.isNotBlank() }) rest = dropQuoteBlock(rest)

        return ImportedNote(
            id = meta["id"]?.firstOrNull()?.trim()?.ifEmpty { null },
            kind = meta["kind"]?.firstOrNull()?.let { k -> NoteKind.entries.firstOrNull { it.id.equals(k.trim(), true) } },
            title = title,
            body = ImportedNote.normalizeBody(rest),
            tags = meta["tags"].orEmpty().map { it.trim().trimStart('#') }.filter { it.isNotEmpty() }.distinct(),
            created = meta["created"]?.firstOrNull()?.let(::parseTime),
            updated = meta["updated"]?.firstOrNull()?.let(::parseTime),
            day = meta["date"]?.firstOrNull()?.trim()?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess },
            planId = meta["plan"]?.firstOrNull()?.trim()?.ifEmpty { null },
            planDay = meta["plan_day"]?.firstOrNull()?.trim()?.toIntOrNull(),
            hasFrontMatter = fm != null,
            extra = meta,
            bookId = meta["book_id"]?.firstOrNull()?.trim()?.ifEmpty { null },
            bookTitle = meta["book_title"]?.firstOrNull()?.trim()?.ifEmpty { null },
            bookSection = meta["book_section"]?.firstOrNull()?.trim()?.toIntOrNull(),
            bookStart = meta["book_start"]?.firstOrNull()?.trim()?.toIntOrNull(),
            bookEnd = meta["book_end"]?.firstOrNull()?.trim()?.toIntOrNull(),
            bookQuote = meta["book_quote"]?.firstOrNull()?.ifEmpty { null },
        )
    }

    /**
     * Returns [content] with `id: "[id]"` in its front matter: replaces an existing `id` line or adds one as the first
     * key; a file without front matter gets a minimal block in front. Everything else is left byte for byte.
     */
    fun withId(content: String, id: String): String {
        val bom = if (content.startsWith(BOM)) BOM.toString() else ""
        val text = content.removePrefix(bom)
        val nl = if (text.contains("\r\n")) "\r\n" else "\n"
        val line = "id: ${NoteExporter.yaml(id)}"
        val open = Regex("^---[ \\t]*\\r?\\n").find(text)
        if (open == null) return bom + "---$nl$line$nl---$nl$nl" + text
        val afterOpen = open.range.last + 1
        val close = Regex("(?m)^(---|\\.\\.\\.)[ \\t]*\\r?$").find(text, afterOpen)
        val frontEnd = close?.range?.first ?: afterOpen
        val idLine = Regex("(?m)^id[ \\t]*:.*$").find(text.substring(0, frontEnd), afterOpen)
        if (idLine != null) {
            val end = idLine.range.last + 1
            val cr = if (text.substring(idLine.range.first, end).endsWith("\r")) "\r" else ""
            return bom + text.substring(0, idLine.range.first) + line + cr + text.substring(end)
        }
        return bom + text.substring(0, afterOpen) + line + nl + text.substring(afterOpen)
    }

    // ----- front matter ---------------------------------------------------------------------------------------

    private class Split(val lines: List<String>, val body: String)

    /** The block between a leading `---` line and the next `---` / `...` line, or null when the file has none. */
    private fun splitFrontMatter(text: String): Split? {
        if (!text.startsWith("---")) return null
        val lines = text.split('\n')
        if (lines[0].trimEnd() != "---") return null
        val end = (1 until lines.size).firstOrNull { lines[it].trimEnd().let { l -> l == "---" || l == "..." } } ?: return null
        return Split(lines.subList(1, end), lines.drop(end + 1).joinToString("\n"))
    }

    private val BLOCK_SCALARS = setOf("|", ">", "|-", ">-", "|+", ">+")

    private fun isContinuation(line: String) = line.isBlank() || line.first().isWhitespace() || LIST_ITEM.matches(line)

    private fun parseFrontMatter(lines: List<String>): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        var i = 0
        while (i < lines.size) {
            val m = KEY_LINE.matchEntire(lines[i].trimEnd())
            i++
            if (m == null) continue
            val key = m.groupValues[1].trim().lowercase()
            val value = m.groupValues[2].trim()
            val values = ArrayList<String>()
            when {
                value.isEmpty() || value in BLOCK_SCALARS -> {
                    // a block list ("- a") or an indented block scalar; consume the continuation lines either way
                    while (i < lines.size && isContinuation(lines[i])) {
                        LIST_ITEM.matchEntire(lines[i].trimEnd())?.let { values += scalar(it.groupValues[1]) }
                        i++
                    }
                }
                value.startsWith("[") && value.endsWith("]") -> values += splitInline(value.substring(1, value.length - 1))
                key == "tags" && !value.startsWith("\"") && !value.startsWith("'") ->
                    values += value.split(',', ' ', '\t').filter { it.isNotBlank() } // `tags: a, b c`
                else -> values += scalar(value)
            }
            out[key] = values
        }
        return out
    }

    /** Splits `a, "b, c", 'd'` on top-level commas and unquotes each item. */
    private fun splitInline(s: String): List<String> {
        val items = ArrayList<String>()
        val cur = StringBuilder()
        var quote = 0.toChar()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                quote != 0.toChar() -> {
                    cur.append(c)
                    if (c == '\\' && quote == '"' && i + 1 < s.length) cur.append(s[++i])
                    else if (c == quote) quote = 0.toChar()
                }
                c == '"' || c == '\'' -> { quote = c; cur.append(c) }
                c == ',' -> { items += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        items += cur.toString()
        return items.map { scalar(it.trim()) }.filter { it.isNotEmpty() }
    }

    /** Unquotes a YAML scalar: `"..."` with escapes, `'...'` with `''`, else the plain text. */
    private fun scalar(s: String): String {
        val v = s.trim()
        if (v.length >= 2 && v.first() == '"' && v.last() == '"') return unescape(v.substring(1, v.length - 1))
        if (v.length >= 2 && v.first() == '\'' && v.last() == '\'') return v.substring(1, v.length - 1).replace("''", "'")
        return v
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i + 1 >= s.length) { sb.append(c); i++; continue }
            when (val n = s[i + 1]) {
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'u' -> {
                    val hex = s.substring(i + 2, minOf(i + 6, s.length))
                    val code = hex.toIntOrNull(16)
                    if (hex.length == 4 && code != null) { sb.append(code.toChar()); i += 6; continue } else sb.append("\\u")
                }
                else -> sb.append(n) // \\ \" \/ and unknown escapes
            }
            i += 2
        }
        return sb.toString()
    }

    private fun parseTime(s: String): Long? {
        val v = s.trim()
        return runCatching { Instant.parse(v).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(v.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(v).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    // ----- body -----------------------------------------------------------------------------------------------

    /**
     * Drops the verse quote block [NoteExporter] writes under the heading: a first line `> [[...]]` and the `>` lines
     * after it, plus the blank lines that follow. Anything else (a body that starts with `>`) is left alone.
     */
    private fun dropQuoteBlock(text: String): String {
        if (!text.startsWith("> [[")) return text
        val lines = text.split('\n')
        var i = 0
        while (i < lines.size && lines[i].startsWith(">")) i++
        return lines.drop(i).joinToString("\n").dropWhile { it == '\n' }
    }
}
