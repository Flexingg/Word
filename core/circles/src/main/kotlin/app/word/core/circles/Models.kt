package app.word.core.circles

/** Circle kinds (docs/circles-schema.md). */
enum class CircleKind(val wire: String) {
    COUPLE("couple"), GROUP("group");

    companion object {
        fun of(wire: String?): CircleKind = entries.firstOrNull { it.wire == wire } ?: GROUP
    }
}

/** `circles/{cid}`. Times are epoch ms (the backend converts Firestore timestamps). */
data class Circle(
    val id: String,
    val name: String,
    val kind: CircleKind,
    val owners: List<String>,
    val members: List<String>,
    val created: Long?,
    val updated: Long?,
    /** C4: the circle's verse of the week, if one is set. */
    val verseOfWeek: VerseOfWeek? = null,
    /** The circle's question of the week (a catechism question), if one is set. */
    val catechismOfWeek: CatechismOfWeek? = null,
) {
    fun isOwner(uid: String?) = uid != null && uid in owners
}

/** What a member shares with one circle. Defaults: progress on, the rest off. */
data class Shares(val progress: Boolean = true, val highlights: Boolean = false, val memory: Boolean = false) {
    companion object {
        /** The "Share everything" preset offered for couples. */
        val EVERYTHING = Shares(progress = true, highlights = true, memory = true)
    }
}

/** `circles/{cid}/members/{uid}`. */
data class Member(
    val uid: String,
    val displayName: String,
    val photoUrl: String?,
    val shares: Shares,
    val joined: Long?,
    val token: String? = null,
)

/** `circles/{cid}/invites/{token}`; [circleName] and [inviterName] are shown before joining. */
data class Invite(
    val token: String,
    val createdBy: String,
    val expires: Long?,
    val created: Long?,
    val circleName: String,
    val inviterName: String,
) {
    fun isExpired(nowMs: Long) = expires != null && expires <= nowMs
}

/** `circles/{cid}/progress/{uid}`. */
data class MemberProgress(
    val uid: String,
    val streak: Int,
    val todayDone: Boolean,
    val todayLabel: String,
    val planName: String?,
    val planDay: Int?,
    val updated: Long?,
    /** Circle catechism id to how many of its items the member has memorized (empty unless they share their memory work). */
    val catechisms: Map<String, Int> = emptyMap(),
)

/** `circles/{cid}/prayers/{pid}`. */
data class CirclePrayer(
    val id: String,
    val text: String,
    val forWhom: String?,
    val author: String,
    val authorName: String,
    val isPrivate: Boolean,
    val answered: Long?,
    val praise: String?,
    /** uid to the local date ("YYYY-MM-DD") of that member's last "I prayed". */
    val prayedBy: Map<String, String>,
    val prayedCount: Int,
    val sourceId: String?,
    val created: Long?,
    val updated: Long?,
) {
    val isAnswered: Boolean get() = answered != null
}

/** `circles/{cid}/prayers/{pid}/updates/{id}`. */
data class PrayerUpdate(
    val id: String,
    val text: String,
    val author: String,
    val authorName: String,
    val created: Long?,
)

enum class ActivityType(val wire: String) {
    JOINED("joined"), PRAYER("prayer"), PRAYER_UPDATE("prayerUpdate"), ANSWERED("answered"),
    NOTE("note"), STUDY("study"), FOLLOW("follow"), VERSE("verse"), PLAN("plan"), READING("reading"), VERSE_OF_WEEK("verseOfWeek"),
    BOOK("book"), CROSS_REF("crossRef"),
    CATECHISM("catechism"), CATECHISM_OF_WEEK("catechismOfWeek"),
    ;

    companion object {
        fun of(wire: String?): ActivityType? = entries.firstOrNull { it.wire == wire }
    }
}

/** `circles/{cid}/activity/{id}`. [type] is null for a type this app version does not know (shown as plain text). */
data class Activity(
    val id: String,
    val circleId: String,
    val type: ActivityType?,
    val uid: String,
    val name: String,
    val ref: String?,
    val summary: String,
    /** uid to emoji. */
    val reactions: Map<String, String>,
    val at: Long?,
    /** For `verse` activity (S6): the shared range and the optional comment. */
    val verse: SharedVerse? = null,
    val bookQuote: SharedBookQuote? = null,
)

/** Reactions allowed by the contract. */
val REACTIONS = listOf("🙏", "❤️", "🙌", "amen")

/** What the join screen shows before the user commits. */
data class InvitePreview(val circleId: String, val token: String, val circleName: String, val inviterName: String, val expired: Boolean)

/** Caps from the contract; the client trims to these before writing. */
object Caps {
    const val CIRCLE_NAME = 60
    const val DISPLAY_NAME = 60
    const val PRAYER_TEXT = 2000
    const val FOR_WHOM = 80
    const val PRAISE = 1000
    const val UPDATE_TEXT = 1000
    const val SUMMARY = 200
    const val TODAY_LABEL = 80
    const val PLAN_NAME = 80
    const val MAX_INVITE_DAYS = 30
    const val DEFAULT_INVITE_DAYS = 7
    const val ACTIVITY_LIMIT = 50
    const val ACTIVITY_KEEP_DAYS = 60
    const val ACTIVITY_CLEAN_BATCH = 50
}

// ----- round two ---------------------------------------------------------------------------------------------------

