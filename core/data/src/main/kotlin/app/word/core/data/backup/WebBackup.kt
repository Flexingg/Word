package app.word.core.data.backup

import app.word.core.model.BibleRef
import app.word.core.model.HighlightColor
import app.word.core.model.VerseId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * Reads the backup written by the WordWideWeb web app (js/backup-restore.js, version "1.0").
 * Only highlights and notes map cleanly onto Word:
 *  - `data.highlights`: `{"John 3.md.json": {"v-16": "hl-yellow", "v-16-w-3": "hl-red"}}`. Verse-level entries
 *    become highlights; word-level entries (`-w-`) have no equivalent (Word highlights whole verses) and are skipped.
 *  - `data.notes`: `{"John 3": "text"}` become chapter notes tagged `imported`.
 * Settings, history, plans and statistics use different shapes and are not imported.
 */
object WebBackup {
    data class Highlight(val verse: VerseId, val color: HighlightColor)
    data class ChapterNote(val id: String, val book: Int, val chapter: Int, val text: String)
    data class Parsed(
        val highlights: List<Highlight>,
        val notes: List<ChapterNote>,
        val skippedWordHighlights: Int,
        val unresolved: Int,
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** [resolve] turns a chapter label such as "John 3" or "1 John 2" into a [BibleRef] (use ReferenceParser.parse). */
    fun parse(text: String, resolve: (String) -> BibleRef?): Parsed {
        val data = json.parseToJsonElement(text).jsonObject["data"]?.jsonObject ?: return Parsed(emptyList(), emptyList(), 0, 0)
        val highlights = ArrayList<Highlight>()
        val notes = ArrayList<ChapterNote>()
        var skipped = 0
        var unresolved = 0

        (data["highlights"] as? JsonObject)?.forEach { (key, value) ->
            val label = key.removeSuffix(".json").removeSuffix(".md")
            val ref = resolve(label)?.takeIf { it.verseStart == null }
            val map = value as? JsonObject
            if (ref == null || map == null) { unresolved++; return@forEach }
            for ((id, v) in map) {
                val color = (v as? JsonPrimitive)?.contentOrNull ?: continue
                val m = VERSE_ID.matchEntire(id)
                if (m == null) { if (id.contains("-w-")) skipped++; continue }
                highlights += Highlight(VerseId.of(ref.book, ref.chapter, m.groupValues[1].toInt()), mapColor(color))
            }
        }
        (data["notes"] as? JsonObject)?.forEach { (key, value) ->
            val body = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (body.isEmpty()) return@forEach
            val ref = resolve(key)?.takeIf { it.verseStart == null }
            if (ref == null) { unresolved++; return@forEach }
            // Stable id so importing the same file twice merges instead of duplicating.
            val id = UUID.nameUUIDFromBytes("wordwideweb:$key".toByteArray()).toString()
            notes += ChapterNote(id, ref.book, ref.chapter, body)
        }
        return Parsed(highlights, notes, skipped, unresolved)
    }

    private val VERSE_ID = Regex("^v-(\\d{1,3})$")

    fun mapColor(webClass: String): HighlightColor =
        HighlightColor.fromId(webClass.removePrefix("hl-")) ?: HighlightColor.YELLOW
}
