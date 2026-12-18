package app.word.core.data

import app.word.core.database.user.MemoryCardEntity
import app.word.core.database.user.MemoryDao
import app.word.core.database.user.MemoryReviewEntity
import app.word.core.model.VerseId
import app.word.core.model.memory.CardState
import app.word.core.model.memory.DAY_MS
import app.word.core.model.memory.Fsrs
import app.word.core.model.memory.FsrsCard
import app.word.core.model.memory.MemoryCsv
import app.word.core.model.memory.MemoryCsvRow
import app.word.core.model.memory.ProgressiveCloze
import app.word.core.model.memory.ReviewRating
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A verse (or range), or a catechism item, being memorized: what it is, how well it is known, and when to review it next. */
data class MemoryCard(
    val id: String,
    val verseStart: Int,
    val verseEnd: Int,
    val created: Long,
    val updated: Long,
    val schedule: FsrsCard,
    /** How much of the verse is hidden, 0 (read it) to 4 (first letters only); see [ProgressiveCloze]. */
    val clozeStage: Int,
    /** `verse` or `catechism`. A catechism card has no verse ([verseStart] = [verseEnd] = 0): it is item [itemId] of catechism [catechismId]. */
    val kind: String = MemoryCardEntity.KIND_VERSE,
    val catechismId: String? = null,
    val itemId: String? = null,
) {
    val isCatechism: Boolean get() = kind == MemoryCardEntity.KIND_CATECHISM

    val isNew: Boolean get() = schedule.state == CardState.NEW

    /** Known well: a graduated card whose memory is expected to last three weeks or more (Anki's "mature"). */
    val isMature: Boolean get() = schedule.state == CardState.REVIEW && schedule.stability >= MATURE_STABILITY_DAYS

    fun isDue(now: Long): Boolean = schedule.due <= now

    companion object {
        const val MATURE_STABILITY_DAYS = 21.0
    }
}

/** A card's verse text and reference as shown on screen. */
data class MemoryVerse(val reference: String, val text: String)

sealed interface AddMemoryResult {
    val cardId: String
    data class Added(override val cardId: String) : AddMemoryResult
    data class AlreadyThere(override val cardId: String) : AddMemoryResult
}

/**
 * Memory verses: cards scheduled by [Fsrs], their review log, and the bundled verse text they show. Only the user's
 * own database is touched; nothing leaves the device.
 */
