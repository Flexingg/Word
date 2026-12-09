package app.word.core.circles

import app.word.core.model.BibleRef
import app.word.core.model.ChapterRef
import app.word.core.model.VerseId

/** Pure helpers for notes, studies, plans together, the highlights layer and follow-me. */
object Extras {
    fun journalId(day: String) = "journal-$day"
    fun meetingId(studyId: String, day: String) = "meeting-$studyId-$day"
    fun reflectionId(uid: String, day: Int) = "${uid}_$day"

    /** A leader's follow state counts as live within 2 h (the window the rules use to let others take over). */
    const val FOLLOW_STALE_MS = 2 * 3_600_000L
    const val FOLLOW_THROTTLE_MS = 2_000L

    fun followLive(f: FollowState?, nowMs: Long): Boolean = f != null && (f.at == null || nowMs - f.at < FOLLOW_STALE_MS)

    /** Where a follower's reader should jump: the leader's verse, else the first verse of the leader's range. */
    fun followTarget(f: FollowState): Triple<Int, Int, Int> {
        val v = VerseId(f.verse ?: f.range?.start ?: 1_001_001)
        return Triple(v.book, v.chapter, v.verse.coerceAtLeast(1))
    }

    /** Where a follower's book reader should jump when leading inside an imported book, or null. */
    fun followBookTarget(f: FollowState): Triple<String, Int, Int>? {
        val bid = f.bookId?.takeIf { it.isNotBlank() } ?: return null
        val sec = f.section ?: return null
        return Triple(bid, sec, f.block ?: 0)
    }

    /** One plan day as the contract's `"start-end;start-end"` string, one whole-chapter range per chapter. */
    fun encodeDay(chapters: List<ChapterRef>): String =
        chapters.joinToString(";") { "${VerseId.of(it.book, it.chapter, 1).value}-${VerseId.of(it.book, it.chapter, VerseId.END_OF_CHAPTER).value}" }

    fun decodeDay(s: String): List<VerseRange> = s.split(';').filter { it.isNotBlank() }.mapNotNull { part ->
        val a = part.substringBefore('-').toIntOrNull()
        val b = part.substringAfter('-', "").toIntOrNull()
        if (a != null && b != null) VerseRange(a, b) else null
    }

    /** The chapters a day string covers, in order. */
    fun dayChapters(s: String): List<ChapterRef> = decodeDay(s).map { ChapterRef(it.book, it.chapter) }.distinct()

    /** The chapters of a verse range (a range inside one book; capped so a bad range cannot explode). */
    fun chaptersOf(r: VerseRange): List<ChapterRef> {
        val a = VerseId(r.start); val b = VerseId(r.end)
        if (a.book != b.book) return listOf(ChapterRef(a.book, a.chapter))
        return (a.chapter..minOf(b.chapter, a.chapter + 39)).map { ChapterRef(a.book, it) }
    }

    sealed interface Standing {
        data object CaughtUp : Standing
        data class Behind(val days: Int) : Standing
        data object NotStarted : Standing
        data object Finished : Standing
    }

    /** [done] = highest completed day (0 for none); [today] = today's day number of the plan (may be < 1 or > [total]). */
    fun standing(done: Int, today: Int, total: Int): Standing = when {
        total > 0 && done >= total -> Standing.Finished
        today < 1 -> Standing.NotStarted
        else -> minOf(today, total).let { due -> if (done >= due) Standing.CaughtUp else Standing.Behind(due - done) }
    }

    fun standingLabel(s: Standing): String = when (s) {
        Standing.Finished -> "Finished"
        Standing.CaughtUp -> "Caught up"
        Standing.NotStarted -> "Starts soon"
        is Standing.Behind -> if (s.days == 1) "1 day behind" else "${s.days} days behind"
    }

    const val LAYER_MAX_ITEMS = 3000
    const val MARGIN_MAX = 280
    const val MARGIN_MAX_ENTRIES = 500

    /** The contract's `items` map: `"<start>-<end>"` to colour name, at most 3000 entries. */
    fun layerItems(ranges: List<Triple<Int, Int, String>>): Map<String, String> =
        ranges.take(LAYER_MAX_ITEMS).associate { (s, e, c) -> "$s-$e" to c }

    fun parseLayerItems(items: Map<String, String>): List<Pair<VerseRange, String>> = items.mapNotNull { (k, color) ->
        val a = k.substringBefore('-').toIntOrNull(); val b = k.substringAfter('-', "").toIntOrNull()
        if (a != null && b != null) VerseRange(a, b) to color else null
    }

    data class BookLayerSpan(val section: Int, val blockStart: Int, val blockEnd: Int, val color: String)

    /** Encodes `(section, blockStart, blockEnd)` -> colorId as `"section:start-end"` (max 3000 entries). */
    fun bookLayerItems(ranges: List<Pair<Triple<Int, Int, Int>, String>>): Map<String, String> =
        ranges.take(LAYER_MAX_ITEMS).associate { (pos, color) -> "${pos.first}:${pos.second}-${pos.third}" to color }

