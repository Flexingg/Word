package app.word.core.database.user

/** Splits and replaces overlapping paragraph-range highlights cleanly inside a single book section. */
object BookHighlightMath {
    class Change(val deleteIds: List<Long>, val insert: List<BookHighlightEntity>)

    fun apply(
        existing: List<BookHighlightEntity>,
        bookId: String,
        section: Int,
        start: Int,
        end: Int,
        color: String?,
        now: Long,
    ): Change {
        val s = minOf(start, end)
        val e = maxOf(start, end)
        val deleteIds = ArrayList<Long>()
        val kept = ArrayList<BookHighlightEntity>()

        for (h in existing) {
            if (h.bookId != bookId || h.section != section || h.blockEnd < s || h.blockStart > e) continue
            deleteIds += h.id
            if (h.blockStart < s) {
                kept += BookHighlightEntity(
                    bookId = bookId,
                    section = section,
                    blockStart = h.blockStart,
                    blockEnd = s - 1,
                    color = h.color,
                    created = h.created,
                    updated = now,
                )
            }
            if (h.blockEnd > e) {
                kept += BookHighlightEntity(
                    bookId = bookId,
                    section = section,
                    blockStart = e + 1,
                    blockEnd = h.blockEnd,
                    color = h.color,
                    created = h.created,
                    updated = now,
                )
            }
        }
        if (color != null) {
            kept += BookHighlightEntity(
                bookId = bookId,
                section = section,
                blockStart = s,
                blockEnd = e,
                color = color,
                created = now,
                updated = now,
            )
        }
        return Change(deleteIds, kept.sortedBy { it.blockStart })
    }
}
