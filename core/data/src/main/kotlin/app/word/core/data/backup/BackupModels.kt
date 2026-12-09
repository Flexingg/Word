package app.word.core.data.backup

import app.word.core.database.user.BookBookmarkEntity
import app.word.core.database.user.BookHighlightEntity
import app.word.core.database.user.BookProgressEntity
import app.word.core.database.user.BookmarkEntity
import app.word.core.database.user.ChapterProgressEntity
import app.word.core.database.user.CrossLinkEntity
import app.word.core.database.user.CustomPlanEntity
import app.word.core.database.user.CatechismEntity
import app.word.core.database.user.CatechismItemEntity
import app.word.core.database.user.CatechismWithItems
import app.word.core.database.user.MemoryCardEntity
import app.word.core.database.user.MemoryReviewEntity
import app.word.core.database.user.MilestoneEntity
import app.word.core.database.user.PlanOverrideEntity
import app.word.core.database.user.HighlightEntity
import app.word.core.database.user.NoteEntity
import app.word.core.database.user.PartnerEntity
import app.word.core.database.user.PrayerEntity
import app.word.core.database.user.PrayerGroupEntity
import app.word.core.database.user.PrayerPersonEntity
import app.word.core.database.user.PrayerReminderEntity
import app.word.core.database.user.PrayerVerseEntity
import app.word.core.database.user.PrayerWithLinks
import app.word.core.database.user.NoteTagEntity
import app.word.core.database.user.PlanProgressEntity
import app.word.core.database.user.PlanSubscribedEntity
import app.word.core.database.user.SessionEntity
import app.word.core.database.user.VerseFlagEntity
import kotlinx.serialization.Serializable

/**
 * Versioned JSON backup of everything the user owns: the UserDatabase tables and the DataStore settings.
 * Bump [CURRENT_VERSION] when the shape changes and keep reading older versions in [BackupCodec].
 */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    val createdAt: String,
    val appVersion: String = "",
    val data: BackupData,
) {
    companion object {
        const val FORMAT = "word-backup"
        const val CURRENT_VERSION = 7
    }
}

@Serializable
data class BackupData(
    val highlights: List<HighlightDto> = emptyList(),
    val bookmarks: List<BookmarkDto> = emptyList(),
    val notes: List<NoteDto> = emptyList(),
    val sessions: List<SessionDto> = emptyList(),
    val chapterProgress: List<ChapterProgressDto> = emptyList(),
    val plansSubscribed: List<PlanSubscribedDto> = emptyList(),
    val planProgress: List<PlanProgressDto> = emptyList(),
    /** Added in version 2. */
    val customPlans: List<CustomPlanDto> = emptyList(),
    val planOverrides: List<PlanOverrideDto> = emptyList(),
    val milestones: List<MilestoneDto> = emptyList(),
    /** Added in version 3: verses flagged while listening. */
    val verseFlags: List<VerseFlagDto> = emptyList(),
    /** Added in version 4: reading partners' latest check-ins. */
    val partners: List<PartnerDto> = emptyList(),
    /** Added in version 5: the prayer list. */
    val prayerGroups: List<PrayerGroupDto> = emptyList(),
    val prayerPeople: List<PrayerPersonDto> = emptyList(),
    val prayers: List<PrayerDto> = emptyList(),
    /** Added in version 6: memory verses (cards with their schedule, deleted ones included, and the review log). */
    val memoryCards: List<MemoryCardDto> = emptyList(),
    val memoryReviews: List<MemoryReviewDto> = emptyList(),
    /** Added in version 7: imported book study data and bidirectional cross-links. */
    val bookHighlights: List<BookHighlightDto> = emptyList(),
    val bookBookmarks: List<BookBookmarkDto> = emptyList(),
    val bookProgress: List<BookProgressDto> = emptyList(),
    val crossLinks: List<CrossLinkDto> = emptyList(),
    /** Added in version 7: catechisms with their items (deleted ones included). Their cards are in [memoryCards]. */
    val catechisms: List<CatechismDto> = emptyList(),
    /** DataStore name to key to value. */
    val settings: Map<String, Map<String, PrefDto>> = emptyMap(),
)

@Serializable data class HighlightDto(val id: Long, val verseStart: Int, val verseEnd: Int, val color: String, val created: Long, val updated: Long)
@Serializable data class BookmarkDto(val id: Long, val verseId: Int, val label: String = "", val created: Long)

