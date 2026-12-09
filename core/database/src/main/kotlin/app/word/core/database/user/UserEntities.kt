package app.word.core.database.user

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** Whole-verse highlight over [verseStart]..[verseEnd] (VerseId values). [color] is a HighlightColor id. */
@Entity(tableName = "highlights", indices = [Index("verse_start"), Index("uuid", unique = true)])
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
    val color: String,
    val created: Long,
    val updated: Long,
    /** Stable cloud-sync id (the Firestore doc id); [id] is only the local row key. */
    @ColumnInfo(defaultValue = "''") val uuid: String = java.util.UUID.randomUUID().toString(),
)

@Entity(tableName = "bookmarks", indices = [Index("verse_id", unique = true)])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "verse_id") val verseId: Int,
    val label: String = "",
    val created: Long,
)

/**
 * A note. [kind] is a NoteKind id (verse, chapter, free). Chapter notes anchor to verse 0 of the chapter.
 * [deleted] is a soft delete so the exported file can be removed before the row is purged.
 */
@Entity(
    tableName = "notes",
    indices = [
        Index("updated"), Index("anchor_start"), Index("day"), Index("plan_id", "plan_day"),
        Index("book_id", "book_section"),
    ],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    @ColumnInfo(name = "body_md") val bodyMd: String,
    @ColumnInfo(name = "anchor_start") val anchorStart: Int? = null,
    @ColumnInfo(name = "anchor_end") val anchorEnd: Int? = null,
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
    @ColumnInfo(name = "export_path") val exportPath: String? = null,
    @ColumnInfo(name = "export_hash") val exportHash: String? = null,
    /** ISO date (yyyy-MM-dd) of a [day][app.word.core.model.NoteKind.DAY] or plan-day note. */
    val day: String? = null,
    /** The plan and 1-based plan day of a plan-day note. */
    @ColumnInfo(name = "plan_id") val planId: String? = null,
    @ColumnInfo(name = "plan_day") val planDay: Int? = null,
    @ColumnInfo(name = "book_id") val bookId: String? = null,
    @ColumnInfo(name = "book_title") val bookTitle: String? = null,
    @ColumnInfo(name = "book_section") val bookSection: Int? = null,
    @ColumnInfo(name = "book_start") val bookStart: Int? = null,
    @ColumnInfo(name = "book_end") val bookEnd: Int? = null,
    @ColumnInfo(name = "book_quote") val bookQuote: String? = null,
)

@Entity(
    tableName = "note_tags",
    primaryKeys = ["note_id", "tag"],
    foreignKeys = [ForeignKey(NoteEntity::class, parentColumns = ["id"], childColumns = ["note_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tag")],
)
data class NoteTagEntity(
    @ColumnInfo(name = "note_id") val noteId: String,
    val tag: String,
)

data class NoteWithTags(
    @Embedded val note: NoteEntity,
    @Relation(parentColumn = "id", entityColumn = "note_id") val tags: List<NoteTagEntity>,
) {
    val tagNames: List<String> get() = tags.map { it.tag }.sorted()
}

data class AnchorRow(
    val id: String,
    val kind: String,
    @ColumnInfo(name = "anchor_start") val anchorStart: Int,
    @ColumnInfo(name = "anchor_end") val anchorEnd: Int?,
)

data class TagCount(val tag: String, val count: Int)

/** Reading / listening session; [kind] is READ or LISTEN. Filled by the habit engine (phase 6). */
@Entity(tableName = "sessions", indices = [Index(value = ["start", "kind"], unique = true), Index("uuid", unique = true)])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    @ColumnInfo(name = "end") val end: Long,
    val kind: String,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
    val seconds: Int,
    /** Stable cloud-sync id (the Firestore doc id); [id] is only the local row key. */
    @ColumnInfo(defaultValue = "''") val uuid: String = java.util.UUID.randomUUID().toString(),
)

