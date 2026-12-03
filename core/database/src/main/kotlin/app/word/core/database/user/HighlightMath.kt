package app.word.core.database.user

/** Result of applying a colour to a verse range: rows to delete and rows to insert (new id = 0). */
data class HighlightChange(val deleteIds: List<Long>, val insert: List<HighlightEntity>)

/** Pure overlap handling for whole-verse highlights: the last colour applied to a verse wins. */
object HighlightMath {
    /**
     * Applies [color] (or clears when null) to [start]..[end]. Existing ranges that overlap are trimmed or split
     * so highlights never overlap each other. The left part of a split keeps its cloud id, the right part is new.
     */
    fun apply(existing: List<HighlightEntity>, start: Int, end: Int, color: String?, now: Long): HighlightChange {
        val delete = ArrayList<Long>()
        val insert = ArrayList<HighlightEntity>()
        for (h in existing) {
            if (h.verseEnd < start || h.verseStart > end) continue
            delete += h.id
            if (h.verseStart < start) insert += h.copy(id = 0, verseEnd = start - 1, updated = now)
            if (h.verseEnd > end) insert += h.copy(id = 0, verseStart = end + 1, updated = now, uuid = java.util.UUID.randomUUID().toString())
        }
        if (color != null) insert += HighlightEntity(0, start, end, color, now, now)
        return HighlightChange(delete, insert)
    }
}
