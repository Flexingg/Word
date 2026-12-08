package app.word.core.model.catechism

/** One question and answer as written in a catechism file; [answer] is Markdown (the notes dialect). */
data class CatechismItemDraft(val number: Int, val question: String, val answer: String)

/**
 * What a Markdown file held. [title] is empty and [items] may be empty for a file that is not a catechism; the
 * caller decides what to do with that and reports [items].size to the user ("an unrecognised file imports what it can").
 */
data class ParsedCatechism(
    val title: String,
    val description: String,
    val items: List<CatechismItemDraft>,
    /** Items whose heading had no number (they were numbered in order). */
    val unnumbered: Int = 0,
)

/** Caps from docs/catechism.md. The app trims to them before writing locally or to the cloud. */
object CatechismCaps {
    const val TITLE = 200
    const val DESCRIPTION = 4000
    const val ITEMS = 500
    const val QUESTION = 1000
    const val ANSWER = 8000
}

/**
 * The catechism Markdown format (docs/catechism.md):
 *
 * ```
 * # Westminster Shorter Catechism
 * Optional description.
 *
 * ## 1. What is the chief end of man?
 * Man's chief end is to glorify God (1 Cor 10:31)...
 * ```
 *
 * `#` is the title; each `## <number>. <question>` starts an item and its body is the answer. The number is
 * optional (items without one are numbered in order, one after the previous). Headings inside fenced code are text.
 */
object CatechismMarkdown {
    private val TITLE = Regex("^#\\s+(.*?)\\s*#*\\s*$")
    private val ITEM = Regex("^##\\s+(.*?)\\s*#*\\s*$")
    // "1. Q", "1) Q", "Q1. Q", "12: Q": the number and its separator, then the question.
    private val NUMBERED = Regex("^[Qq]?(\\d{1,4})\\s*[.):]\\s*(.*)$")

    fun parse(markdown: String): ParsedCatechism {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').removePrefix("﻿").split('\n')
        var title: String? = null
        val description = StringBuilder()
        val items = ArrayList<CatechismItemDraft>()
        var unnumbered = 0
        var inFence = false
        var question: String? = null
        var number = 0
        val body = StringBuilder()
        var last = 0

        fun finish() {
            val q = question ?: return
            items += CatechismItemDraft(number, q, body.toString().trim())
            last = number
            question = null
            body.setLength(0)
        }

        for (line in lines) {
            val fence = line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")
            if (fence) inFence = !inFence
            if (!inFence && !fence) {
                val item = ITEM.matchEntire(line)
                if (item != null && !line.startsWith("###")) {
                    finish()
                    val heading = item.groupValues[1]
                    val m = NUMBERED.matchEntire(heading)
                    if (m != null) {
                        number = m.groupValues[1].toInt()
                        question = m.groupValues[2].trim().ifEmpty { "Question $number" }
                    } else {
                        number = last + 1
                        unnumbered++
                        question = heading.trim().ifEmpty { "Question $number" }
                    }
                    continue
                }
                val t = TITLE.matchEntire(line)
                if (t != null && title == null && question == null && !line.startsWith("##")) {
                    title = t.groupValues[1].trim()
                    continue
                }
            }
            if (question != null) body.append(line).append('\n') else if (title != null || items.isEmpty()) description.append(line).append('\n')
        }
        finish()
        return ParsedCatechism(title.orEmpty(), description.toString().trim(), items, unnumbered)
    }

    /** The Markdown of a catechism; [parse] reads it back to the same title, description, numbers, questions and answers. */
    fun export(title: String, description: String, items: List<CatechismItemDraft>): String = buildString {
        append("# ").append(title.trim().oneLine()).append('\n')
        val d = description.trim()
        if (d.isNotEmpty()) append(d).append('\n')
        for (i in items.sortedBy { it.number }) {
            append('\n')
            append("## ").append(i.number).append(". ").append(i.question.trim().oneLine()).append('\n')
            val a = i.answer.trim()
            if (a.isNotEmpty()) append(a).append('\n')
        }
    }

    private fun String.oneLine() = replace(Regex("\\s*\\n\\s*"), " ")
}
