package app.word.core.markdown

import app.word.core.model.HighlightColor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import java.time.Instant
import java.time.ZoneOffset

/** Pure Note to Markdown conversion: frontmatter, quote block, wikilinks, file names. */
object NoteExporter {
    const val ROOT = "Word"

    /** Folder of the note files inside the Word folder; the two-way sync reads only here. */
    const val NOTES_DIR = "Notes"
    const val MAX_QUOTE_VERSES = 40

    /** Generator marker written to aggregate files; the sync refuses to overwrite foreign files lacking it. */
    const val MARKER = "generator: Word"

    fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    fun year(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).year

    private fun hasAnchor(n: ExportNote) = n.kind != NoteKind.FREE && n.anchorStart != null
    private fun hasBookAnchor(n: ExportNote) = n.kind == NoteKind.BOOK && !n.bookId.isNullOrBlank()

    /** Reference label of an anchored note, or null for free notes. */
    fun refLabel(n: ExportNote, ctx: ExportContext): String? = when {
        hasBookAnchor(n) -> app.word.core.model.BookAnchor(
            bookId = n.bookId!!,
            bookTitle = n.bookTitle.orEmpty(),
            section = n.bookSection ?: 0,
            start = n.bookStart ?: 0,
            end = n.bookEnd ?: (n.bookStart ?: 0),
        ).formatLabel()
        hasAnchor(n) -> RefText.label(n.anchorStart!!, n.anchorEnd, ctx::bookName)
        else -> null
    }

    /** Title shown as the file's heading: the title, else the reference, else "Untitled note". */
    fun displayTitle(n: ExportNote, ctx: ExportContext): String =
        n.title.trim().ifEmpty { refLabel(n, ctx) ?: "Untitled note" }

    /** `Notes/{yyyy}/{slug-of-title-or-ref}--{shortid}.md`, relative to the Word folder. */
    fun relativePath(n: ExportNote, ctx: ExportContext): String {
        val base = n.title.trim().ifEmpty { refLabel(n, ctx) ?: "untitled" }
        val slug = Slugs.slugify(base, fallback = "untitled")
        return "$NOTES_DIR/${year(n.created)}/$slug--${Slugs.shortId(n.id)}.md"
    }

    fun render(n: ExportNote, ctx: ExportContext): String {
        val title = displayTitle(n, ctx)
        val ref = refLabel(n, ctx)
        val sb = StringBuilder()
        sb.append("---\n")
        sb.append("id: ").append(yaml(n.id)).append('\n')
        sb.append("kind: ").append(n.kind.id).append('\n')
        sb.append("title: ").append(yaml(title)).append('\n')
        sb.append("created: ").append(iso(n.created)).append('\n')
        sb.append("updated: ").append(iso(n.updated)).append('\n')
        n.day?.let { sb.append("date: ").append(it).append('\n') }
        n.planId?.let { sb.append("plan: ").append(yaml(it)).append('\n') }
        n.planDay?.let { sb.append("plan_day: ").append(it).append('\n') }
        n.bookId?.let { sb.append("book_id: ").append(yaml(it)).append('\n') }
        n.bookTitle?.takeIf { it.isNotEmpty() }?.let { sb.append("book_title: ").append(yaml(it)).append('\n') }
        n.bookSection?.let { sb.append("book_section: ").append(it).append('\n') }
        n.bookStart?.let { sb.append("book_start: ").append(it).append('\n') }
        n.bookEnd?.let { sb.append("book_end: ").append(it).append('\n') }
        n.bookQuote?.takeIf { it.isNotEmpty() }?.let { sb.append("book_quote: ").append(yaml(it)).append('\n') }
        yamlList(sb, "tags", n.tags.map(::tagValue))
        yamlList(sb, "refs", listOfNotNull(ref).map { yaml(it) })
        sb.append("---\n\n")
        sb.append("# ").append(title.replace('\n', ' ')).append("\n\n")
        if (hasBookAnchor(n)) {
            val sec = n.bookSection ?: 0
            val start = n.bookStart ?: 0
            val end = n.bookEnd ?: start
            val target = WikiSyntax.formatBookTarget(n.bookId!!, sec, start, end)
            sb.append("> [[").append(target).append('|').append(ref).append("]]\n")
            val quote = n.bookQuote?.trim().orEmpty()
            if (quote.isNotEmpty()) {
                sb.append(">\n")
                quote.lines().forEach { sb.append("> ").append(it).append('\n') }
            }
            sb.append('\n')
        } else if (hasAnchor(n)) {
            val start = n.anchorStart!!
            val link = RefText.wikilink(start, n.anchorEnd, ctx::bookName)
            sb.append("> ").append(link).append('\n')
            if (VerseId(start).verse != 0) {
                val end = n.anchorEnd ?: start
                val verses = ctx.verses(start, end, MAX_QUOTE_VERSES + 1)
                val shown = verses.take(MAX_QUOTE_VERSES)
                val text = RefText.quoteText(shown, truncated = verses.size > MAX_QUOTE_VERSES)
                if (text.isNotEmpty()) {
                    sb.append(">\n")
                    text.lines().forEach { sb.append("> ").append(it).append('\n') }
                }
            }
            sb.append('\n')
        }
        val body = n.body.replace("\r\n", "\n").trim('\n')
        if (body.isNotEmpty()) sb.append(body).append('\n')
        return sb.toString()
    }