/** [chapterId] = book * 1000 + chapter. */
@Entity(tableName = "chapter_progress")
data class ChapterProgressEntity(
    @PrimaryKey @ColumnInfo(name = "chapter_id") val chapterId: Int,
    @ColumnInfo(name = "read_at") val readAt: Long? = null,
    @ColumnInfo(name = "listened_at") val listenedAt: Long? = null,
    @ColumnInfo(name = "read_count") val readCount: Int = 0,
    @ColumnInfo(name = "listen_count") val listenCount: Int = 0,
)

@Entity(tableName = "plans_subscribed")
data class PlanSubscribedEntity(
    @PrimaryKey @ColumnInfo(name = "plan_id") val planId: String,
    @ColumnInfo(name = "start_date") val startDate: String,
    val mode: String,
)

/** [via] is "read" or "listen". */
@Entity(tableName = "plan_progress", primaryKeys = ["plan_id", "day"])
data class PlanProgressEntity(
    @ColumnInfo(name = "plan_id") val planId: String,
    val day: Int,
    @ColumnInfo(name = "completed_at") val completedAt: Long,
    val via: String,
)

// ----- schema v2 (habit engine and plans) ----------------------------------------------------------------------

/** A plan the user built; [json] is the WordWideWeb plan format (see PlanJson). */
@Entity(tableName = "custom_plans")
data class CustomPlanEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val icon: String,
    val json: String,
    val created: Long,
)

/** A rebalanced schedule for a subscribed plan (catch-up); replaces the plan's own readings for this user. */
@Entity(tableName = "plan_overrides")
data class PlanOverrideEntity(
    @PrimaryKey @ColumnInfo(name = "plan_id") val planId: String,
    val json: String,
    val updated: Long,
)

/** A milestone that has been achieved; [seen] is set once the user dismissed its banner. */
@Entity(tableName = "milestones")
data class MilestoneEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "achieved_at") val achievedAt: Long,
    @ColumnInfo(defaultValue = "0") val seen: Boolean = false,
)

// ----- schema v3 (flagged verses) ------------------------------------------------------------------------------

/**
 * A verse flagged while listening, queued to study or write about later. [verseId] is a VerseId value; verse 0
 * means a chapter without verse timings, where [positionMs] says where in the audio it was flagged.
 */
@Entity(tableName = "verse_flags", indices = [Index("verse_id", unique = true)])
data class VerseFlagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "verse_id") val verseId: Int,
    @ColumnInfo(name = "position_ms") val positionMs: Long? = null,
    val created: Long,
)

// ----- schema v4 (daily notes and reading partners) ------------------------------------------------------------

/**
 * A reading partner's latest progress on one plan, received as a shared check-in. [partnerId] is the sender's own
 * id, so a newer check-in from the same person replaces the old one. [completed] lists their finished days as
 * ranges ("1-10,12"); [asOf] is when they sent it, [updated] when it arrived here.
 */
@Entity(tableName = "plan_partners", primaryKeys = ["partner_id", "plan_id"])
data class PartnerEntity(
    @ColumnInfo(name = "partner_id") val partnerId: String,
    @ColumnInfo(name = "plan_id") val planId: String,
    val name: String,
    @ColumnInfo(name = "plan_name") val planName: String,
    @ColumnInfo(name = "start_date") val startDate: String,
    @ColumnInfo(name = "total_days") val totalDays: Int,
    val completed: String,
    @ColumnInfo(name = "as_of") val asOf: Long,
    val updated: Long,
)

// ----- schema v5 (prayer) ----------------------------------------------------------------------------------------

/** A group of people to pray for (family, church, small group...), named by the user. [sort] orders the chips. */
@Entity(tableName = "prayer_groups")
data class PrayerGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sort: Int,
    val created: Long,
)

/** Someone the user prays for. [note] is free text (how they're doing, how to reach them). */
@Entity(tableName = "prayer_people")
data class PrayerPersonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val note: String = "",
    val created: Long,
    val updated: Long,
)

