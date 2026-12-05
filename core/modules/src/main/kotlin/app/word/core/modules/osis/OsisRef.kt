package app.word.core.modules.osis

import app.word.core.model.VerseId
import app.word.core.modules.Canon

/** OSIS references (`Gen.1.1`, `Gen.1.1-Gen.1.5`, `Gen.1`, `Gen`) as inclusive [VerseId] ranges. */
object OsisRef {
    /**
     * The range covered by [ref], or null when it names nothing in the canon. A reference may be a list separated
     * by spaces or commas; the result then spans from the first start to the last end. A whole chapter covers
     * the chapter's introduction (verse 0) and all its verses; a whole book, everything in it.
     */
    fun parse(ref: String): Pair<VerseId, VerseId>? {
        val ranges = ref.split(' ', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull(::parseOne)
        if (ranges.isEmpty()) return null
        return ranges.minOf { it.first.value }.let(::VerseId) to ranges.maxOf { it.second.value }.let(::VerseId)
    }

    private fun parseOne(part: String): Pair<VerseId, VerseId>? {
        val clean = part.substringBefore('!').substringBefore('@')
        val dash = clean.indexOf('-')
        if (dash < 0) return single(clean)?.let { it.first to it.second }
        val from = single(clean.substring(0, dash)) ?: return null
        val tail = clean.substring(dash + 1)
        // "Gen.1.1-5" and "Gen.1.1-2.3" borrow the missing parts from the start.
        val to = single(tail) ?: borrow(clean.substring(0, dash), tail) ?: return null
        return from.first to to.second
    }

    private fun borrow(from: String, tail: String): Pair<VerseId, VerseId>? {
        val parts = from.split('.')
        val nums = tail.split('.')
        if (nums.any { it.toIntOrNull() == null } || parts.size < 2) return null
        val book = parts[0]
        return when (nums.size) {
            1 -> single("$book.${if (parts.size >= 3) parts[1] + "." else ""}${nums[0]}")
            2 -> single("$book.${nums[0]}.${nums[1]}")
            else -> null
        }
    }

    private fun single(s: String): Pair<VerseId, VerseId>? {
        val p = s.split('.')
        val book = Canon.osis(p[0])?.id ?: return null
        val chapter = p.getOrNull(1)?.let { it.toIntOrNull() ?: return null }
        val verse = p.getOrNull(2)?.let { it.toIntOrNull() ?: return null }
        return when {
            chapter == null -> VerseId.of(book, 0, 0) to VerseId.of(book, 999, 999)
            verse == null -> VerseId.of(book, chapter, 0) to VerseId.of(book, chapter, VerseId.END_OF_CHAPTER)
            else -> VerseId.of(book, chapter, verse).let { it to it }
        }
    }
}
