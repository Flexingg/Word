package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser

/**
 * Auto-expands verse shorthand (such as "v3", "v7-12", "v15", "v3-5") when followed by a space or newline,
 * looking up the most recent Bible reference in the text above the cursor to supply the book and chapter.
 */
object VerseShorthand {
    private val SHORTHAND_REGEX = Regex("""\bv(\d+)(?:[-–](\d+))?([ \n])$""", RegexOption.IGNORE_CASE)
    private val WIKILINK_REGEX = Regex("""\[\[(.*?)\]\]""")

    /**
     * Checks if the character just entered at [cursor] (a space or newline) finishes a verse shorthand token
     * (e.g. "v3 ", "v7-12 ", "v5\n"). If so, looks backwards in [text] before the shorthand for the most recent
     * Bible reference that has a chapter, and replaces the shorthand with the full canonical reference.
     *
     * Returns an [EditState] with the new text and cursor position, or null if no expansion applies.
     */
    fun tryExpand(
        text: String,
        cursor: Int,
        parser: ReferenceParser,
        bookName: (Int) -> String,
    ): EditState? {
        val c = cursor.coerceIn(0, text.length)
        if (c < 2) return null

        // Only trigger if the character ending at cursor is a space or newline
        val lastChar = text[c - 1]
        if (lastChar != ' ' && lastChar != '\n') return null

        // Check a sliding window of up to 30 characters before the cursor
        val windowStart = (c - 30).coerceAtLeast(0)
        val slice = text.substring(windowStart, c)
        val match = SHORTHAND_REGEX.find(slice) ?: return null

        val vStart = match.groupValues[1].toIntOrNull() ?: return null
        val vEnd = match.groupValues[2].takeIf { it.isNotBlank() }?.toIntOrNull()
        val delimiter = match.groupValues[3] // " " or "\n"

        // The absolute start index of the shorthand token (e.g. the 'v' in 'v5 ')
        val shorthandStart = windowStart + match.range.first
        val precedingText = text.substring(0, shorthandStart)

        // Find the most recent reference strictly above the shorthand token
        val lastRef = findMostRecentReferenceAbove(precedingText, parser) ?: return null

        val bName = bookName(lastRef.book)
        val chapter = lastRef.chapter
        val expanded = if (vEnd != null && vEnd > vStart) {
            "$bName $chapter:$vStart-$vEnd$delimiter"
        } else {
            "$bName $chapter:$vStart$delimiter"
        }

        val newText = text.substring(0, shorthandStart) + expanded + text.substring(c)
        val newCursor = shorthandStart + expanded.length
        return EditState(newText, newCursor, newCursor)
    }

    /**
     * Scans [text] for all Bible references (both inline plain references and [[Wikilinks]]),
     * returning the one that appears closest to the end of [text].
     */
    fun findMostRecentReferenceAbove(text: String, parser: ReferenceParser): BibleRef? {
        if (text.isBlank()) return null

        var bestPos = -1
        var bestRef: BibleRef? = null

        // 1. Plain text references (e.g. "Colossians 3:1-4", "John 11")
        for ((range, ref) in parser.findReferences(text)) {
            if (range.first >= bestPos) {
                bestPos = range.first
                bestRef = ref
            }
        }

        // 2. Wikilinks (e.g. "[[Colossians 3#1]]", "[[John 3#16]]", "[[Genesis 1]]")
        for (m in WIKILINK_REGEX.findAll(text)) {
            val target = m.groupValues[1].substringBefore('|').trim()
            val ref = parser.parseWikilink(target) ?: parser.parse(target)
            if (ref != null && m.range.first >= bestPos) {
                bestPos = m.range.first
                bestRef = ref
            }
        }

        return bestRef
    }
}