    fun renderNote(n: ExportNote, ctx: ExportContext): RenderedNote {
        val content = render(n, ctx)
        return RenderedNote(n.id, relativePath(n, ctx), content, Slugs.sha256(content))
    }

    /** Always-quoted YAML scalar (double quotes, with \\ \" and control characters escaped). */
    fun yaml(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    private val PLAIN_TAG = Regex("[\\p{L}\\p{N}_/-]+")

    /** Obsidian style tags are bare words; anything else is quoted. */
    private fun tagValue(t: String): String = if (PLAIN_TAG.matches(t)) t else yaml(t)

    private fun yamlList(sb: StringBuilder, key: String, items: List<String>) {
        if (items.isEmpty()) sb.append(key).append(": []\n")
        else {
            sb.append(key).append(":\n")
            items.forEach { sb.append("  - ").append(it).append('\n') }
        }
    }
}

/** Builds highlights, bookmarks and README files, and the complete [ExportSet]. */
object VaultExporter {

    fun build(
        notes: List<ExportNote>,
        highlights: List<ExportHighlight>,
        bookmarks: List<ExportBookmark>,
        ctx: ExportContext,
        twoWay: Boolean = false,
    ): ExportSet {
        val rendered = notes.map { NoteExporter.renderNote(it, ctx) }
        val aggregates = LinkedHashMap<String, String>()
        aggregates["README.md"] = readme(twoWay)
        highlights.groupBy { VerseId(it.start).book }.toSortedMap().forEach { (book, list) ->
            aggregates[highlightPath(book, ctx)] = highlightsFile(book, list, ctx)
        }
        if (bookmarks.isNotEmpty()) aggregates["Bookmarks.md"] = bookmarksFile(bookmarks, ctx)
        return ExportSet(rendered, aggregates)
    }

    fun highlightPath(book: Int, ctx: ExportContext): String =
        "Highlights/%02d %s.md".format(book, Slugs.safeFileName(ctx.bookName(book)))

