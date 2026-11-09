package app.word.core.database.user

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** Whole-verse highlight over [verseStart]..[verseEnd] (VerseId values). [color] is a HighlightColor id. */
@Entity(tableName = "highlights", indices = [Index("verse_start")])
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
    val color: String,
    val created: Long,
    val updated: Long,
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
@Entity(tableName = "notes", indices = [Index("updated"), Index("anchor_start"), Index("day"), Index("plan_id", "plan_day")])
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
@Entity(tableName = "sessions", indices = [Index(value = ["start", "kind"], unique = true)])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    @ColumnInfo(name = "end") val end: Long,
    val kind: String,
    @ColumnInfo(name = "verse_start") val verseStart: Int,
    @ColumnInfo(name = "verse_end") val verseEnd: Int,
    val seconds: Int,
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
