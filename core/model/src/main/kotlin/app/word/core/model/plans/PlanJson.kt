package app.word.core.model.plans

import app.word.core.model.ChapterRef
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class PlanParseException(message: String) : Exception(message)

/**
 * Reads and writes the WordWideWeb plan format:
 * `{id, name, description, totalDays, startMode, icon, readings: [{day, sections: [{label, reference}]}]}`.
 * References are `Book c`, `Book c-c2` or `Book c:v-v2` (verses are ignored; plans work in whole chapters).
 */
object PlanJson {
    private val pretty = Json { prettyPrint = false }
    private val REF = Regex("""^(.+?)\s+(\d+)(?:\s*[-–]\s*(\d+))?(?::\d+(?:\s*[-–]\s*\d+)?)?$""")

    /** Chapters named by [reference]; [bookId] resolves a book name or abbreviation. Throws [PlanParseException]. */
    fun parseReference(reference: String, bookId: (String) -> Int?, maxChapter: (Int) -> Int = { Int.MAX_VALUE }): List<ChapterRef> {
        val out = ArrayList<ChapterRef>()
        for (part in reference.split(';')) {
            val text = part.trim()
            if (text.isEmpty()) continue
            val m = REF.matchEntire(text) ?: throw PlanParseException("Cannot read reference \"$text\"")
            val book = bookId(m.groupValues[1].trim()) ?: throw PlanParseException("Unknown book in \"$text\"")
            val c1 = m.groupValues[2].toInt()
            val c2 = m.groupValues[3].toIntOrNull() ?: c1
            if (c1 < 1 || c2 < c1 || c2 > maxChapter(book)) throw PlanParseException("Chapter out of range in \"$text\"")
            for (c in c1..c2) out += ChapterRef(book, c)
        }
        if (out.isEmpty()) throw PlanParseException("Empty reference")
        return out
    }

    fun parse(text: String, bookId: (String) -> Int?, maxChapter: (Int) -> Int = { Int.MAX_VALUE }, custom: Boolean = false): Plan {
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw PlanParseException("Invalid plan JSON: ${e.message}")
        }
        fun str(key: String, default: String? = null): String =
            (root[key] as? JsonPrimitive)?.contentOrNull ?: default ?: throw PlanParseException("Missing \"$key\"")
        val readings = (root["readings"] as? JsonArray) ?: throw PlanParseException("Missing \"readings\"")
        val days = readings.map { el ->
            val o = el.jsonObject
            val day = o["day"]?.jsonPrimitive?.intOrNull ?: throw PlanParseException("A reading has no day number")
            val sections = (o["sections"] as? JsonArray ?: JsonArray(emptyList())).map { s ->
                val so = s.jsonObject
                val ref = so["reference"]?.jsonPrimitive?.contentOrNull ?: throw PlanParseException("Day $day: section without reference")
                PlanSection(so["label"]?.jsonPrimitive?.contentOrNull ?: "", ref, parseReference(ref, bookId, maxChapter))
            }
            PlanDay(day, sections)
        }.sortedBy { it.day }
        days.forEachIndexed { i, d -> if (d.day != i + 1) throw PlanParseException("Days must be numbered 1..n without gaps (found ${d.day} at position ${i + 1})") }
        return Plan(
            id = str("id"),
            name = str("name"),
            description = str("description", ""),
            icon = str("icon", "menu_book"),
            days = days,
            startMode = str("startMode", "subscription"),
            custom = custom,
        )
    }

    fun encode(plan: Plan): String {
        val obj = buildJsonObject {
            put("id", plan.id)
            put("name", plan.name)
            put("description", plan.description)
            put("totalDays", plan.totalDays)
            put("startMode", plan.startMode)
            put("icon", plan.icon)
            put("readings", buildJsonArray {
                for (d in plan.days) add(buildJsonObject {
                    put("day", d.day)
                    put("sections", buildJsonArray {
                        for (s in d.sections) add(buildJsonObject { put("label", s.label); put("reference", s.reference) })
                    })
                })
            })
        }
        return pretty.encodeToString(JsonObject.serializer(), obj)
    }
}

/** "Genesis 1-3, Exodus 1" style text for chapter lists. */
object PlanReferences {
    /** Consecutive chapters of one book are joined: `[Gal 1, Gal 2, Gal 3]` -> `Galatians 1-3`. */
    fun describe(chapters: List<ChapterRef>, bookName: (Int) -> String): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var i = 0
        while (i < chapters.size) {
            var j = i
            while (j + 1 < chapters.size && chapters[j + 1].book == chapters[i].book &&
                chapters[j + 1].chapter == chapters[j].chapter + 1
            ) j++
            val name = bookName(chapters[i].book)
            out += chapters[i].book to if (j == i) "$name ${chapters[i].chapter}" else "$name ${chapters[i].chapter}-${chapters[j].chapter}"
            i = j + 1
        }
        return out
    }

    fun text(chapters: List<ChapterRef>, bookName: (Int) -> String): String =
        describe(chapters, bookName).joinToString(", ") { it.second }

    /** Builds a day's sections from chapters: one section per run of consecutive chapters, labelled by book. */
    fun sections(chapters: List<ChapterRef>, bookName: (Int) -> String): List<PlanSection> {
        val out = ArrayList<PlanSection>()
        var i = 0
        while (i < chapters.size) {
            var j = i
            while (j + 1 < chapters.size && chapters[j + 1].book == chapters[i].book &&
                chapters[j + 1].chapter == chapters[j].chapter + 1
            ) j++
            val run = chapters.subList(i, j + 1)
            val name = bookName(run[0].book)
            out += PlanSection(name, if (run.size == 1) "$name ${run[0].chapter}" else "$name ${run[0].chapter}-${run.last().chapter}", run.toList())
            i = j + 1
        }
        return out
    }
}
