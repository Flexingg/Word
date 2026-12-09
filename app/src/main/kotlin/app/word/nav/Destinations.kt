package app.word.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object Today
@Serializable data object Read
@Serializable data object Listen
@Serializable data object Notes
@Serializable data object Plans
/** The prayer list. Deep link: `word://prayer`. */
@Serializable data object Prayer
/** Deep link: `word://settings`. */
@Serializable data object Settings

/** Memory verses: today's review queue. Deep link: `word://memory`. */
@Serializable data object MemoryReview

/** Memory verses: every card, with search and reset. Deep link: `word://memory/deck`. */
@Serializable data object MemoryDeck

/** Catechisms: the list, with create and import. Deep link: `word://catechisms`. */
@Serializable data object Catechisms

/** One catechism with its questions. Deep link: `word://catechism/{catechismId}`. */
@Serializable data class CatechismDetail(val catechismId: String)

/** Recite mode for one catechism. */
@Serializable data class CatechismRecite(val catechismId: String)

/** The memory review queue narrowed to one catechism's cards. */
@Serializable data class CatechismReview(val catechismId: String)

/** Share a catechism with a circle, or (with [itemId]) set one of its questions as the circle's question of the week. */
@Serializable data class CatechismPublish(val catechismId: String, val itemId: String? = null)

/** Settings, Library: the sideloaded commentaries, translations and books. */
@Serializable data object Library

/** A book module (book, creed, document) from the library, opened at [section] and scrolled to [block]. */
@Serializable data class ModuleBook(val moduleId: String, val section: Int = 0, val block: Int = 0)

/** Settings for book audiobooks & TTS (offline Kokoro-82M, OpenAI / Google API keys, speech rate). */
@Serializable data object BookAudioSettings

/** Heatmap, coverage map and milestones. Deep link: `word://progress`. */
@Serializable data object Progress

/** The calendar-year summary, reached from Progress. Deep link: `word://year`. */
@Serializable data object YearInReview

/** Resumes the Continue target (reading or listening, whichever was last used). Deep link: `word://continue`. */
@Serializable data object Continue

/** A plan's preview (not subscribed) or progress (subscribed). */
@Serializable data class PlanDetail(val planId: String)

/** The custom plan builder. */
@Serializable data object PlanBuilder

/** A specific passage; [verse] is optional. Deep link: `word://reader/{book}/{chapter}?verse=`. */
@Serializable data class Reader(val book: Int, val chapter: Int, val verse: Int? = null)

/** The study queue: verses flagged while listening; `word://flagged`. */
@Serializable data object FlagQueue

/**
 * An invite or check-in from a reading partner, as a `word://join?code=...` link or a pasted code. [code] is the
 * `WORD1.` code itself (see PlanShare).
 */
@Serializable data class ShareImport(val code: String)

/** Full-screen lexicon entry, e.g. `word://lexicon/G26`. */
@Serializable data class Lexicon(val strongs: String)

/** Search, optionally prefilled; `word://search?query=love`. */
@Serializable data class Search(val query: String? = null)

/** Balaam's Donkey assistant settings; `word://donkey/settings`. */
@Serializable data object DonkeySettings

/** Open Balaam's Donkey directly with an optional prompt; `word://ask?q=John+3:16`. */
@Serializable data class DonkeyAsk(val q: String? = null)

/**
 * The note editor. Open an existing note with [noteId]; start a new one with [kind] (verse, chapter, free, day, plan,
 * book) and, for anchored notes, [anchorStart]/[anchorEnd] (VerseId values; chapter notes use verse 0, a run of chapters ends
 * at [app.word.core.model.VerseId.END_OF_CHAPTER]). A daily note is `kind = "day"` with its [day] (ISO date); a plan-day
 * note is `kind = "plan"` with [planId], [planDay] and [day]; a book note is `kind = "book"` with [bookId]/[bookSection]/
 * [bookStart]/[bookEnd]. [title] pre-fills the title of a new note.
 */
@Serializable data class NoteEditor(
    val noteId: String? = null,
    val kind: String? = null,
    val anchorStart: Int? = null,
    val anchorEnd: Int? = null,
    val title: String? = null,
    val day: String? = null,
    val planId: String? = null,
    val planDay: Int? = null,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val bookSection: Int? = null,
    val bookStart: Int? = null,
    val bookEnd: Int? = null,
    val bookQuote: String? = null,
)

/**
 * The personal wiki: [page] is `home`, `topic`, `tag` or `graph`; [arg] is the topic or tag name, or the note id
 * of a local graph (none for the whole wiki).
 */
@Serializable data class Wiki(val page: String = "home", val arg: String? = null)

/**
 * A prayer: open one with [prayerId], or start one, optionally for a person ([personId]) or a whole group ([groupId]).
 */
@Serializable data class PrayerEditor(val prayerId: String? = null, val personId: String? = null, val groupId: String? = null)

/** One prayer, as reminder notifications open it: `word://prayer/{prayerId}`. */
@Serializable data class PrayerLink(val prayerId: String)

/** Someone on the prayer list, with the prayers for them. */
@Serializable data class PrayerPerson(val personId: String)

/** "Your circles". Deep link: `word://circles`. */
@Serializable data object Circles

/** One circle's home: members and progress, prayer list, activity. */
/** [section] "prayer" scrolls to the prayer list (circle prayer reminders open it that way). */
@Serializable data class CircleHome(val cid: String, val section: String? = null)

@Serializable data class CircleSettings(val cid: String)

/** One circle prayer with its updates thread. */
@Serializable data class CirclePrayerDetail(val cid: String, val pid: String)

/** The join screen for an invite: App Link `https://word.cor925.com/j/{cid}/{token}`. */
@Serializable data class CircleJoin(val cid: String, val token: String)

/** A shared note (live co-edit). */
@Serializable data class CircleNoteRoute(val cid: String, val nid: String)

@Serializable data class CircleStudyRoute(val cid: String, val sid: String)

@Serializable data class CirclePlanRoute(val cid: String, val planId: String)

const val INVITE_LINK_BASE = "https://word.cor925.com/j"

const val DEEP_LINK_BASE = "word://"

/** Top-level bottom-bar destinations. */
enum class TopLevelDestination(
    val route: Any,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    TODAY(Today, "Today", Icons.Outlined.Home, Icons.Filled.Home),
    READ(Read, "Read", Icons.Outlined.AutoStories, Icons.Filled.AutoStories),
    LISTEN(Listen, "Listen", Icons.Outlined.Headphones, Icons.Filled.Headphones),
    NOTES(Notes, "Notes", Icons.Outlined.Edit, Icons.Filled.Edit),
    PRAYER(Prayer, "Prayer", Icons.Outlined.VolunteerActivism, Icons.Filled.VolunteerActivism),
    PLANS(Plans, "Plans", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
}