    fun parseBookLayerItems(items: Map<String, String>): List<BookLayerSpan> = items.mapNotNull { (k, color) ->
        val sec = k.substringBefore(':', "").toIntOrNull() ?: return@mapNotNull null
        val rest = k.substringAfter(':', "")
        val a = rest.substringBefore('-', "").toIntOrNull()
        val b = rest.substringAfter('-', "").toIntOrNull()
        if (a != null && b != null) BookLayerSpan(sec, a, b, color) else null
    }

    /** Margin notes trimmed to the contract caps (280 characters each, 500 entries). */
    fun layerMargin(notes: Map<Int, String>): Map<String, String> =
        notes.entries.take(MARGIN_MAX_ENTRIES).associate { it.key.toString() to it.value.trim().take(MARGIN_MAX) }.filterValues { it.isNotEmpty() }

    /** Stable per-person colour slot, from the member's position in the circle's member list. */
    val PERSON_COLORS = listOf("yellow", "green", "blue", "red", "purple", "orange")
    fun personColor(uid: String, members: List<String>): String = PERSON_COLORS[members.indexOf(uid).coerceAtLeast(0) % PERSON_COLORS.size]

    /** The label of a verse range given a book-name lookup ("John 3:16-18", "John 3", "Romans 1:1-2:5"). */
    fun rangeLabel(r: VerseRange, bookName: (Int) -> String): String {
        val a = VerseId(r.start); val b = VerseId(r.end)
        val name = bookName(a.book)
        val wholeChapter = a.verse <= 1 && (b.verse >= 999 || b.verse == 0)
        return when {
            a.book == b.book && a.chapter == b.chapter -> when {
                wholeChapter -> "$name ${a.chapter}"
                a.verse == b.verse || b.verse == 0 -> "$name ${a.chapter}:${a.verse}"
                else -> "$name ${a.chapter}:${a.verse}-${b.verse}"
            }
            a.book == b.book -> if (wholeChapter && a.verse <= 1) "$name ${a.chapter}-${b.chapter}" else "$name ${a.chapter}:${a.verse}-${b.chapter}:${b.verse}"
            else -> "$name ${a.chapter}:${a.verse} - ${bookName(b.book)} ${b.chapter}:${b.verse}"
        }
    }

    /**
     * The new `order` for the question at [i] after moving it one step ([up] or down): halfway between its new
     * neighbours, or one past the end. Null when it cannot move. [orders] are the current orders in display order.
     */
    fun moveOrder(orders: List<Double>, i: Int, up: Boolean): Double? {
        if (i !in orders.indices) return null
        return if (up) {
            if (i == 0) null else if (i == 1) orders[0] - 1.0 else (orders[i - 2] + orders[i - 1]) / 2.0
        } else {
            if (i == orders.lastIndex) null else if (i == orders.size - 2) orders[i + 1] + 1.0 else (orders[i + 1] + orders[i + 2]) / 2.0
        }
    }

    /** A typed passage as a verse range: a whole chapter (or run of chapters) covers verse 1 to the end marker. */
    fun refToRange(r: BibleRef): VerseRange {
        val start = VerseId.of(r.book, r.chapter, r.verseStart ?: 1).value
        val end = when {
            r.verseStart == null -> VerseId.of(r.book, r.lastChapter, VerseId.END_OF_CHAPTER).value
            r.endChapter != null -> VerseId.of(r.book, r.endChapter!!, r.verseEnd ?: VerseId.END_OF_CHAPTER).value
            else -> VerseId.of(r.book, r.chapter, r.verseEnd ?: r.verseStart!!).value
        }
        return VerseRange(start, maxOf(start, end))
    }

    /** "Genesis 1-3, Matthew 1" from a plan day string. */
    fun dayLabel(day: String, bookName: (Int) -> String): String {
        class Part(val book: Int, val from: Int, var to: Int)
        val parts = ArrayList<Part>()
        for (c in dayChapters(day)) {
            val last = parts.lastOrNull()
            if (last != null && last.book == c.book && last.to + 1 == c.chapter) last.to = c.chapter else parts += Part(c.book, c.chapter, c.chapter)
        }
        return parts.joinToString(", ") { "${bookName(it.book)} ${if (it.from == it.to) it.from.toString() else "${it.from}-${it.to}"}" }
    }

    /** Today's day number of a plan that started on [startDate] (ISO), 1 on the start day itself. */
    fun planDayNumber(startDate: String, today: java.time.LocalDate): Int {
        val start = runCatching { java.time.LocalDate.parse(startDate) }.getOrNull() ?: return 0
        return (java.time.temporal.ChronoUnit.DAYS.between(start, today) + 1).toInt()
    }
}
