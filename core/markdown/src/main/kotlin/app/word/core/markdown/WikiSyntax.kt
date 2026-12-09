package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId

/**
 * Wiki syntax of notes (Obsidian / Logseq compatible): `[[Target]]`, `[[Target|alias]]`, `[[Target#heading]]` and
 * inline `#tags` (nested `#theme/grace`).
 *
 * A `[[...]]` whose whole target parses as a Bible reference (`[[John 3:16]]`, `[[Romans 8:28-30]]`, and the
 * `[[John 11#35]]` form [RefText] writes) is a **verse link**; anything else is a **note / topic link** whose target
 * is the text before the first `#` (the rest is a heading). Nothing here is matched inside code spans, fenced code,
 * Markdown links or bare URLs; `#tag` also never matches on a heading line (`# Title`), inside a word (`a#b`,
 * `John 3#16`) or when it is all digits (`#2024`).
 *
 * Pure Kotlin: every function takes text and returns offsets into that text.
 */
object WikiSyntax {

    /** Parsed `[[book:<id>/<section>[:<start>[-<end>]]]]` target inside a wikilink. */
    data class BookWikiRef(val bookId: String, val section: Int, val start: Int = 0, val end: Int = start)

    /** `[[...]]` at raw offsets [start, end). [page] is the note / topic name (or the whole target for a verse/book link). */
    data class Link(
        val start: Int,
        val end: Int,
        /** The text between the brackets minus the alias, trimmed: `Page#heading`, `John 3:16`, or `book:id/0:3`. */
        val target: String,
        val page: String,
        val heading: String?,
        val alias: String?,
        val ref: BibleRef?,
        val bookRef: BookWikiRef? = null,
    ) {
        val isVerse get() = ref != null
        val isBook get() = bookRef != null
        val label get() = alias ?: target
    }

    /** `#name` at raw offsets [start, end) (start is the `#`); [name] excludes the `#`. */
    data class Tag(val start: Int, val end: Int, val name: String)

    class Scan(val links: List<Link>, val tags: List<Tag>)

    private val LINK = Regex("\\[\\[([^\\]|\\n]+)(?:\\|([^\\]\\n]+))?]]")
    private val CODE_SPAN = Regex("`[^`\\n]+`")
    private val MD_LINK = Regex("\\[[^\\]\\n]*]\\([^)\\s]*\\)")
    private val URL = Regex("(?:https?://|www\\.)\\S+")
    private const val TAG_OPENERS = "([{\"'“‘"

    fun isTagChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '-' || c == '/'

    /** Normal form used to compare titles, topics and tags: trimmed, single-spaced, lower case. */
    fun key(s: String): String = s.trim().replace(Regex("\\s+"), " ").lowercase()

    /** Calls [block] for every line outside fenced code with its raw offset and whether it is a heading. */
    private inline fun forEachLine(text: String, block: (line: String, at: Int, heading: Boolean) -> Unit) {
        var offset = 0
        var inFence = false
        for (raw in text.split('\n')) {
            val at = offset
            offset += raw.length + 1
            val line = raw.trimEnd('\r')
            if (line.trimStart().startsWith("```")) { inFence = !inFence; continue }
            if (inFence || line.isBlank()) continue
            block(line, at, MarkdownDoc.HEADING.matches(line))
        }
    }

    fun scan(text: String, parser: ReferenceParser? = null): Scan {
        val links = ArrayList<Link>()
        val tags = ArrayList<Tag>()
        forEachLine(text) { line, at, heading ->
            val code = CODE_SPAN.findAll(line).map { it.range }.toList()
            val lineLinks = linksIn(line, at, parser, code)
            links += lineLinks
            if (!heading) tagsIn(line, at, masks(line, at, code, lineLinks), tags)
        }
        return Scan(links, tags)
    }

    private fun masks(line: String, at: Int, code: List<IntRange>, links: List<Link>): List<IntRange> =
        code + links.map { (it.start - at)..(it.end - at - 1) } +
            MD_LINK.findAll(line).map { it.range } + URL.findAll(line).map { it.range }

    fun links(text: String, parser: ReferenceParser? = null): List<Link> = scan(text, parser).links

    /** Inline tags in the order they appear (repeats included). */
    fun tags(text: String): List<Tag> = scan(text).tags

    /** Distinct inline tag names of [text] (case-insensitive), first spelling kept. */
    fun tagNames(text: String): List<String> = distinctNames(tags(text).map { it.name })

    fun distinctNames(names: Iterable<String>): List<String> {
        val seen = HashSet<String>()
        return names.filter { seen.add(it.lowercase()) }
    }

