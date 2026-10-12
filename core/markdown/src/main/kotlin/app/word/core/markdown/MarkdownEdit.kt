package app.word.core.markdown

/** Text plus selection (start/end are offsets; start <= end). */
data class EditState(val text: String, val start: Int, val end: Int) {
    val cursor get() = end
}

/** Pure formatting-toolbar operations for the note editor. */
object MarkdownEdit {
    fun bold(s: EditState) = wrap(s, "**")
    fun italic(s: EditState) = wrap(s, "*")

    fun insert(s: EditState, snippet: String): EditState {
        val t = s.text.substring(0, s.start) + snippet + s.text.substring(s.end)
        val pos = s.start + snippet.length
        return EditState(t, pos, pos)
    }

    private fun wrap(s: EditState, mark: String): EditState {
        val before = s.text.substring(0, s.start)
        val sel = s.text.substring(s.start, s.end)
        val after = s.text.substring(s.end)
        if (before.endsWith(mark) && after.startsWith(mark) && !(mark == "*" && before.endsWith("**") && after.startsWith("**") && !sel.startsWith("*"))) {
            val t = before.dropLast(mark.length) + sel + after.drop(mark.length)
            return EditState(t, s.start - mark.length, s.end - mark.length)
        }
        if (sel.length >= 2 * mark.length && sel.startsWith(mark) && sel.endsWith(mark)) {
            val inner = sel.substring(mark.length, sel.length - mark.length)
            return EditState(before + inner + after, s.start, s.start + inner.length)
        }
        val t = before + mark + sel + mark + after
        return if (sel.isEmpty()) EditState(t, s.start + mark.length, s.start + mark.length)
        else EditState(t, s.start + mark.length, s.end + mark.length)
    }

    /** none, "## ", "### ", none... on the line(s) touched by the selection. */
    fun heading(s: EditState): EditState = transformLines(s) { lines ->
        val first = lines.first()
        val m = Regex("^(#{1,6})\\s+").find(first)
        val level = m?.groupValues?.get(1)?.length ?: 0
        val next = when (level) { 0 -> "## "; 1, 2 -> "#".repeat(level + 1) + " "; else -> "" }
        lines.map { stripPrefix(it) }.let { stripped -> stripped.mapIndexed { i, l -> if (i == 0) next + l else l } }
    }

    fun bullet(s: EditState) = toggleList(s, Regex("^\\s*[-*+]\\s+(?!\\[[ xX]])")) { _, l -> "- $l" }
    fun checklist(s: EditState) = toggleList(s, Regex("^\\s*[-*+]\\s+\\[[ xX]]\\s+")) { _, l -> "- [ ] $l" }
    fun numbered(s: EditState) = toggleList(s, Regex("^\\s*\\d+[.)]\\s+")) { i, l -> "${i + 1}. $l" }
    fun quote(s: EditState) = toggleList(s, Regex("^\\s{0,3}>\\s?")) { _, l -> "> $l" }

    private val PREFIX = Regex("^(#{1,6}\\s+|\\s*[-*+]\\s+\\[[ xX]]\\s+|\\s*[-*+]\\s+|\\s*\\d+[.)]\\s+|\\s{0,3}>\\s?)")
    private fun stripPrefix(l: String) = l.replaceFirst(PREFIX, "")

    private fun toggleList(s: EditState, detect: Regex, make: (Int, String) -> String): EditState =
        transformLines(s) { lines ->
            val nonBlank = lines.filter { it.isNotBlank() }
            if (nonBlank.isNotEmpty() && nonBlank.all { detect.containsMatchIn(it) }) {
                lines.map { it.replaceFirst(detect, "") }
            } else {
                var n = 0
                lines.map { l -> if (l.isBlank() && lines.size > 1) l else make(n++, stripPrefix(l)) }
            }
        }

    private fun transformLines(s: EditState, f: (List<String>) -> List<String>): EditState {
        val lineStart = s.text.lastIndexOf('\n', (s.start - 1).coerceAtLeast(-1)).let { if (s.start == 0) 0 else it + 1 }
        val endSearch = if (s.end > s.start && s.text.getOrNull(s.end - 1) == '\n') s.end - 1 else s.end
        val lineEnd = s.text.indexOf('\n', endSearch).let { if (it < 0) s.text.length else it }
        val block = s.text.substring(lineStart, lineEnd)
        val newLines = f(block.split("\n"))
        val newBlock = newLines.joinToString("\n")
        val text = s.text.substring(0, lineStart) + newBlock + s.text.substring(lineEnd)
        val firstDelta = newLines.first().length - block.split("\n").first().length
        val totalDelta = newBlock.length - block.length
        val start = (s.start + firstDelta).coerceIn(lineStart, lineStart + newBlock.length)
        val end = (s.end + totalDelta).coerceIn(start, text.length)
        return EditState(text, start, end)
    }
}