@Singleton
class MemoryRepository @Inject constructor(
    private val dao: MemoryDao,
    private val bible: BibleRepository,
) {
    val fsrs = Fsrs()

    /** Live cards, verses and catechism items alike (soft-deleted ones left out), soonest due first. */
    val cards: Flow<List<MemoryCard>> = dao.observeActive().map { l -> l.map { it.toModel() } }

    /** Live verse cards only: what the verse deck lists. */
    val verseCards: Flow<List<MemoryCard>> = cards.map { l -> l.filter { !it.isCatechism } }

    /**
     * How many cards a review session would hold right now: due cards plus the new cards still allowed today. Re-checked
     * every minute because cards fall due as time passes without any database change.
     */
    fun observeQueueSize(catechismId: String? = null): Flow<Int> {
        val ticks = flow { while (true) { emit(Unit); delay(60_000) } }
        return combine(cards, ticks) { all, _ -> all }.map { all -> buildQueue(all, System.currentTimeMillis(), catechismId).size }
    }

    /**
     * The cards to review at [now], in the order to show them (see [MemoryQueue.build]). Catechism cards are in the
     * queue like verse cards; [catechismId] narrows it to the cards of one catechism.
     */
    suspend fun queue(now: Long = System.currentTimeMillis(), catechismId: String? = null): List<MemoryCard> =
        buildQueue(dao.active().map { it.toModel() }, now, catechismId)

    private suspend fun buildQueue(all: List<MemoryCard>, now: Long, catechismId: String? = null): List<MemoryCard> {
        val started = dao.newCardsStartedSince(startOfDay(now))
        val pool = if (catechismId == null) all else all.filter { it.catechismId == catechismId }
        return MemoryQueue.build(pool, now, newAllowance = (NEW_CARDS_PER_DAY - started).coerceAtLeast(0))
    }

    /** Adds a card for the verses [start]..[end] (VerseId values), unless one already exists. */
    suspend fun add(start: Int, end: Int = start, now: Long = System.currentTimeMillis()): AddMemoryResult {
        val first = minOf(start, end)
        val last = maxOf(start, end)
        val old = dao.byRange(first, last)
        if (old != null && !old.deleted) return AddMemoryResult.AlreadyThere(old.id)
        val fresh = MemoryCardEntity(old?.id ?: UUID.randomUUID().toString(), first, last, created = old?.created ?: now, updated = now, due = now)
        if (old == null) dao.insert(fresh) else dao.update(fresh) // a deleted card comes back as a fresh one, keeping its history
        return AddMemoryResult.Added(fresh.id)
    }

    /** The next state of [card] for each button. */
    fun preview(card: MemoryCard, now: Long = System.currentTimeMillis()): Map<ReviewRating, FsrsCard> = fsrs.preview(card.schedule, now)

    /** Grades [card], saves its new schedule and cloze stage, and logs the review. Returns the updated card. */
    suspend fun review(card: MemoryCard, rating: ReviewRating, now: Long = System.currentTimeMillis()): MemoryCard {
        val before = card.schedule
        val after = fsrs.review(before, rating, now)
        val updated = card.copy(
            updated = now,
            schedule = after,
            clozeStage = ProgressiveCloze.nextStage(card.clozeStage, rating, after.stability),
        )
        val elapsedDays = before.lastReview?.let { (now - it) / DAY_MS.toDouble() } ?: 0.0
        val log = MemoryReviewEntity(
            cardId = card.id, reviewedAt = now, rating = rating.value, state = before.state.id,
            elapsedDays = elapsedDays, scheduledDays = (after.due - now) / DAY_MS.toDouble(),
        )
        dao.applyReview(updated.toEntity(), log)
        return updated
    }

    suspend fun undo(card: MemoryCard, at: Long): Boolean =
        dao.undoReview(card.copy(updated = System.currentTimeMillis()).toEntity(), at)

    suspend fun snooze(card: MemoryCard) {
        val now = System.currentTimeMillis()
        val current = dao.card(card.id) ?: return
        if (!current.deleted && current.updated == card.updated) {
            dao.update(current.copy(updated = now, due = now + 3600000L))
        }
    }

    suspend fun weeklyRecall(): String {
        val reviews = dao.recentReviews(System.currentTimeMillis() - 7 * DAY_MS)
        val recalled = reviews.count { it.rating != ReviewRating.AGAIN.value }
        return if (reviews.isEmpty()) "No reviews in the last 7 days"
        else "Last 7 days · $recalled of ${reviews.size} recalled (${100 * recalled / reviews.size}%)"
    }

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) = dao.softDelete(id, now)

    /** Makes the card brand new again (keeps the verse and the review log). */
    suspend fun resetProgress(id: String, now: Long = System.currentTimeMillis()) {
        val old = dao.card(id) ?: return
        dao.update(old.copy(updated = now, due = now, stability = 0.0, difficulty = 0.0, reps = 0, lapses = 0, state = 0, step = 0, lastReview = null, clozeStage = 0))
    }

    /** The reference and text of [card] from the bundled Bible (long ranges are cut at [MAX_VERSES] verses). */
    suspend fun verse(card: MemoryCard): MemoryVerse {
        val start = VerseId(card.verseStart)
        val end = VerseId(card.verseEnd)
        val reference = bible.label(start, end)
        val (verses, _) = bible.verseRange(start, end, MAX_VERSES)
        return MemoryVerse(reference, verses.joinToString(" ") { it.second })
    }

    /** The deck as CSV (reference, text, due date, interval in days). */
    suspend fun exportCsv(zone: ZoneId = ZoneId.systemDefault()): String {
        val rows = dao.active().map { it.toModel() }.filter { !it.isCatechism }.map { card ->
            val verse = verse(card)
            val interval = card.schedule.lastReview?.let { (card.schedule.due - it) / DAY_MS.toDouble() } ?: 0.0
            val due = LocalDate.ofInstant(Instant.ofEpochMilli(card.schedule.due), zone).toString()
            MemoryCsvRow(verse.reference, verse.text, due, Math.round(interval * 10) / 10.0)
        }
        return MemoryCsv.encode(rows)
    }

    private fun startOfDay(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        /** How many never-reviewed cards a day's reviewing starts, so adding many verses does not bury the user. */
        const val NEW_CARDS_PER_DAY = 5
        const val MAX_VERSES = 40
    }
}

/** Picks and orders the cards of a review session. Pure so it can be tested without a database. */
object MemoryQueue {
    /**
     * Cards due at [now], most overdue first (cards in the minute-long learning steps come first naturally), followed by
     * up to [newAllowance] new cards in the order they were added.
     */
    fun build(cards: List<MemoryCard>, now: Long, newAllowance: Int): List<MemoryCard> {
        val due = cards.filter { !it.isNew && it.isDue(now) }.sortedBy { it.schedule.due }
        val fresh = cards.filter { it.isNew && it.isDue(now) }.sortedBy { it.created }.take(newAllowance)
        return due + fresh
    }
}

internal fun MemoryCardEntity.toModel() = MemoryCard(
    id = id, verseStart = verseStart, verseEnd = verseEnd, created = created, updated = updated, clozeStage = clozeStage,
    kind = kind, catechismId = catechismId, itemId = itemId,
    schedule = FsrsCard(
        due = due, state = CardState.of(state), step = step, stability = stability, difficulty = difficulty,
        lastReview = lastReview, reps = reps, lapses = lapses,
    ),
)

internal fun MemoryCard.toEntity(deleted: Boolean = false) = MemoryCardEntity(
    id = id, verseStart = verseStart, verseEnd = verseEnd, created = created, updated = updated, deleted = deleted,
    due = schedule.due, stability = schedule.stability, difficulty = schedule.difficulty, reps = schedule.reps,
    lapses = schedule.lapses, state = schedule.state.id, step = schedule.step, lastReview = schedule.lastReview,
    clozeStage = clozeStage, kind = kind, catechismId = catechismId, itemId = itemId,
)