    /** Tag ranges inside one run of text (a rendered span), where the start of [s] counts as a word boundary. */
    fun tagRanges(s: String): List<Tag> {
        val out = ArrayList<Tag>()
        val line = s.replace('\n', ' ')
        tagsIn(line, 0, URL.findAll(line).map { it.range }.toList(), out)
        return out
    }

    private fun linksIn(line: String, at: Int, parser: ReferenceParser?, code: List<IntRange>): List<Link> {
        val out = ArrayList<Link>()
        for (m in LINK.findAll(line)) {
            if (code.any { m.range.first in it }) continue
            val raw = m.groupValues[1].trim()
            val alias = m.groupValues[2].trim().ifEmpty { null }
            val bookRef = parseBookTarget(raw)
            val ref = if (bookRef == null) parser?.let { verseRef(it, raw) } else null
            val hash = raw.indexOf('#')
            val page = if (bookRef != null || ref != null || hash < 0) raw else raw.substring(0, hash).trim()
            val heading = if (bookRef == null && ref == null && hash >= 0) raw.substring(hash + 1).trim().ifEmpty { null } else null
            if (page.isEmpty()) continue // `[[#heading]]` points inside the note itself
            out += Link(at + m.range.first, at + m.range.last + 1, raw, page, heading, alias, ref, bookRef)
        }
        return out
    }

    private val BOOK_TARGET = Regex("^book:([^/:#]+)/(0|[1-9]\\d*)(?::(\\d+)(?:-(\\d+))?)?$")

    /** Parses `book:<bookId>/<section>[:<start>[-<end>]]` wikilink targets, or null. */
    fun parseBookTarget(target: String): BookWikiRef? {
        val m = BOOK_TARGET.matchEntire(target.trim()) ?: return null
        val bookId = m.groupValues[1].trim().ifEmpty { return null }
        val section = m.groupValues[2].toIntOrNull() ?: return null
        val start = m.groupValues[3].toIntOrNull() ?: 0
        val end = m.groupValues[4].toIntOrNull()?.takeIf { it >= start } ?: start
        return BookWikiRef(bookId, section, start, end)
    }

    fun formatBookTarget(bookId: String, section: Int, start: Int = 0, end: Int = start): String =
        "book:$bookId/$section" + when {
            start <= 0 -> ""
            end > start -> ":$start-$end"
            else -> ":$start"
        }

    /** The reference a wikilink target names, or null (a note link). Chapters and verses; a bare book name is no verse. */
    fun verseRef(parser: ReferenceParser, target: String): BibleRef? {
        val t = target.trim()
        if (t.isEmpty() || !t.last().isDigit()) return null
        return parser.parseWikilink(t) ?: parser.parse(t)
    }

