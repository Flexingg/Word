package app.word.core.model

/**
 * A parsed scripture reference. [verseStart]/[verseEnd] are null for whole-chapter references.
 *
 * A reference can span chapters of one book: [endChapter] is the last chapter. `Genesis 1-9` is chapter 1 with
 * `endChapter = 9` and no verses; `John 3:16-4:2` is chapter 3, verse 16 to chapter [endChapter] 4, [verseEnd] 2.
 */
data class BibleRef(
    val book: Int,
    val chapter: Int,
    val verseStart: Int? = null,
    val verseEnd: Int? = null,
    val endChapter: Int? = null,
) {
    /** First verse id of the reference (verse 1 when whole chapter). */
    val startId: VerseId get() = VerseId.of(book, chapter, verseStart ?: 1)

    /** Last chapter touched (the same as [chapter] unless the reference spans chapters). */
    val lastChapter: Int get() = endChapter ?: chapter

    /** Number of chapters touched, 1 for an ordinary reference. */
    val chapterCount: Int get() = lastChapter - chapter + 1

    /** True when the reference covers more than one chapter. */
    val spansChapters: Boolean get() = endChapter != null && endChapter > chapter

    /**
     * Id of the last verse covered when the reference extends past its start, else null. Whole chapters end at
     * [VerseId.END_OF_CHAPTER].
     */
    val endId: VerseId?
        get() = when {
            endChapter != null && verseStart == null -> VerseId.of(book, endChapter, VerseId.END_OF_CHAPTER)
            endChapter != null -> VerseId.of(book, endChapter, verseEnd ?: VerseId.END_OF_CHAPTER)
            verseEnd != null -> VerseId.of(book, chapter, verseEnd)
            else -> null
        }
}

/**
 * Parses references such as "John 3:16", "jn 3:16-18", "1 Cor 13", "1co13:4", "Ps 23", "rom 8 28",
 * "Song of Songs 2:1". Pure Kotlin: the caller supplies the alias map (book alias -> book id, see
 * [normalizeAlias]) taken from `books.aliases`.
 */
class ReferenceParser(aliasToBook: Map<String, Int>) {

    private val aliases: Map<String, Int> = aliasToBook.entries
        .associate { normalizeAlias(it.key) to it.value }

    private val sortedAliases: List<Pair<String, Int>> = aliases.toList()

    /** Parses [input]; returns null when it is not a reference. A bare book name means chapter 1. */
    fun parse(input: String): BibleRef? {
        val s = input.trim().lowercase()
            .replace('–', '-').replace('—', '-')
            .replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        val m = PATTERN.matchEntire(s) ?: return null
        val bookPart = m.groupValues[1]
        val chapter = m.groupValues[2].toIntOrNull()
        val v1 = m.groupValues[3].toIntOrNull()
        val v2 = m.groupValues[4].toIntOrNull()
        val v3 = m.groupValues[5].toIntOrNull()

        val key = normalizeBookPart(bookPart)
        val book = aliases[key] ?: if (chapter != null) uniquePrefix(key) else null
        if (book == null) return null
        if (chapter == null) return BibleRef(book, 1)
        if (chapter == 0) return null
        // "Genesis 1-9": no verse, so the number after the dash is the last chapter.
        if (v1 == null) return BibleRef(book, chapter, endChapter = v2?.takeIf { it > chapter })
        if (v1 == 0) return null
        // "John 3:16-4:2": verse range running into a later chapter.
        if (v2 != null && v3 != null && v2 > chapter && v3 > 0) return BibleRef(book, chapter, v1, v3, endChapter = v2)
        val end = v2?.takeIf { it > v1 }
        return BibleRef(book, chapter, v1, end)
    }

    /**
     * Parses the target of a wikilink such as `John 3#16`, `John 3#16-18` or `John 3` (our export format).
     * Returns null if it is not a scripture reference.
     */
    fun parseWikilink(target: String): BibleRef? {
        val t = target.trim()
        val hash = t.indexOf('#')
        if (hash < 0) return parse(t)?.takeIf { it.verseStart == null && ENDS_WITH_DIGIT.containsMatchIn(t) }
        val headText = t.substring(0, hash).trim()
        if (!ENDS_WITH_DIGIT.containsMatchIn(headText)) return null
        val head = parse(headText) ?: return null
        if (head.verseStart != null) return null
        val m = VERSE_FRAGMENT.matchEntire(t.substring(hash + 1).trim()) ?: return null
        val v1 = m.groupValues[1].toInt()
        val v2 = m.groupValues[2].toIntOrNull()?.takeIf { it > v1 }
        return if (v1 == 0) null else BibleRef(head.book, head.chapter, v1, v2)
    }