@Serializable
data class NoteDto(
    val id: String,
    val kind: String,
    val title: String,
    val bodyMd: String,
    val anchorStart: Int? = null,
    val anchorEnd: Int? = null,
    val tags: List<String> = emptyList(),
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
    /** Added in version 4: daily and plan-day notes. */
    val day: String? = null,
    val planId: String? = null,
    val planDay: Int? = null,
    /** Added in version 7: imported book notes. */
    val bookId: String? = null,
    val bookTitle: String? = null,
    val bookSection: Int? = null,
    val bookStart: Int? = null,
    val bookEnd: Int? = null,
    val bookQuote: String? = null,
)

@Serializable data class SessionDto(val start: Long, val end: Long, val kind: String, val verseStart: Int, val verseEnd: Int, val seconds: Int)
@Serializable data class ChapterProgressDto(val chapterId: Int, val readAt: Long? = null, val listenedAt: Long? = null, val readCount: Int = 0, val listenCount: Int = 0)
@Serializable data class PlanSubscribedDto(val planId: String, val startDate: String, val mode: String)
@Serializable data class CustomPlanDto(val id: String, val name: String, val description: String, val icon: String, val json: String, val created: Long)
@Serializable data class PlanOverrideDto(val planId: String, val json: String, val updated: Long)
@Serializable data class MilestoneDto(val id: String, val achievedAt: Long, val seen: Boolean = false)
@Serializable
data class PartnerDto(
    val partnerId: String,
    val planId: String,
    val name: String,
    val planName: String,
    val startDate: String,
    val totalDays: Int,
    val completed: String,
    val asOf: Long,
    val updated: Long,
)
@Serializable data class VerseFlagDto(val verseId: Int, val positionMs: Long? = null, val created: Long)
@Serializable data class PlanProgressDto(val planId: String, val day: Int, val completedAt: Long, val via: String)

@Serializable data class PrayerGroupDto(val id: String, val name: String, val sort: Int, val created: Long)
@Serializable
data class PrayerPersonDto(val id: String, val name: String, val note: String = "", val groupIds: List<String> = emptyList(), val created: Long, val updated: Long)
@Serializable data class PrayerPassageDto(val start: Int, val end: Int)
@Serializable data class PrayerReminderDto(val minuteOfDay: Int, val days: Int, val date: String? = null, val enabled: Boolean = true)

@Serializable
data class PrayerDto(
    val id: String,
    val title: String,
    val details: String = "",
    val personId: String? = null,
    val groupId: String? = null,
    val status: String = "active",
    val created: Long,
    val updated: Long,
    val answeredAt: Long? = null,
    val answerNote: String = "",
    val prayedCount: Int = 0,
    val lastPrayed: Long? = null,
    val passages: List<PrayerPassageDto> = emptyList(),
    val reminders: List<PrayerReminderDto> = emptyList(),
)

@Serializable
data class MemoryCardDto(
    val id: String,
    val verseStart: Int,
    val verseEnd: Int,
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
    val due: Long,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    /** CardState id: 0 new, 1 learning, 2 review, 3 relearning. */
    val state: Int = 0,
    val step: Int = 0,
    val lastReview: Long? = null,
    val clozeStage: Int = 0,
    /** Added in version 7: "verse" (the default) or "catechism", with the catechism and item the card is for. */
    val kind: String = "verse",
    val catechismId: String? = null,
    val itemId: String? = null,
)

@Serializable
data class CatechismItemDto(val id: String, val number: Int, val question: String, val answerMd: String)

@Serializable
data class CatechismDto(
    val id: String,
    val title: String,
    val description: String = "",
    val sourceCircle: String? = null,
    val sourceId: String? = null,
    val sourceRev: Int? = null,
    val created: Long,
    val updated: Long,
    val deleted: Boolean = false,
    val items: List<CatechismItemDto> = emptyList(),
)

@Serializable
data class MemoryReviewDto(
    val cardId: String,
    val reviewedAt: Long,
    val rating: Int,
    val state: Int = 0,
    val elapsedDays: Double = 0.0,
    val scheduledDays: Double = 0.0,
)

/** A DataStore value: [type] is boolean, int, long, float, double, string or stringSet. */
@Serializable
data class PrefDto(val type: String, val value: String = "", val values: List<String> = emptyList())

