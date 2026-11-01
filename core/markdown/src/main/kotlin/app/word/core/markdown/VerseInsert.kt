package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser

/**
 * Pasting verse text into a note from a reference typed in it: finds the reference the cursor sits right after, and
 * places the verse as a Markdown quote.
 */
object VerseInsert {
    /**
     * A scripture verse reference ending at the cursor. [lineEnd] is where its line ends in the text, and
     * [wholeLine] is true when the line holds nothing but the reference (so the quote needs no attribution).
     */
    data class Typed(val ref: BibleRef, val lineEnd: Int, val wholeLine: Boolean)

    /**
     * The verse reference (`John 3:16`, `Jn 3:16-18` or `[[John 3#16]]`) that ends at [cursor], ignoring trailing
     * spaces and punctuation. Null for chapter-only references, inside quotes, or when the next line is already a
     * quote (the verse was pasted).
     */
    fun typedReferenceAt(text: String, cursor: Int, parser: ReferenceParser): Typed? {
        val c = cursor.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', c - 1) + 1
        val lineEnd = text.indexOf('\n', c).let { if (it < 0) text.length else it }
        val before = text.substring(lineStart, c)
        if (before.trimStart().startsWith(">")) return null
        val trimmed = before.trimEnd { it.isWhitespace() || it in ".,;)!?" }

        val ref: BibleRef
        val matchStart: Int
        if (trimmed.endsWith("]]")) {
            val open = trimmed.lastIndexOf("[[")
            if (open < 0) return null
            val target = trimmed.substring(open + 2, trimmed.length - 2).substringBefore('|').trim()
            ref = parser.parseWikilink(target) ?: return null
            matchStart = open
        } else {
            val hit = parser.findReferences(trimmed).lastOrNull { it.first.last + 1 == trimmed.length } ?: return null
            ref = hit.second
            matchStart = hit.first.first
        }
        if (ref.verseStart == null) return null

        if (lineEnd < text.length) {
            val next = text.substring(lineEnd + 1).substringBefore('\n')
            if (next.trimStart().startsWith(">")) return null
        }
        val whole = before.substring(0, matchStart).isBlank() && text.substring(c, lineEnd).isBlank()
        return Typed(ref, lineEnd, whole)
    }

    /** `> text`, with ` — attribution` when given; the verse text is kept on one line. */
    fun quote(text: String, attribution: String? = null): String =
        "> " + text.trim().replace(Regex("\\s*\\n\\s*"), " ") + (attribution?.let { " — $it" } ?: "")

    /** Puts [quote] on the line below the reference's line; the cursor lands after it (on a fresh line at the end). */
    fun insertBelow(text: String, typed: Typed, quote: String): EditState {
        val atEnd = typed.lineEnd == text.length
        val insert = "\n" + quote + if (atEnd) "\n" else ""
        val pos = typed.lineEnd + insert.length
        return EditState(text.substring(0, typed.lineEnd) + insert + text.substring(typed.lineEnd), pos, pos)
    }

    /** Puts [quote] as its own line at the cursor (replacing a selection), starting a new line first when needed. */
    fun insertAtCursor(s: EditState, quote: String): EditState {
        val lead = if (s.start == 0 || s.text[s.start - 1] == '\n') "" else "\n"
        return MarkdownEdit.insert(s, "$lead$quote\n")
    }
}