/** Membership of a person in a group; a person can be in several. */
@Entity(
    tableName = "prayer_person_groups",
    primaryKeys = ["person_id", "group_id"],
    foreignKeys = [
        ForeignKey(PrayerPersonEntity::class, parentColumns = ["id"], childColumns = ["person_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PrayerGroupEntity::class, parentColumns = ["id"], childColumns = ["group_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("group_id")],
)
data class PrayerPersonGroupEntity(
    @ColumnInfo(name = "person_id") val personId: String,
    @ColumnInfo(name = "group_id") val groupId: String,
)

/**
 * A prayer request. For someone when [personId] is set, for a whole group when only [groupId] is, and part of the
 * user's own prayer life when neither is. [status] is "active" or "answered"; an answered prayer keeps
 * [answeredAt] and the user's [answerNote] on how it was answered. Deleting the person deletes their prayers;
 * deleting a group only clears [groupId].
 */
@Entity(
    tableName = "prayers",
    foreignKeys = [
        ForeignKey(PrayerPersonEntity::class, parentColumns = ["id"], childColumns = ["person_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PrayerGroupEntity::class, parentColumns = ["id"], childColumns = ["group_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("person_id"), Index("group_id"), Index("status")],
)
data class PrayerEntity(
    @PrimaryKey val id: String,
    val title: String,
    val details: String = "",
    @ColumnInfo(name = "person_id") val personId: String? = null,
    @ColumnInfo(name = "group_id") val groupId: String? = null,
    val status: String = STATUS_ACTIVE,
    val created: Long,
    val updated: Long,
    @ColumnInfo(name = "answered_at") val answeredAt: Long? = null,
    @ColumnInfo(name = "answer_note") val answerNote: String = "",
    @ColumnInfo(name = "prayed_count") val prayedCount: Int = 0,
    @ColumnInfo(name = "last_prayed") val lastPrayed: Long? = null,
) {
    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_ANSWERED = "answered"
    }
}

/** A passage linked to a prayer, [verseStart]..[verseEnd] as VerseId values (verse 0 for whole chapters, as notes). */
@Entity(
    tableName = "prayer_verses",
    primaryKeys = ["prayer_id", "verse_start", "verse_end"],
    foreignKeys = [ForeignKey(PrayerEntity::class, parentColumns = ["id"], childColumns = ["prayer_id"], onDelete = ForeignKey.CASCADE)],
)
data class PrayerVerseEntity(
    @ColumnInfo(name = "prayer_id") val prayerId: String,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
)

/**
 * A reminder to pray for one prayer: at [minuteOfDay] on the weekdays in [days] (bit 0 Monday .. bit 6 Sunday), or once
 * on [date] (ISO yyyy-MM-dd) when [days] is 0. See app.word.core.model.prayer.ReminderRule.
 */
@Entity(
    tableName = "prayer_reminders",
    foreignKeys = [ForeignKey(PrayerEntity::class, parentColumns = ["id"], childColumns = ["prayer_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("prayer_id")],
)
data class PrayerReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "prayer_id") val prayerId: String,
    @ColumnInfo(name = "minute_of_day") val minuteOfDay: Int,
    val days: Int,
    val date: String? = null,
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
)

data class PrayerWithLinks(
    @Embedded val prayer: PrayerEntity,
    @Relation(parentColumn = "id", entityColumn = "prayer_id") val verses: List<PrayerVerseEntity>,
    @Relation(parentColumn = "id", entityColumn = "prayer_id") val reminders: List<PrayerReminderEntity>,
)

data class PersonWithGroups(
    @Embedded val person: PrayerPersonEntity,
    @Relation(parentColumn = "id", entityColumn = "person_id") val groups: List<PrayerPersonGroupEntity>,
)

/** A reminder with the state of its prayer, for scheduling. */
data class ReminderRow(
    @Embedded val reminder: PrayerReminderEntity,
    val status: String,
)

// ----- schema v6 (cloud sync bookkeeping) -------------------------------------------------------------------------

/**
 * A document with local changes not yet pushed to Firestore. Filled by SQLite triggers (see [SyncSchema]) on every
 * synced table, so no repository has to know about sync. [ts] is when the row last changed locally (epoch ms) and
 * is the "updated" time local rows compete with in last-write-wins merges.
 */
@Entity(tableName = "sync_outbox", primaryKeys = ["collection", "doc_id"])
data class SyncOutboxEntity(
    val collection: String,
    @ColumnInfo(name = "doc_id") val docId: String,
    val ts: Long,
)

/** The last state of a Firestore document this device saw or wrote: its server `updated` (ms) and tombstone flag. */
@Entity(tableName = "sync_remote", primaryKeys = ["collection", "doc_id"])
data class SyncRemoteEntity(
    val collection: String,
    @ColumnInfo(name = "doc_id") val docId: String,
    val updated: Long,
    val deleted: Boolean,
)

/** Key/value sync state: last pulled server time per collection, signed-in uid, last synced time, the apply flag. */
@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

// ----- schema v7 (memory verses) ----------------------------------------------------------------------------------

/**
 * A verse (or range, [verseStart]..[verseEnd] as VerseIds) being memorized, with its FSRS scheduling state. [state] is a
 * CardState id, [step] the position in the learning steps, [stability] days and [due]/[lastReview] epoch milliseconds.
 * [clozeStage] (0..4) is how much of the verse is hidden. [deleted] is a soft delete so a restore from a backup can
 * tell a deletion from a card it has never seen. Synced as the `memoryCards` collection.
 */
@Entity(tableName = "memory_cards", indices = [Index("due"), Index("verse_start", "verse_end"), Index("catechism_id", "item_id")])
data class MemoryCardEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
    val due: Long,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val state: Int = 0,
    val step: Int = 0,
    @ColumnInfo(name = "last_review") val lastReview: Long? = null,
    @ColumnInfo(name = "cloze_stage") val clozeStage: Int = 0,
    /** [KIND_VERSE] or [KIND_CATECHISM] (schema v9). A catechism card has [verseStart] = [verseEnd] = 0 and points at [catechismId]/[itemId]. */
    @ColumnInfo(defaultValue = "'verse'") val kind: String = KIND_VERSE,
    @ColumnInfo(name = "catechism_id") val catechismId: String? = null,
    @ColumnInfo(name = "item_id") val itemId: String? = null,
) {
    val isCatechism: Boolean get() = kind == KIND_CATECHISM

    companion object {
        const val KIND_VERSE = "verse"
        const val KIND_CATECHISM = "catechism"
    }
}

/**
 * One graded review of a memory card. [rating] is 1..4 (again..easy), [state] the card's CardState id before the review,
 * [elapsedDays] the time since the previous review and [scheduledDays] the interval it was given (both fractional).
 */
@Entity(
    tableName = "memory_reviews",
    foreignKeys = [ForeignKey(MemoryCardEntity::class, parentColumns = ["id"], childColumns = ["card_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("card_id", "reviewed_at", unique = true), Index("reviewed_at")],
)
data class MemoryReviewEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "card_id") val cardId: String,
    @ColumnInfo(name = "reviewed_at") val reviewedAt: Long,
    val rating: Int,
    val state: Int,
    @ColumnInfo(name = "elapsed_days") val elapsedDays: Double,
    @ColumnInfo(name = "scheduled_days") val scheduledDays: Double,
)

// ----- schema v9 (imported books study & cross-links) -------------------------------------------------------------

@Entity(
    tableName = "book_highlights",
    indices = [Index("book_id", "section"), Index("uuid", unique = true)],
)
data class BookHighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    val section: Int,
    @ColumnInfo(name = "block_start") val blockStart: Int,
    @ColumnInfo(name = "block_end") val blockEnd: Int,
    val color: String,
    val created: Long,
    val updated: Long,
    @ColumnInfo(defaultValue = "''") val uuid: String = java.util.UUID.randomUUID().toString(),
)

@Entity(
    tableName = "book_bookmarks",
    indices = [Index(value = ["book_id", "section", "block"], unique = true)],
)
data class BookBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    val section: Int,
    val block: Int,
    val label: String = "",
    val created: Long,
)

@Entity(tableName = "book_progress")
data class BookProgressEntity(
    @PrimaryKey @ColumnInfo(name = "book_id") val bookId: String,
    val section: Int = 0,
    val block: Int = 0,
    @ColumnInfo(name = "scroll_offset") val scrollOffset: Int = 0,
    @ColumnInfo(name = "read_sections") val readSections: String = "",
    val updated: Long = 0,
)

@Entity(
    tableName = "cross_links",
    indices = [
        Index("source_kind", "source_book_id", "source_section", "source_start"),
        Index("target_kind", "target_book_id", "target_section", "target_start"),
    ],
)
data class CrossLinkEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_kind") val sourceKind: String,
    @ColumnInfo(name = "source_book_id") val sourceBookId: String? = null,
    @ColumnInfo(name = "source_section") val sourceSection: Int? = null,
    @ColumnInfo(name = "source_start") val sourceStart: Int,
    @ColumnInfo(name = "source_end") val sourceEnd: Int,
    @ColumnInfo(name = "target_kind") val targetKind: String,
    @ColumnInfo(name = "target_book_id") val targetBookId: String? = null,
    @ColumnInfo(name = "target_section") val targetSection: Int? = null,
    @ColumnInfo(name = "target_start") val targetStart: Int,
    @ColumnInfo(name = "target_end") val targetEnd: Int,
    @ColumnInfo(name = "source_label") val sourceLabel: String = "",
    @ColumnInfo(name = "target_label") val targetLabel: String = "",
    val note: String = "",
    val created: Long,
    val updated: Long,
)
// ----- schema v9 (catechisms) -------------------------------------------------------------------------------------

/**
 * A catechism: a titled list of numbered questions and answers ([CatechismItemEntity]), memorized through
 * [MemoryCardEntity] cards of kind `catechism`. [sourceCircle], [sourceId] and [sourceRev] say which circle catechism
 * (and which revision of it) this is a copy of, so an update can be offered. [deleted] is a soft delete. Synced as the
 * `catechisms` collection with the items folded into the document (docs/catechism.md).
 */
@Entity(tableName = "catechisms", indices = [Index("updated")])
data class CatechismEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    @ColumnInfo(name = "source_circle") val sourceCircle: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
    @ColumnInfo(name = "source_rev") val sourceRev: Int? = null,
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
)

/** One question of a catechism. [itemId] is stable across edits (the card and the cloud doc refer to it); [number] is the shown number. */
@Entity(
    tableName = "catechism_items",
    primaryKeys = ["catechism_id", "item_id"],
    foreignKeys = [ForeignKey(CatechismEntity::class, parentColumns = ["id"], childColumns = ["catechism_id"], onDelete = ForeignKey.CASCADE)],
)
data class CatechismItemEntity(
    @ColumnInfo(name = "catechism_id") val catechismId: String,
    @ColumnInfo(name = "item_id") val itemId: String,
    val number: Int,
    val question: String,
    @ColumnInfo(name = "answer_md") val answerMd: String,
    val position: Int,
)

/** A catechism with its items in order. */
data class CatechismWithItems(
    @Embedded val catechism: CatechismEntity,
    @Relation(parentColumn = "id", entityColumn = "catechism_id") val items: List<CatechismItemEntity>,
) {
    val sortedItems: List<CatechismItemEntity> get() = items.sortedWith(compareBy({ it.position }, { it.number }))
}