// ----- entity mapping ---------------------------------------------------------------------------------------

fun HighlightEntity.toDto() = HighlightDto(id, verseStart, verseEnd, color, created, updated)
fun HighlightDto.toEntity() = HighlightEntity(0, verseStart, verseEnd, color, created, updated)
fun BookmarkEntity.toDto() = BookmarkDto(id, verseId, label, created)
fun BookmarkDto.toEntity() = BookmarkEntity(0, verseId, label, created)
fun VerseFlagEntity.toDto() = VerseFlagDto(verseId, positionMs, created)
fun VerseFlagDto.toEntity() = VerseFlagEntity(0, verseId, positionMs, created)
fun SessionEntity.toDto() = SessionDto(start, end, kind, verseStart, verseEnd, seconds)
fun SessionDto.toEntity() = SessionEntity(0, start, end, kind, verseStart, verseEnd, seconds)
fun ChapterProgressEntity.toDto() = ChapterProgressDto(chapterId, readAt, listenedAt, readCount, listenCount)
fun ChapterProgressDto.toEntity() = ChapterProgressEntity(chapterId, readAt, listenedAt, readCount, listenCount)
fun PlanSubscribedEntity.toDto() = PlanSubscribedDto(planId, startDate, mode)
fun PlanSubscribedDto.toEntity() = PlanSubscribedEntity(planId, startDate, mode)
fun PlanProgressEntity.toDto() = PlanProgressDto(planId, day, completedAt, via)
fun PlanProgressDto.toEntity() = PlanProgressEntity(planId, day, completedAt, via)

fun NoteDto.toEntity() = NoteEntity(
    id, kind, title, bodyMd, anchorStart, anchorEnd, created, updated, deleted,
    day = day, planId = planId, planDay = planDay,
    bookId = bookId, bookTitle = bookTitle, bookSection = bookSection,
    bookStart = bookStart, bookEnd = bookEnd, bookQuote = bookQuote,
)
fun PartnerEntity.toDto() = PartnerDto(partnerId, planId, name, planName, startDate, totalDays, completed, asOf, updated)
fun PartnerDto.toEntity() = PartnerEntity(partnerId, planId, name, planName, startDate, totalDays, completed, asOf, updated)
fun NoteDto.tagEntities() = tags.distinct().map { NoteTagEntity(id, it) }

fun CustomPlanEntity.toDto() = CustomPlanDto(id, name, description, icon, json, created)
fun CustomPlanDto.toEntity() = CustomPlanEntity(id, name, description, icon, json, created)
fun PlanOverrideEntity.toDto() = PlanOverrideDto(planId, json, updated)
fun PlanOverrideDto.toEntity() = PlanOverrideEntity(planId, json, updated)
fun MilestoneEntity.toDto() = MilestoneDto(id, achievedAt, seen)
fun MilestoneDto.toEntity() = MilestoneEntity(id, achievedAt, seen)

fun PrayerGroupEntity.toDto() = PrayerGroupDto(id, name, sort, created)
fun PrayerGroupDto.toEntity() = PrayerGroupEntity(id, name, sort, created)
fun PrayerPersonDto.toEntity() = PrayerPersonEntity(id, name, note, created, updated)
fun PrayerWithLinks.toDto() = PrayerDto(
    prayer.id, prayer.title, prayer.details, prayer.personId, prayer.groupId, prayer.status, prayer.created, prayer.updated,
    prayer.answeredAt, prayer.answerNote, prayer.prayedCount, prayer.lastPrayed,
    verses.map { PrayerPassageDto(it.verseStart, it.verseEnd) },
    reminders.map { PrayerReminderDto(it.minuteOfDay, it.days, it.date, it.enabled) },
)
fun PrayerDto.toEntity() = PrayerEntity(id, title, details, personId, groupId, status, created, updated, answeredAt, answerNote, prayedCount, lastPrayed)
fun PrayerDto.verseEntities() = passages.map { PrayerVerseEntity(id, it.start, it.end) }
fun PrayerDto.reminderEntities() = reminders.map { PrayerReminderEntity(0, id, it.minuteOfDay, it.days, it.date, it.enabled) }

