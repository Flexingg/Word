package app.word.feature.plans

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.ui.graphics.vector.ImageVector
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import app.word.core.model.plans.Plan
import app.word.core.model.plans.PlanDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Maps the Material icon name stored in a plan to an icon, with a safe default. */
internal fun planIcon(name: String): ImageVector = when (name) {
    "menu_book" -> Icons.AutoMirrored.Outlined.MenuBook
    "auto_stories" -> Icons.Outlined.AutoStories
    "timeline" -> Icons.Outlined.Timeline
    "library_music" -> Icons.Outlined.LibraryMusic
    "event_repeat" -> Icons.Outlined.EventRepeat
    "edit_note" -> Icons.Outlined.EditNote
    else -> Icons.AutoMirrored.Outlined.MenuBook
}

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal fun formatDate(date: LocalDate): String = dateFormatter.format(date)

/** The DatePicker works in UTC milliseconds. */
internal fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun pickerMillisToDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

/** Number of days that actually have readings (rest and moved days are not counted). */
internal fun readingDays(plan: Plan): Int = plan.days.count { !it.isEmpty }

/** "365 days", or "260 readings over 52 weeks" for plans with rest days. */
internal fun lengthLabel(plan: Plan): String {
    val readings = readingDays(plan)
    val total = plan.totalDays
    return if (readings in 1 until total) {
        val weeks = (total + 6) / 7
        "$readings readings over $weeks weeks"
    } else {
        if (total == 1) "1 day" else "$total days"
    }
}

internal fun minutesLabel(minutes: Int?): String? = minutes?.let { "About $it min a day" }

/** Short text for a day's readings such as "John 3-4" or "Genesis 1-3, Matthew 1". */
internal fun dayReferenceText(day: PlanDay): String =
    if (day.isEmpty) "Rest day" else day.sections.joinToString(", ") { it.reference }

/** Every chapter of the given books, in canonical order. */
internal fun chaptersOfBooks(books: List<Book>, ids: Set<Int>): List<ChapterRef> =
    books.filter { it.id in ids }.sortedBy { it.id }.flatMap { b -> (1..b.chapterCount).map { ChapterRef(b.id, it) } }

/** Chapters from (startBook, startChapter) to (endBook, endChapter) inclusive; empty when the range is backwards. */
internal fun chaptersInRange(books: List<Book>, startBook: Int, startChapter: Int, endBook: Int, endChapter: Int): List<ChapterRef> {
    val out = ArrayList<ChapterRef>()
    for (b in books.sortedBy { it.id }) {
        if (b.id < startBook || b.id > endBook) continue
        val from = if (b.id == startBook) startChapter.coerceAtLeast(1) else 1
        val to = if (b.id == endBook) endChapter.coerceAtMost(b.chapterCount) else b.chapterCount
        for (c in from..to) out.add(ChapterRef(b.id, c))
    }
    return out
}
