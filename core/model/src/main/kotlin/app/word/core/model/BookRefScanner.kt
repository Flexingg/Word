package app.word.core.model

/** A Scripture citation detected inside imported prose, with half-open UTF-16 char bounds in the block's plain text. */
data class FoundBookBibleRef(
    val startOffset: Int,
    val endOffset: Int,
    val verseStart: Int,
    val verseEnd: Int,
    val ref: BibleRef,
)

/**
 * Scans plain prose paragraphs inside imported EPUB/TXT/Markdown books for Scripture citations while filtering
 * out common English false positives (times like "It is 5:30", phrases like "he 3 times", "a job 3 years ago").
 */
object BookRefScanner {
    private val TWO_LETTER_STOPWORDS = setOf(
        "is", "am", "he", "re", "so", "in", "co", "de", "la", "ne",
        "es", "ac", "ro", "ge", "ex", "le", "nu", "dt", "ru", "jb",
        "ec", "je", "da", "ho", "mc", "ti", "mt", "mk", "lk", "jn",
        "ga", "ep", "pp", "jd", "rv", "pr", "ob", "na", "hb", "zp",
        "hg", "zc", "ml",
    )

    private val PROSE_CHAPTER_ONLY_AMBIGUOUS = setOf(
        "job", "mark", "numbers", "song", "judges", "kings",
    )

    // Extracts trailing chapter/verse numeric run while leaving leading ordinal ("1 Cor.") attached to the book token.
    private val CHAPTER_TAIL = Regex(
        """\s+(\d{1,3}(?:\s*[:.]\s*\d{1,3}(?:\s*[-–—]\s*\d{1,3}(?:\s*:\s*\d{1,3})?)?|\s*[-–—]\s*\d{1,3})?)\s*$""",
    )

    fun scan(
        plainText: String,
        parser: ReferenceParser = StandardBibleAliases.parser,
    ): List<FoundBookBibleRef> {
        if (plainText.isBlank()) return emptyList()
        val rawMatches = parser.findReferences(plainText)
        if (rawMatches.isEmpty()) return emptyList()

        val out = ArrayList<FoundBookBibleRef>(rawMatches.size)
        for ((range, ref) in rawMatches) {
            val start = range.first
            val end = (range.last + 1).coerceAtMost(plainText.length)
            if (start < 0 || end <= start) continue

            val maxChapter = StandardBibleAliases.chapterCount(ref.book)
            if (maxChapter == 0 || ref.chapter <= 0 || ref.chapter > maxChapter) continue
            if (ref.endChapter != null && ref.endChapter > maxChapter) continue

            val snippet = plainText.substring(start, end)
            val tail = CHAPTER_TAIL.find(snippet) ?: continue
            val rawBook = snippet.substring(0, tail.range.first).trim()
            if (rawBook.isEmpty()) continue

            val hasPeriod = rawBook.endsWith('.')
            val firstChar = rawBook.firstOrNull { it.isLetter() } ?: rawBook.first()
            val startsLower = firstChar.isLowerCase()
            val normBook = ReferenceParser.normalizeAlias(rawBook)
            val isChapterOnly = ref.verseStart == null

            if (normBook in TWO_LETTER_STOPWORDS) {
                if (isChapterOnly) {
                    if (!hasPeriod || startsLower) continue
                } else {
                    if (startsLower) continue
                }
            } else if (isChapterOnly) {
                if (startsLower) continue
                if (normBook in PROSE_CHAPTER_ONLY_AMBIGUOUS && !isInsideParens(plainText, start, end)) continue
            }

            val verseStart = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1).value
            val lastChapter = ref.endChapter ?: ref.chapter
            val endVerseNum = when {
                ref.verseEnd != null -> ref.verseEnd
                ref.verseStart != null && ref.endChapter == null -> ref.verseStart
                else -> VerseId.END_OF_CHAPTER
            }
            val verseEnd = VerseId.of(ref.book, lastChapter, endVerseNum).value
            out += FoundBookBibleRef(
                startOffset = start,
                endOffset = end,
                verseStart = verseStart,
                verseEnd = verseEnd,
                ref = ref,
            )
        }
        return out
    }

    private fun isInsideParens(text: String, start: Int, end: Int): Boolean {
        var foundOpen = false
        var i = start - 1
        while (i >= 0) {
            when (text[i]) {
                '(' -> { foundOpen = true; break }
                ')', '\n' -> return false
            }
            i--
        }
        if (!foundOpen) return false
        var j = end
        while (j < text.length) {
            when (text[j]) {
                ')' -> return true
                '(', '\n' -> return false
            }
            j++
        }
        return false
    }
}