fun MemoryCardEntity.toDto() = MemoryCardDto(id, verseStart, verseEnd, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, lastReview, clozeStage, kind, catechismId, itemId)
fun MemoryCardDto.toEntity() = MemoryCardEntity(
    id, verseStart, verseEnd, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, lastReview,
    clozeStage.coerceIn(0, 4), if (kind == MemoryCardEntity.KIND_CATECHISM && catechismId != null && itemId != null) kind else MemoryCardEntity.KIND_VERSE,
    catechismId.takeIf { kind == MemoryCardEntity.KIND_CATECHISM }, itemId.takeIf { kind == MemoryCardEntity.KIND_CATECHISM },
)
fun CatechismWithItems.toDto() = CatechismDto(
    catechism.id, catechism.title, catechism.description, catechism.sourceCircle, catechism.sourceId, catechism.sourceRev,
    catechism.created, catechism.updated, catechism.deleted,
    sortedItems.map { CatechismItemDto(it.itemId, it.number, it.question, it.answerMd) },
)
fun CatechismDto.toEntity() = CatechismEntity(id, title, description, sourceCircle, sourceId, sourceRev, created, updated, deleted)
fun CatechismDto.itemEntities() = items.mapIndexed { i, it -> CatechismItemEntity(id, it.id, it.number, it.question, it.answerMd, i) }
fun MemoryReviewEntity.toDto() = MemoryReviewDto(cardId, reviewedAt, rating, state, elapsedDays, scheduledDays)
fun MemoryReviewDto.toEntity() = MemoryReviewEntity(0, cardId, reviewedAt, rating, state, elapsedDays, scheduledDays)

@Serializable
data class BookHighlightDto(
    val id: Long = 0,
    val bookId: String,
    val section: Int,
    val blockStart: Int,
    val blockEnd: Int,
    val color: String,
    val created: Long,
    val updated: Long,
    val uuid: String = "",
)

@Serializable
data class BookBookmarkDto(
    val id: Long = 0,
    val bookId: String,
    val section: Int,
    val block: Int,
    val label: String = "",
    val created: Long,
)

@Serializable
data class BookProgressDto(
    val bookId: String,
    val section: Int = 0,
    val block: Int = 0,
    val scrollOffset: Int = 0,
    val readSections: String = "",
    val updated: Long = 0,
)

@Serializable
data class CrossLinkDto(
    val id: String,
    val sourceKind: String,
    val sourceBookId: String? = null,
    val sourceSection: Int? = null,
    val sourceStart: Int,
    val sourceEnd: Int,
    val targetKind: String,
    val targetBookId: String? = null,
    val targetSection: Int? = null,
    val targetStart: Int,
    val targetEnd: Int,
    val sourceLabel: String = "",
    val targetLabel: String = "",
    val note: String = "",
    val created: Long,
    val updated: Long,
)

fun BookHighlightEntity.toDto() = BookHighlightDto(id, bookId, section, blockStart, blockEnd, color, created, updated, uuid)
fun BookHighlightDto.toEntity() = BookHighlightEntity(
    id = id,
    bookId = bookId,
    section = section,
    blockStart = blockStart,
    blockEnd = blockEnd,
    color = color,
    created = created,
    updated = updated,
    uuid = uuid.ifBlank { java.util.UUID.randomUUID().toString() },
)

fun BookBookmarkEntity.toDto() = BookBookmarkDto(id, bookId, section, block, label, created)
fun BookBookmarkDto.toEntity() = BookBookmarkEntity(id = id, bookId = bookId, section = section, block = block, label = label, created = created)

fun BookProgressEntity.toDto() = BookProgressDto(bookId, section, block, scrollOffset, readSections, updated)
fun BookProgressDto.toEntity() = BookProgressEntity(bookId, section, block, scrollOffset, readSections, updated)

fun CrossLinkEntity.toDto() = CrossLinkDto(
    id, sourceKind, sourceBookId, sourceSection, sourceStart, sourceEnd,
    targetKind, targetBookId, targetSection, targetStart, targetEnd,
    sourceLabel, targetLabel, note, created, updated,
)
fun CrossLinkDto.toEntity() = CrossLinkEntity(
    id, sourceKind, sourceBookId, sourceSection, sourceStart, sourceEnd,
    targetKind, targetBookId, targetSection, targetStart, targetEnd,
    sourceLabel, targetLabel, note, created, updated,
)