    /**
     * Finds scripture references inside free text, e.g. "see John 3:16, Jn 3:16-18 and 1 Cor 13".
     * A reference is a book name or alias (matched exactly, longest first, so "in 3" is not Isaiah) directly
     * followed by `chapter`, `chapter:verse` or `chapter:verse-verse`. The range covers the whole match.
     */
    fun findReferences(text: String): List<Pair<IntRange, BibleRef>> {
        val out = ArrayList<Pair<IntRange, BibleRef>>()
        var searchFrom = 0
        for (m in NUMBERS.findAll(text)) {
            val numStart = m.range.first
            if (numStart < searchFrom) continue
            val book = bookBefore(text, numStart, searchFrom) ?: continue
            val chapter = m.groupValues[1].toInt()
            if (chapter == 0) continue
            val v1 = m.groupValues[2].toIntOrNull()
            if (v1 == 0) continue
            val second = m.groupValues[3].toIntOrNull()
            val endVerse = m.groupValues[4].toIntOrNull()
            val chapterEnd = m.groupValues[5].toIntOrNull()
            val ref = when {
                // "John 3:16-4:2"
                v1 != null && second != null && endVerse != null && second > chapter && endVerse > 0 ->
                    BibleRef(book.second, chapter, v1, endVerse, endChapter = second)
                // "Genesis 1-9"
                v1 == null && chapterEnd != null && chapterEnd > chapter ->
                    BibleRef(book.second, chapter, endChapter = chapterEnd)
                else -> BibleRef(book.second, chapter, v1, second?.takeIf { v1 != null && it > v1 })
            }
            // A reversed chapter range ("Genesis 9-1") keeps only its first chapter: end the match before the dash.
            val last = if (v1 == null && chapterEnd != null && ref.endChapter == null) numStart + m.groupValues[1].length - 1 else m.range.last
            out += (book.first..last) to ref
            searchFrom = last + 1
        }
        return out
    }

    /** Longest run of up to 5 words ending right before [numStart] that is a known book name. */
    private fun bookBefore(text: String, numStart: Int, lowerBound: Int): Pair<Int, Int>? {
        var end = numStart
        while (end > lowerBound && text[end - 1] == ' ') end--
        if (end <= lowerBound) return null
        // collect word starts walking backwards
        val starts = ArrayList<Int>()
        var i = end
        while (i > lowerBound && starts.size < 5) {
            var s = i
            while (s > lowerBound && !text[s - 1].isWhitespace()) s--
            starts += s
            i = s
            while (i > lowerBound && text[i - 1].isWhitespace()) i--
        }
        for (s0 in starts.asReversed()) { // longest candidate first
            var s = s0
            while (s < end && !text[s].isLetterOrDigit()) s++
            val cand = text.substring(s, end).trimEnd()
            if (cand.length < 2 || !cand.first().let { it.isLetter() || it.isDigit() }) continue
            if (cand.none { it.isLetter() }) continue
            val key = normalizeBookPart(cand.lowercase().replace(Regex("\\s+"), " "))
            aliases[key]?.let { return s to it }
        }
        return null
    }

    private fun uniquePrefix(key: String): Int? {
        if (key.length < 3) return null
        val ids = sortedAliases.filter { it.first.startsWith(key) }.map { it.second }.distinct()
        return ids.singleOrNull()
    }

    private fun normalizeBookPart(part: String): String {
        val words = part.trim().split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (words.size > 1) {
            ORDINALS[words[0].trimEnd('.')]?.let { words[0] = it.toString() }
        } else if (words.size == 1) {
            // "iijohn", "1john" style handled by alias map; also "ijohn"
            val w = words[0]
            for ((roman, n) in listOf("iii" to 3, "ii" to 2, "i" to 1)) {
                if (w.length > roman.length + 2 && w.startsWith(roman) && normalizeAlias(w) !in aliases) {
                    val cand = n.toString() + w.substring(roman.length)
                    if (cand in aliases) return cand
                }
            }
        }
        return normalizeAlias(words.joinToString(""))
    }

    companion object {
        /** Lowercases and strips spaces and dots so that "1 Cor.", "1cor" and "1Cor" collide. */
        fun normalizeAlias(s: String): String =
            s.lowercase().filter { !it.isWhitespace() && it != '.' }

        private val ORDINALS = mapOf(
            "i" to 1, "ii" to 2, "iii" to 3, "1st" to 1, "2nd" to 2, "3rd" to 3,
            "first" to 1, "second" to 2, "third" to 3,
        )

        // chapter, then either ":verse[-verse|-chapter:verse]" or "-lastChapter"
        private val NUMBERS = Regex(
            "(?<![\\d:])(\\d{1,3})(?:\\s*:\\s*(\\d{1,3})(?:\\s*[-\u2013\u2014]\\s*(\\d{1,3})(?:\\s*:\\s*(\\d{1,3}))?)?" +
                "|\\s*[-\u2013\u2014]\\s*(\\d{1,3}))?(?![\\d])",
        )
        private val VERSE_FRAGMENT = Regex("^(\\d{1,3})(?:\\s*[-\u2013]\\s*(\\d{1,3}))?$")
        private val ENDS_WITH_DIGIT = Regex("\\d$")

        // book part (optional leading digit/roman, words), chapter, verse, verse end
        private val PATTERN = Regex(
            "^((?:[1-3]\\s?)?[a-z][a-z.]*(?:\\s[a-z.]+)*)\\.?\\s*(?:(\\d{1,3})(?:\\s*[:.]\\s*|\\s+)?(\\d{1,3})?(?:\\s*-\\s*(\\d{1,3})(?:\\s*:\\s*(\\d{1,3}))?)?)?$",
        )

        /** Builds the alias map from a list of books. */
        fun aliasMap(books: List<Book>): Map<String, Int> = buildMap {
            for (b in books) {
                for (a in b.aliases + b.name + b.abbrev + b.osis) put(normalizeAlias(a), b.id)
            }
        }
    }
}
