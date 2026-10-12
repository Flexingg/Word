package app.word.core.media

import app.word.core.model.ChapterRef

/** One queued chapter plus the chapters without audio that were skipped just before it. */
data class QueueEntry(val chapter: ChapterRef, val skippedBefore: List<ChapterRef> = emptyList())

data class QueueWindow(val entries: List<QueueEntry>, val startIndex: Int)

/**
 * Builds chapter queues in canonical order, crossing book boundaries and skipping chapters without audio.
 * [chapterCounts] is indexed by book id - 1 (66 entries).
 */
class ChapterQueue(
    private val chapterCounts: List<Int>,
    private val hasAudio: (ChapterRef) -> Boolean,
) {
    private fun next(c: ChapterRef): ChapterRef? = when {
        c.chapter < chapterCounts.getOrElse(c.book - 1) { 0 } -> ChapterRef(c.book, c.chapter + 1)
        c.book < chapterCounts.size -> ChapterRef(c.book + 1, 1)
        else -> null
    }

    private fun previous(c: ChapterRef): ChapterRef? = when {
        c.chapter > 1 -> ChapterRef(c.book, c.chapter - 1)
        c.book > 1 -> ChapterRef(c.book - 1, chapterCounts.getOrElse(c.book - 2) { 1 })
        else -> null
    }

    /** Up to [count] playable chapters after [from] (exclusive). */
    fun following(from: ChapterRef, count: Int): List<QueueEntry> {
        val out = ArrayList<QueueEntry>()
        var cur = from
        var skipped = ArrayList<ChapterRef>()
        while (out.size < count) {
            cur = next(cur) ?: break
            if (hasAudio(cur)) {
                out += QueueEntry(cur, skipped)
                skipped = ArrayList()
            } else {
                skipped += cur
            }
        }
        return out
    }

    /** Up to [count] playable chapters before [from] (exclusive), in playback order (earliest first). */
    fun preceding(from: ChapterRef, count: Int): List<QueueEntry> {
        val out = ArrayList<QueueEntry>()
        var cur = from
        while (out.size < count) {
            cur = previous(cur) ?: break
            if (hasAudio(cur)) out.add(0, QueueEntry(cur))
        }
        return out
    }

    /** A sliding window around [start]: [before] chapters back and [after] forward. */
    fun window(start: ChapterRef, before: Int = 1, after: Int = 20): QueueWindow {
        val back = preceding(start, before)
        return QueueWindow(back + QueueEntry(start) + following(start, after), back.size)
    }

    companion object {
        /** `[Galatians 1, Galatians 2, ..., Galatians 6]` -> `Galatians 1-6`; groups consecutive chapters per book. */
        fun describe(chapters: List<ChapterRef>, bookName: (Int) -> String): String {
            if (chapters.isEmpty()) return ""
            val parts = ArrayList<String>()
            var i = 0
            while (i < chapters.size) {
                var j = i
                while (j + 1 < chapters.size && chapters[j + 1].book == chapters[i].book &&
                    chapters[j + 1].chapter == chapters[j].chapter + 1
                ) j++
                val name = bookName(chapters[i].book)
                parts += if (j == i) "$name ${chapters[i].chapter}" else "$name ${chapters[i].chapter}–${chapters[j].chapter}"
                i = j + 1
            }
            return parts.joinToString(", ")
        }
    }
}

/**
 * Estimates where a verse starts inside a chapter recording, proportionally by character count.
 * APPROXIMATE: speech pace varies by verse, so this can be off by several seconds. Exact verse timings
 * (forced alignment) arrive in Phase 8 and will replace this.
 */
object ApproxVerseOffset {
    /** [verseTexts] in order; [index] is the zero-based verse to start at. */
    fun offsetMs(verseTexts: List<String>, index: Int, durationMs: Long): Long {
        if (durationMs <= 0 || index <= 0 || verseTexts.isEmpty()) return 0
        val total = verseTexts.sumOf { it.length + 1 }
        if (total == 0) return 0
        val before = verseTexts.take(index.coerceAtMost(verseTexts.size)).sumOf { it.length + 1 }
        return (durationMs * before.toDouble() / total).toLong().coerceIn(0, durationMs)
    }
}