    fun highlightsFile(book: Int, list: List<ExportHighlight>, ctx: ExportContext): String {
        val name = ctx.bookName(book)
        val sb = StringBuilder()
        sb.append("---\n").append(NoteExporter.MARKER).append("\ntype: highlights\nbook: ").append(NoteExporter.yaml(name)).append("\n---\n\n")
        sb.append("# ").append(name).append(" — Highlights\n")
        val byChapter = list.sortedBy { it.start }.groupBy { VerseId(it.start).chapter }
        for ((chapter, rows) in byChapter) {
            sb.append("\n## ").append(name).append(' ').append(chapter).append("\n\n")
            for (h in rows) {
                val color = HighlightColor.fromId(h.colorId)?.label ?: h.colorId.replaceFirstChar { it.uppercase() }
                val verses = ctx.verses(h.start, h.end, NoteExporter.MAX_QUOTE_VERSES + 1)
                val text = RefText.quoteText(verses.take(NoteExporter.MAX_QUOTE_VERSES), verses.size > NoteExporter.MAX_QUOTE_VERSES)
                sb.append("- **").append(color).append("** — ")
                    .append(RefText.wikilink(h.start, h.end, ctx::bookName))
                if (text.isNotEmpty()) sb.append(": ").append(text.replace('\n', ' '))
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    fun bookmarksFile(list: List<ExportBookmark>, ctx: ExportContext): String {
        val sb = StringBuilder()
        sb.append("---\n").append(NoteExporter.MARKER).append("\ntype: bookmarks\n---\n\n# Bookmarks\n\n")
        for (b in list.sortedBy { it.verseId }) {
            val text = ctx.verses(b.verseId, b.verseId, 1).firstOrNull()?.second?.trim().orEmpty()
            sb.append("- ").append(RefText.single(VerseId(b.verseId), ctx::bookName))
            if (b.label.isNotBlank()) sb.append(" — **").append(b.label.trim().replace('\n', ' ')).append("**")
            if (text.isNotEmpty()) sb.append(": ").append(text)
            sb.append('\n')
        }
        return sb.toString()
    }

    fun readme(twoWay: Boolean = false): String = """
        |---
        |${NoteExporter.MARKER}
        |type: readme
        |---
        |
        |# Word export
        |
        |${if (twoWay) TWO_WAY_INTRO else ONE_WAY_INTRO}
        |
        |## Layout
        |
        |- `Notes/{year}/{title-slug}--{shortid}.md` - one file per note (verse, chapter, free, day and plan notes).
        |  Each has YAML frontmatter: `id`, `kind` (verse, chapter, free, day, plan), `title`, `created` and `updated`
        |  (ISO-8601, UTC), `tags` and `refs` (human readable references such as "John 11:35 or Genesis 1-9").
        |  Daily notes add `date`; plan notes add `date`, `plan` (the plan id) and `plan_day`.
        |  Anchored notes start with a quote block holding the verse text and a wikilink.
        |- `Highlights/{NN Book}.md` - one file per book, grouped by chapter, with the verse text and colour name.
        |- `Bookmarks.md` - all bookmarked verses.
        |
        |## Links
        |
        |Verses are linked Obsidian-style: `[[John 11#35]]` for a verse, `[[John 11#35]]–[[John 11#37]]` for a range
        |and `[[John 11]]` for a chapter. These resolve against chapter files named `John 11.md` that use
        |`###### 35` verse headings (the WordWideWeb vault layout).
        |
        |Files whose names or frontmatter Word did not write are never modified or deleted.
        |""".trimMargin()

    private const val ONE_WAY_INTRO =
        "This folder is written by the Word Bible app. It is a one-way export: Word writes these files,\n" +
            "|and edits you make here are not read back (and may be overwritten the next time a note changes).\n" +
            "|Copy a note out of `Notes/` if you want to keep a hand-edited version."

    private const val TWO_WAY_INTRO =
        "This folder is kept in sync with the Word Bible app in both directions. Edit, add, move or delete\n" +
            "|files under `Notes/` and Word picks the changes up. If a note changed on both sides, Word keeps its own\n" +
            "|version and saves yours next to it as `{name} (conflict YYYY-MM-DD HHmm).md`.\n" +
            "|`Highlights/`, `Bookmarks.md` and this file are export only."
}