    /** VerseId of a reference's first verse (verse 0 for a whole chapter): the key verse links are grouped under. */
    fun verseKey(ref: BibleRef): Int = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 0).value

    private fun tagsIn(line: String, at: Int, masks: List<IntRange>, out: MutableList<Tag>) {
        var i = 0
        while (i < line.length) {
            if (line[i] != '#' || masks.any { i in it }) { i++; continue }
            val boundary = i == 0 || line[i - 1].isWhitespace() || line[i - 1] in TAG_OPENERS
            var j = i + 1
            while (j < line.length && isTagChar(line[j])) j++
            val name = line.substring(i + 1, j).trimEnd('-', '/')
            val ok = boundary && name.any { it.isLetter() } && name.split('/').none { it.isEmpty() }
            if (ok) out += Tag(at + i, at + i + 1 + name.length, name)
            i = maxOf(j, i + 1)
        }
    }

    // ----- editor helpers ---------------------------------------------------------------------------------------

    /** An unfinished `[[query` before the cursor. [start] is the `[[`; [end] also swallows `]]` already after the cursor. */
    data class OpenLink(val start: Int, val end: Int, val query: String)

    fun openLinkAt(text: String, cursor: Int): OpenLink? {
        if (cursor !in 0..text.length) return null
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val before = text.substring(lineStart, cursor)
        val open = before.lastIndexOf("[[")
        if (open < 0) return null
        val query = before.substring(open + 2)
        if (query.any { it == ']' || it == '[' || it == '|' }) return null
        val end = if (text.startsWith("]]", cursor)) cursor + 2 else cursor
        return OpenLink(lineStart + open, end, query)
    }

    /** An unfinished `#query` before the cursor ([start] is the `#`). Not on heading lines or inside code spans. */
    data class OpenTag(val start: Int, val query: String)

    fun openTagAt(text: String, cursor: Int): OpenTag? {
        if (cursor !in 0..text.length) return null
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val before = text.substring(lineStart, cursor)
        val hash = before.lastIndexOf('#')
        if (hash < 0) return null
        val query = before.substring(hash + 1)
        if (!query.all { isTagChar(it) }) return null
        val boundary = hash > 0 && (before[hash - 1].isWhitespace() || before[hash - 1] in TAG_OPENERS)
        if (!boundary && !(hash == 0 && query.isNotEmpty())) return null
        if (before.count { it == '`' } % 2 == 1) return null
        if (MarkdownDoc.HEADING.matches(before)) return null
        val lastOpen = before.lastIndexOf("[[")
        if (lastOpen >= 0 && !before.substring(lastOpen).contains("]]")) return null
        return OpenTag(lineStart + hash, query)
    }

    /** [text] with [start, end) replaced by [replacement] and the cursor right after it. */
    fun replace(text: String, start: Int, end: Int, replacement: String): EditState =
        EditState(text.substring(0, start) + replacement + text.substring(end), start + replacement.length, start + replacement.length)

    // ----- snippets, rewriting and plain mentions ----------------------------------------------------------------

    private val LIST_PREFIX = Regex("^\\s*(?:[-*+]\\s+(?:\\[[ xX]]\\s+)?|\\d{1,4}[.)]\\s+|#{1,6}\\s+|>\\s*)")
    private val WIKI_MARKUP = Regex("\\[\\[(?:[^\\]|\\n]+\\|)?([^\\]\\n]+)]]")

    /** The line holding [start, end) with list / heading markers and `[[ ]]` brackets removed, cut around the match. */
    fun snippet(text: String, start: Int, end: Int, radius: Int = 70): String {
        val s = start.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', s - 1) + 1
        val lineEnd = text.indexOf('\n', s).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd).trimEnd('\r')
        val prefix = LIST_PREFIX.find(line)?.value?.length ?: 0
        val from = maxOf(prefix, s - lineStart - radius)
        val to = minOf(line.length, maxOf(end - lineStart, from) + radius)
        val clean = WIKI_MARKUP.replace(line.substring(from, to)) { it.groupValues[1] }.trim()
        return (if (from > prefix) "…" else "") + clean + (if (to < line.length) "…" else "")
    }

    class Rewrite(val text: String, val count: Int)

    /** Rewrites every note link to [oldTitle] (case-insensitive) to point at [newTitle]; headings and aliases stay. */
    fun renameLinks(text: String, oldTitle: String, newTitle: String, parser: ReferenceParser? = null): Rewrite {
        val old = key(oldTitle)
        val hits = links(text, parser).filter { !it.isVerse && !it.isBook && key(it.page) == old }
        if (hits.isEmpty()) return Rewrite(text, 0)
        val sb = StringBuilder(text)
        for (l in hits.asReversed()) {
            val target = newTitle.trim() + (l.heading?.let { "#$it" } ?: "")
            sb.replace(l.start, l.end, "[[" + target + (l.alias?.let { "|$it" } ?: "") + "]]")
        }
        return Rewrite(sb.toString(), hits.size)
    }

    /** A plain-text occurrence of a title: raw offsets [start, end). */
    data class PlainMention(val start: Int, val end: Int)

    /**
     * The first place [title] appears as ordinary words (whole words, any case) outside links, tags, code and URLs,
     * or null. Titles under 3 characters are never matched.
     */
    fun findPlainMention(text: String, title: String, parser: ReferenceParser? = null): PlainMention? {
        val needle = title.trim()
        if (needle.length < 3) return null
        forEachLine(text) { line, at, _ ->
            val code = CODE_SPAN.findAll(line).map { it.range }.toList()
            val masks = masks(line, at, code, linksIn(line, at, parser, code))
            var from = 0
            while (true) {
                val i = line.indexOf(needle, from, ignoreCase = true)
                if (i < 0) break
                from = i + 1
                val end = i + needle.length
                val wordBefore = i > 0 && (line[i - 1].isLetterOrDigit() || line[i - 1] == '#' || line[i - 1] == '[')
                val wordAfter = end < line.length && (line[end].isLetterOrDigit() || line[end] == ']')
                if (wordBefore || wordAfter || masks.any { i in it || end - 1 in it }) continue
                return PlainMention(at + i, at + end)
            }
        }
        return null
    }

    /** Wraps the plain mention [m] of [title] in [text] as a link: `[[Title]]`, or `[[Title|as written]]`. */
    fun linkMention(text: String, m: PlainMention, title: String): String {
        val written = text.substring(m.start, m.end)
        val link = if (written == title.trim()) "[[$written]]" else "[[${title.trim()}|$written]]"
        return text.substring(0, m.start) + link + text.substring(m.end)
    }
}
