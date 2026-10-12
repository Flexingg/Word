package app.word.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Parser for the compact `verses.tokens` JSON:
 * `"text"`, `["text","G1161"]`, `["text",null,1]` (supplied) and `[n]` (line break with flags n).
 */
object TokenParser {
    fun parse(json: String): List<Token> {
        if (json.isBlank()) return emptyList()
        val root = Json.parseToJsonElement(json) as? JsonArray ?: return emptyList()
        return root.mapNotNull(::element)
    }

    private fun element(e: JsonElement): Token? = when (e) {
        is JsonPrimitive -> if (e is JsonNull) null else e.contentOrNull?.let { Token.Text(it) }
        is JsonArray -> when {
            e.size == 1 -> (e[0] as? JsonPrimitive)?.intOrNull?.let { Token.Break(it) }
            e.size >= 2 -> {
                val text = (e[0] as? JsonPrimitive)?.contentOrNull
                if (text == null) null else {
                    val code = (e[1] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
                    val supplied = e.size > 2 && ((e[2] as? JsonPrimitive)?.intOrNull ?: 0) != 0
                    Token.Text(text, code, supplied)
                }
            }
            else -> null
        }
        else -> null
    }

    /**
     * Concatenates tokens the way `verses.text` is built (each break counts as one space).
     * Also useful to compute character ranges of tagged phrases.
     */
    fun plainText(tokens: List<Token>): String = buildString {
        for (t in tokens) when (t) {
            is Token.Text -> append(t.text)
            is Token.Break -> append(' ')
        }
    }

    /** Char ranges (within the plain text) of phrases tagged with [strongs] (leading spaces trimmed). */
    fun rangesOf(tokens: List<Token>, strongs: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var pos = 0
        for (t in tokens) when (t) {
            is Token.Text -> {
                if (t.strongs.equals(strongs, ignoreCase = true)) {
                    val lead = t.text.length - t.text.trimStart().length
                    val end = pos + t.text.trimEnd().length
                    if (end > pos + lead) out += (pos + lead) until end
                }
                pos += t.text.length
            }
            is Token.Break -> pos += 1
        }
        return out
    }
}
