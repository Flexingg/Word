package app.word.core.data

import android.content.Context
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceFormatter
import app.word.core.model.VerseId
import app.word.core.model.habit.VerseOfDay
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class VerseOfTheDay(val date: LocalDate, val label: String, val text: String, val ref: BibleRef) {
    /** "text" - Reference, for sharing. */
    val shareText: String get() = "“$text”\n— $label (BSB)"
}

/** The curated list in assets/verse_of_day.txt (about 365 references), one per calendar day. */
@Singleton
class VerseOfDayRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bible: BibleRepository,
) {
    private val refs: List<String> by lazy {
        VerseOfDay.parseList(context.assets.open("verse_of_day.txt").bufferedReader().use { it.readText() })
    }

    suspend fun forDate(date: LocalDate): VerseOfTheDay? {
        if (refs.isEmpty()) return null
        val parser = bible.referenceParser()
        // If an entry cannot be read (never the case for the bundled list), move on to the next one.
        for (step in 0 until 5) {
            val text = refs[(VerseOfDay.index(date, refs.size) + step) % refs.size]
            val ref = parser.parse(text) ?: continue
            val start = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
            val end = VerseId.of(ref.book, ref.chapter, ref.verseEnd ?: ref.verseStart ?: 1)
            val snippet = bible.snippet(start, end)
            if (snippet.text.isBlank()) continue
            return VerseOfTheDay(date, snippet.label, snippet.text, ref)
        }
        return null
    }
}
