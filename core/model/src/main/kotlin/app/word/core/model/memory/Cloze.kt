package app.word.core.model.memory

import java.util.Random

/**
 * One piece of a verse as shown while memorizing. [text] is what the verse really says. When [hidden], the learner
 * sees [hint] instead (blanks, or the first letter at the last stage) until they reveal it.
 */
data class ClozePart(val text: String, val hidden: Boolean = false, val hint: String = text)

/**
 * Progressive cloze: the more mature a card, the more of its verse is hidden.
 *
 * - stage 0: the whole verse is shown (read it)
 * - stages 1..3: about 20%, 50% and 80% of the words are hidden
 * - stage 4: every word shows only its first letter (recite it)
 *
 * Which words go is decided once per card: the words are ranked by a seeded shuffle that puts little words (the, and,
 * of...) last, and a stage hides the first N of that ranking. So a card always shows the same blanks, and each stage
 * hides everything the stage before it did. Punctuation, spaces and numbers' separators always stay visible.
 */
object ProgressiveCloze {
    const val MIN_STAGE = 0
    const val MAX_STAGE = 4

    /** Share of words hidden at stages 0..3; stage 4 hides all (down to the first letter). */
    private val HIDDEN_SHARE = doubleArrayOf(0.0, 0.2, 0.5, 0.8, 1.0)

    /**
     * Stability (in days) a Good or Easy review must reach to leave stage `i` for the next one: a card is ready for
     * harder blanks once its memory is expected to last this long.
     */
    private val STABILITY_TO_ADVANCE = doubleArrayOf(2.0, 5.0, 12.0, 25.0)

    /** The stage after a review: Again drops one, Good/Easy climb one when the new [stability] is high enough, Hard stays. */
    fun nextStage(stage: Int, rating: ReviewRating, stability: Double): Int {
        val current = stage.coerceIn(MIN_STAGE, MAX_STAGE)
        return when (rating) {
            ReviewRating.AGAIN -> (current - 1).coerceAtLeast(MIN_STAGE)
            ReviewRating.HARD -> current
            ReviewRating.GOOD, ReviewRating.EASY ->
                if (current < MAX_STAGE && stability >= STABILITY_TO_ADVANCE[current]) current + 1 else current
        }
    }

    fun stageLabel(stage: Int): String = when (stage) {
        0 -> "Read"
        1 -> "Few blanks"
        2 -> "Half hidden"
        3 -> "Mostly hidden"
        else -> "Recite"
    }

    /** Splits [text] into words and the punctuation and spaces between them, hiding words for [stage]. */
    fun render(text: String, stage: Int, seed: String): List<ClozePart> = render(text, stage, seed, emptyList())

    /**
     * Like [render], but a word that overlaps one of the [keep] ranges (character offsets into [text]) is never hidden
     * and does not count towards the share of hidden words: the stages apply to the remaining words. A catechism
     * answer keeps its Bible references visible this way.
     */
    fun render(text: String, stage: Int, seed: String, keep: List<IntRange>): List<ClozePart> {
        val pieces = split(text)
        val words = pieces.filter { it.isWord && keep.none { k -> it.start <= k.last && k.first < it.start + it.text.length } }
        val hide = hiddenWords(words.map { it.text }, stage.coerceIn(MIN_STAGE, MAX_STAGE), seed)
        val hidden = hide.map { words[it] }.toSet()
        return pieces.map { p ->
            if (p in hidden) ClozePart(p.text, hidden = true, hint = hint(p.text, stage)) else ClozePart(p.text)
        }
    }

    /** Indices (into the words of the verse) hidden at [stage]. */
    internal fun hiddenWords(words: List<String>, stage: Int, seed: String): Set<Int> {
        if (stage <= 0 || words.isEmpty()) return emptySet()
        val count = if (stage >= MAX_STAGE) words.size else
            Math.round(words.size * HIDDEN_SHARE[stage]).toInt().coerceIn(1, words.size)
        return ranking(words, seed).take(count).toSet()
    }

    /** Word indices from first-to-hide to last-to-hide: content words in a seeded random order, then little words. */
    private fun ranking(words: List<String>, seed: String): List<Int> {
        val random = Random(fnv1a(seed))
        val order = words.indices.shuffled(random)
        val (little, content) = order.partition { words[it].lowercase().trim('\'', '’') in LITTLE_WORDS }
        return content + little
    }

    private fun hint(word: String, stage: Int): String =
        if (stage >= MAX_STAGE) word.first() + "_".repeat((word.length - 1).coerceIn(1, MAX_BLANK))
        else "_".repeat(word.length.coerceIn(2, MAX_BLANK))

    private const val MAX_BLANK = 8

    // ----- tokenizing ----------------------------------------------------------------------------------------------

    private class Piece(val text: String, val isWord: Boolean, val start: Int)

    /** Words are runs of letters and digits that may contain an inner apostrophe or hyphen (God's, well-known). */
    private fun split(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        var i = 0
        while (i < text.length) {
            val start = i
            if (text[i].isLetterOrDigit()) {
                while (i < text.length && (text[i].isLetterOrDigit() || (isInnerMark(text[i]) && i + 1 < text.length && text[i + 1].isLetterOrDigit() && i > start))) i++
                out += Piece(text.substring(start, i), true, start)
            } else {
                while (i < text.length && !text[i].isLetterOrDigit()) i++
                out += Piece(text.substring(start, i), false, start)
            }
        }
        return out
    }

    private fun isInnerMark(c: Char) = c == '\'' || c == '’' || c == '-'

    /** Stable across platforms and releases (String.hashCode is too, but a 64-bit seed shuffles better). */
    private fun fnv1a(s: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (c in s) { h = (h xor c.code.toLong()) * 0x100000001b3L }
        return h
    }

    /** Words too small to be worth memorizing the blank of; they are hidden last. */
    private val LITTLE_WORDS = setOf(
        "a", "an", "the", "and", "or", "but", "nor", "of", "to", "in", "on", "at", "by", "for", "from", "with", "as",
        "is", "are", "was", "were", "be", "been", "am", "it", "its", "he", "she", "they", "them", "we", "you", "i",
        "his", "her", "their", "our", "your", "my", "me", "him", "us", "that", "this", "these", "those", "who", "whom",
        "which", "so", "if", "then", "than", "do", "does", "did", "not", "no", "will", "shall", "have", "has", "had",
        "may", "can", "upon", "unto", "into", "out", "up", "all", "also", "there", "when", "what", "how",
    )
}
