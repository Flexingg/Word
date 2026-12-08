package app.word.core.model.catechism

import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser
import app.word.core.model.memory.ClozePart
import app.word.core.model.memory.ProgressiveCloze

/** A Bible reference found in an answer: where it is in [CatechismText.plain] of the answer, and what it points at. */
data class AnswerRef(val range: IntRange, val ref: BibleRef)

/** What a catechism card shows: the front line and the answer as cloze parts. */
object CatechismText {
    /** "Q1. What is the chief end of man?" */
    fun front(number: Int, question: String): String = "Q$number. ${question.trim()}"

    /**
     * The answer without Markdown marks, for the card back: emphasis, code ticks, quote and list markers go, and a
     * wikilink `[[Rom 3#23]]` becomes its label. Line breaks are kept as single spaces so cloze words flow.
     */
    fun plain(answerMd: String): String {
        var s = answerMd.replace(Regex("\\[\\[([^\\]|]*)\\|([^\\]]*)]]"), "$2")
            .replace(Regex("\\[\\[([^\\]]*)]]")) { it.groupValues[1].replace('#', ':') }
            .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        s = s.lines().joinToString(" ") { it.trim().replace(Regex("^(?:>\\s*|[-*+]\\s+|\\d+[.)]\\s+|#{1,6}\\s+)"), "") }
        s = s.replace(Regex("(\\*\\*|__|~~|`)"), "")
            .replace(Regex("(?<![\\w*])\\*(?=\\S)([^*]*?)(?<=\\S)\\*(?![\\w*])"), "$1")
            .replace(Regex("(?<![\\w_])_(?=\\S)([^_]*?)(?<=\\S)_(?![\\w_])"), "$1")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** The scripture references in [answerMd] (positions are in [plain]), found with [parser]. */
    fun references(answerMd: String, parser: ReferenceParser): List<AnswerRef> =
        parser.findReferences(plain(answerMd)).map { (range, ref) -> AnswerRef(range, ref) }

    /**
     * The card back at [stage] (0 to 4): the answer's words are hidden like a verse's, but words of a Bible
     * reference always stay visible as hints. Without a [parser] no reference is protected.
     */
    fun cloze(answerMd: String, stage: Int, seed: String, parser: ReferenceParser?): List<ClozePart> {
        val text = plain(answerMd)
        val keep = parser?.findReferences(text)?.map { it.first }.orEmpty()
        return ProgressiveCloze.render(text, stage, seed, keep)
    }
}
