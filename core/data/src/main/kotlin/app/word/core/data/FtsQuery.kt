package app.word.core.data

/** Builds FTS4 MATCH expressions and decodes `offsets()` for highlighting. Pure; unit-tested. */
object FtsQuery {
    // Not Java's Unicode-character-class flag on \\w: Android's ICU regex engine rejects it (desktop Java accepts it, so unit tests
    // passed while search crashed on devices). Letters, marks and digits are word characters; everything else,
    // underscore included, is a separator.
    private val NON_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]")

    /** Same normalisation the pipeline applied to `verses_fts.text`. */
    fun normalize(s: String): String = s.replace(NON_WORD, " ")

    /** Lower-case word terms of [raw] after normalisation. */
    fun terms(raw: String): List<String> =
        normalize(raw).lowercase().split(' ').filter { it.isNotEmpty() }

    fun advanced(raw: String, prefixLast: Boolean = true): String? {
        // Only allow an explicit uppercase OR outside quoted phrases.
        val alternatives = Regex("""\s+OR\s+""").toPattern()
        if ('"' !in raw && alternatives.matcher(raw).find()) {
            return alternatives.split(raw).mapNotNull { build(it, prefixLast = false) }
                .joinToString(" OR ").ifBlank { null }
        }
        return build(raw, prefixLast)
    }

    /**
     * Builds a MATCH expression: every term must match (implicit AND). The last term is prefix-matched when
     * [prefixLast] is set (search-as-you-type). A quoted section `"a b"` becomes a phrase query.
     * Returns null when nothing searchable remains.
     */
    fun build(raw: String, prefixLast: Boolean = true): String? {
        val parts = ArrayList<String>()
        val quoted = Regex("\"([^\"]*)\"")
        var rest = raw
        for (m in quoted.findAll(raw)) {
            val t = terms(m.groupValues[1])
            if (t.size > 1) parts += "\"" + t.joinToString(" ") + "\"" else if (t.size == 1) parts += t[0]
            rest = rest.replace(m.value, " ")
        }
        val plain = terms(rest.replace("\"", " "))
        val ordered = ArrayList<String>(parts)
        plain.forEach { ordered += it }
        if (ordered.isEmpty()) return null
        val last = ordered.lastIndex
        return ordered.mapIndexed { i, p ->
            if (prefixLast && i == last && i >= parts.size && !p.startsWith("\"")) "$p*" else p
        }.joinToString(" ")
    }

    /**
     * Converts FTS `offsets()` (quadruples "column term byteOffset byteSize") into char ranges of [text],
     * mapping UTF-8 byte offsets of the normalised text back to char indices. Out-of-range data is ignored.
     */
    fun matchRanges(text: String, offsets: String): List<IntRange> {
        val nums = offsets.split(' ').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
        if (nums.size < 4) return emptyList()
        val norm = normalize(text)
        val byteToChar = IntArray(utf8Length(norm) + 1)
        var b = 0
        for ((ci, ch) in norm.withIndex()) {
            val n = utf8Length(ch)
            for (k in 0 until n) byteToChar[b + k] = ci
            b += n
        }
        byteToChar[b] = norm.length
        val out = ArrayList<IntRange>()
        var i = 0
        while (i + 3 < nums.size) {
            val start = nums[i + 2]
            val end = start + nums[i + 3]
            if (start in 0 until b && end in 1..b) {
                val cs = byteToChar[start]
                val ce = byteToChar[end - 1] + 1
                if (ce > cs) out += cs until ce
            }
            i += 4
        }
        return out.distinctBy { it.first }.sortedBy { it.first }
    }

    private fun utf8Length(c: Char): Int = when {
        c.code < 0x80 -> 1
        c.code < 0x800 -> 2
        Character.isSurrogate(c) -> 2 // each half of a surrogate pair counts as 2 bytes (4 total)
        else -> 3
    }

    private fun utf8Length(s: String): Int = s.sumOf { utf8Length(it) }
}