/** A verse range as two packed VerseIds (`book*1_000_000 + chapter*1_000 + verse`). */
data class VerseRange(val start: Int, val end: Int) {
    val book: Int get() = start / 1_000_000
    val chapter: Int get() = start / 1_000 % 1_000
    val verse: Int get() = start % 1_000
    fun overlaps(o: VerseRange) = start <= o.end && o.start <= end
    operator fun contains(v: Int) = v in start..end
}

data class SharedVerse(val range: VerseRange, val comment: String)

data class VerseOfWeek(val range: VerseRange, val setBy: String, val at: Long?)

/** `kind` of a shared note. */
object NoteKinds { const val NOTE = "note"; const val MEETING = "meeting"; const val JOURNAL = "journal"; const val ANSWER = "answer" }

/** `circles/{cid}/notes/{nid}`. */
data class CircleNote(
    val id: String,
    val title: String,
    val body: String,
    val rev: Int,
    val updatedBy: String,
    val kind: String,
    val studyId: String?,
    val passage: VerseRange?,
    val day: String?,
    val created: Long?,
    val updated: Long?,
    val bookRef: BookRef? = null,
)

/** `circles/{cid}/notes/{nid}/presence/{uid}`. */
data class Presence(val uid: String, val name: String, val editing: Boolean, val at: Long?)

/** One scheduled passage of a study. */
data class StudyItem(val range: VerseRange, val label: String, val week: Int?)

/** A study's follow-me state (S4); [at] is the server time of the leader's last write. */
data class FollowState(
    val uid: String,
    val name: String,
    val range: VerseRange?,
    val verse: Int?,
    val at: Long?,
    val bookId: String? = null,
    val section: Int? = null,
    val block: Int? = null,
)

/** `circles/{cid}/studies/{sid}`. */
data class Study(
    val id: String,
    val title: String,
    val description: String,
    val schedule: List<StudyItem>,
    val current: Int,
    val follow: FollowState?,
    val createdBy: String,
    val created: Long?,
    val updated: Long?,
    val bookId: String? = null,
    val bookTitle: String? = null,
)

data class Question(val id: String, val text: String, val index: Int, val author: String, val authorName: String, val order: Double, val created: Long?)

data class Answer(val id: String, val text: String, val author: String, val authorName: String, val created: Long?, val updated: Long?)

/** `circles/{cid}/plans/{planId}`; [progress] is uid to highest completed day. */
data class CirclePlan(
    val id: String,
    val planRef: String,
    val name: String,
    val days: List<String>,
    val startDate: String,
    val progress: Map<String, Int>,
    val createdBy: String,
)

data class Reflection(val id: String, val day: Int, val text: String, val author: String, val authorName: String, val created: Long?)

/** `circles/{cid}/highlights/{uid}`: `items` are `"<start>-<end>"` to a colour name, `margin` is verse id to short text. */
data class MemberLayer(val uid: String, val items: Map<String, String>, val margin: Map<String, String>, val updated: Long?)

/** Optional imported book reference on a shared note. */
data class BookRef(
    val bookId: String,
    val bookTitle: String,
    val section: Int,
    val sectionTitle: String = "",
    val start: Int = 0,
    val end: Int = 0,
    val quote: String? = null,
)

/** For `book` activity: a shared paragraph quote from an imported book. */
data class SharedBookQuote(
    val bookId: String,
    val bookTitle: String,
    val section: Int,
    val sectionTitle: String = "",
    val start: Int = 0,
    val end: Int = 0,
    val quote: String = "",
    val comment: String = "",
)

data class CircleBookTocEntry(
    val idx: Int,
    val level: Int,
    val title: String,
)

/** `circles/{cid}/books/{bookId}`. */
data class CircleBook(
    val id: String,
    val title: String,
    val author: String,
    val language: String,
    val about: String,
    val format: String,
    val contentHash: String,
    val sectionCount: Int,
    val toc: List<CircleBookTocEntry>,
    val addedBy: String,
    val addedByName: String,
    val created: Long?,
    val updated: Long?,
)

/** `circles/{cid}/books/{bookId}/chapters/{idx}`. */
data class CircleBookChapter(
    val idx: Int,
    val level: Int,
    val title: String,
    val text: String,
    val updated: Long? = null,
)

/** `circles/{cid}/crossRefs/{xrefId}`. */
data class CircleCrossLink(
    val id: String,
    val sourceKind: String,
    val sourceBookId: String?,
    val sourceSection: Int?,
    val sourceStart: Int,
    val sourceEnd: Int,
    val targetKind: String,
    val targetBookId: String?,
    val targetSection: Int?,
    val targetStart: Int,
    val targetEnd: Int,
    val sourceLabel: String,
    val targetLabel: String,
    val note: String,
    val author: String,
    val authorName: String,
    val created: Long?,
    val updated: Long?,
)
// ----- catechisms --------------------------------------------------------------------------------------------------

/** `circles/{cid}/catechisms/{catId}` (docs/catechism.md). [rev] goes up by one per published update. */
data class CircleCatechism(
    val id: String,
    val title: String,
    val description: String,
    val items: List<app.word.core.data.CatechismItem>,
    val rev: Int,
    val publishedBy: String,
    val publishedByName: String,
    val created: Long?,
    val updated: Long?,
) {
    fun content() = app.word.core.data.CatechismContent(title, description, items)
}

/** The circle doc's `catechismOfWeek`: a snapshot of the question, so the home screen needs no further read. */
data class CatechismOfWeek(val catechismId: String, val itemId: String, val number: Int, val question: String, val setBy: String, val at: Long?)
