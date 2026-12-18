package app.word.core.database.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class HighlightDao {
    @Query("SELECT * FROM highlights ORDER BY verse_start")
    abstract fun observeAll(): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights ORDER BY verse_start")
    abstract suspend fun all(): List<HighlightEntity>

    @Query("SELECT * FROM highlights WHERE verse_end >= :start AND verse_start <= :end ORDER BY verse_start")
    abstract suspend fun overlapping(start: Int, end: Int): List<HighlightEntity>

    @Insert abstract suspend fun insert(h: HighlightEntity): Long

    @Query("DELETE FROM highlights WHERE id = :id")
    abstract suspend fun delete(id: Long)

    /** Colours [start]..[end] with [color] id, or clears them when [color] is null. */
    @Transaction
    open suspend fun applyColor(start: Int, end: Int, color: String?, now: Long) {
        val change = HighlightMath.apply(overlapping(start, end), start, end, color, now)
        change.deleteIds.forEach { delete(it) }
        change.insert.forEach { insert(it) }
    }
}

@Dao
abstract class BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY verse_id")
    abstract fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY verse_id")
    abstract suspend fun all(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(b: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE verse_id IN (:verses)")
    abstract suspend fun deleteVerses(verses: List<Int>)

    @Query("SELECT verse_id FROM bookmarks WHERE verse_id IN (:verses)")
    abstract suspend fun existing(verses: List<Int>): List<Int>

    @Query("UPDATE bookmarks SET label = :label WHERE verse_id = :verse")
    abstract suspend fun setLabel(verse: Int, label: String)

    /** If every verse is already bookmarked, removes them all; otherwise bookmarks the missing ones. Returns true if added. */
    @Transaction
    open suspend fun toggle(verses: List<Int>, now: Long): Boolean {
        val have = existing(verses).toSet()
        return if (have.size == verses.size) {
            deleteVerses(verses); false
        } else {
            verses.filter { it !in have }.forEach { insert(BookmarkEntity(verseId = it, created = now)) }
            true
        }
    }
}

@Dao
abstract class NoteDao {
    @Transaction
    @Query(
        "SELECT * FROM notes WHERE deleted = 0 " +
            "AND (:kind IS NULL OR kind = :kind) " +
            "AND (:tag IS NULL OR id IN (SELECT note_id FROM note_tags WHERE tag = :tag)) " +
            "AND (:query = '' OR title LIKE '%' || :query || '%' ESCAPE '\\' OR body_md LIKE '%' || :query || '%' ESCAPE '\\') " +
            "ORDER BY updated DESC",
    )
    abstract fun observe(query: String, kind: String?, tag: String?): Flow<List<NoteWithTags>>

    @Transaction @Query("SELECT * FROM notes WHERE id = :id")
    abstract suspend fun get(id: String): NoteWithTags?

    /** Every row including soft-deleted ones (export / backup). */
    @Transaction @Query("SELECT * FROM notes ORDER BY created, id")
    abstract suspend fun allIncludingDeleted(): List<NoteWithTags>

    /** The general note of one calendar date ([day] is ISO yyyy-MM-dd), if any. */
    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 AND kind = 'day' AND day = :day ORDER BY created LIMIT 1")
    abstract suspend fun dayNote(day: String): NoteWithTags?

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 AND kind = 'day' AND day = :day ORDER BY created LIMIT 1")
    abstract fun observeDayNote(day: String): Flow<NoteWithTags?>

    /** The note of one day of a reading plan, if any. */
    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 AND kind = 'plan' AND plan_id = :planId AND plan_day = :planDay ORDER BY created LIMIT 1")
    abstract suspend fun planDayNote(planId: String, planDay: Int): NoteWithTags?

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 AND kind = 'plan' AND plan_id = :planId AND plan_day = :planDay ORDER BY created LIMIT 1")
    abstract fun observePlanDayNote(planId: String, planDay: Int): Flow<NoteWithTags?>

    /** Plan days that have a note, to mark them in the day grid. */
    @Query("SELECT plan_day FROM notes WHERE deleted = 0 AND kind = 'plan' AND plan_id = :planId AND plan_day IS NOT NULL")
    abstract fun observePlanNoteDays(planId: String): Flow<List<Int>>

    @Query("SELECT id, kind, anchor_start, anchor_end FROM notes WHERE deleted = 0 AND anchor_start IS NOT NULL")
    abstract fun observeAnchors(): Flow<List<AnchorRow>>

    @Transaction
    @Query(
        "SELECT * FROM notes WHERE deleted = 0 AND anchor_start IS NOT NULL AND anchor_start <= :verse " +
            "AND COALESCE(anchor_end, anchor_start) >= :verse ORDER BY updated DESC",
    )
    abstract suspend fun covering(verse: Int): List<NoteWithTags>

    @Query(
        "SELECT tag, COUNT(*) AS count FROM note_tags JOIN notes ON notes.id = note_id " +
            "WHERE notes.deleted = 0 GROUP BY tag ORDER BY tag",
    )
    abstract fun observeTags(): Flow<List<TagCount>>

    @Query("SELECT COUNT(*) FROM notes WHERE deleted = 0")
    abstract fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsert(n: NoteEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertTags(t: List<NoteTagEntity>)
    @Query("DELETE FROM note_tags WHERE note_id = :id") abstract suspend fun deleteTags(id: String)

    /** Inserts or updates a note and replaces its tags. Keeps the export bookkeeping of an existing row. */
    @Transaction
    open suspend fun save(note: NoteEntity, tags: List<String>) {
        val old = get(note.id)?.note
        val merged = if (old != null) note.copy(exportPath = old.exportPath, exportHash = old.exportHash) else note
        upsert(merged)
        deleteTags(note.id)
        upsertTags(tags.map { NoteTagEntity(note.id, it) })
    }

    @Query("UPDATE notes SET deleted = :deleted WHERE id = :id")
    abstract suspend fun setDeleted(id: String, deleted: Boolean)

    @Transaction
    @Query(
        "SELECT * FROM notes WHERE deleted = 0 AND kind = 'book' AND book_id = :bookId AND book_section = :section " +
            "ORDER BY COALESCE(book_start, 0), updated DESC",
    )
    abstract fun observeBookSectionNotes(bookId: String, section: Int): Flow<List<NoteWithTags>>

    @Transaction
    @Query(
        "SELECT * FROM notes WHERE deleted = 0 AND kind = 'book' AND book_id = :bookId " +
            "ORDER BY COALESCE(book_section, 0), COALESCE(book_start, 0), updated DESC",
    )
    abstract fun observeBookNotes(bookId: String): Flow<List<NoteWithTags>>

    @Query("UPDATE notes SET export_path = :path, export_hash = :hash WHERE id = :id")
    abstract suspend fun markExported(id: String, path: String?, hash: String?)

    @Query("DELETE FROM notes WHERE id = :id")
    abstract suspend fun purge(id: String)
}

/** Bulk access for JSON backup / restore, plus the tables later phases fill. */
@Dao
abstract class UserDataDao {
    @Query("SELECT * FROM sessions ORDER BY start") abstract suspend fun sessions(): List<SessionEntity>
    @Query("SELECT * FROM chapter_progress ORDER BY chapter_id") abstract suspend fun chapterProgress(): List<ChapterProgressEntity>
    @Query("SELECT * FROM plans_subscribed ORDER BY plan_id") abstract suspend fun plansSubscribed(): List<PlanSubscribedEntity>
    @Query("SELECT * FROM plan_progress ORDER BY plan_id, day") abstract suspend fun planProgress(): List<PlanProgressEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertSessions(l: List<SessionEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertChapterProgress(l: List<ChapterProgressEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertPlansSubscribed(l: List<PlanSubscribedEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertPlanProgress(l: List<PlanProgressEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertNotes(l: List<NoteEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertNoteTags(l: List<NoteTagEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertHighlights(l: List<HighlightEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertBookmarks(l: List<BookmarkEntity>)

    @Query("DELETE FROM notes") abstract suspend fun clearNotes()
    @Query("DELETE FROM highlights") abstract suspend fun clearHighlights()
    @Query("DELETE FROM bookmarks") abstract suspend fun clearBookmarks()
    @Query("DELETE FROM sessions") abstract suspend fun clearSessions()
    @Query("DELETE FROM chapter_progress") abstract suspend fun clearChapterProgress()
    @Query("DELETE FROM plans_subscribed") abstract suspend fun clearPlansSubscribed()
    @Query("DELETE FROM plan_progress") abstract suspend fun clearPlanProgress()
}

// ----- schema v2 ---------------------------------------------------------------------------------------------------

/** Sessions, chapter progress and milestones for the habit engine. */
@Dao
abstract class HabitDao {
    @Query("SELECT * FROM sessions WHERE kind = 'READ' AND `end` >= :fromMs AND start < :untilMs")
    abstract fun readingSessions(fromMs: Long, untilMs: Long): Flow<List<SessionEntity>>

    @Query("SELECT COUNT(*) FROM chapter_progress WHERE read_at >= :fromMs AND read_at < :untilMs")
    abstract fun readChapters(fromMs: Long, untilMs: Long): Flow<Int>

    @Query("""
        SELECT start AS atMs, kind AS activity, verse_start AS verseId, seconds FROM sessions
        UNION ALL SELECT created, 'NOTE', COALESCE(anchor_start, 0), 0 FROM notes WHERE deleted = 0
        UNION ALL SELECT created, 'HIGHLIGHT', verse_start, 0 FROM highlights
        ORDER BY atMs DESC
    """)
    abstract fun studyLog(): Flow<List<StudyRecord>>

    @Query("SELECT * FROM sessions ORDER BY start") abstract fun observeSessions(): Flow<List<SessionEntity>>
    @Query("SELECT * FROM chapter_progress") abstract fun observeChapterProgress(): Flow<List<ChapterProgressEntity>>
    @Query("SELECT * FROM chapter_progress") abstract suspend fun chapterProgress(): List<ChapterProgressEntity>
    @Query("SELECT * FROM chapter_progress WHERE chapter_id = :id") abstract suspend fun progressOf(id: Int): ChapterProgressEntity?

    @Query("SELECT start FROM sessions WHERE start >= :since ORDER BY start")
    abstract suspend fun sessionStartsSince(since: Long): List<Long>

    @Query("UPDATE sessions SET `end` = :end, verse_start = :verseStart, verse_end = :verseEnd, seconds = :seconds WHERE start = :start AND kind = :kind")
    abstract suspend fun updateSession(start: Long, kind: String, end: Long, verseStart: Int, verseEnd: Int, seconds: Int): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertSession(s: SessionEntity): Long

    /** Inserts the session or, when one with the same (start, kind) exists, updates it (a session grows while it runs). */
    @Transaction
    open suspend fun upsertSession(s: SessionEntity) {
        if (updateSession(s.start, s.kind, s.end, s.verseStart, s.verseEnd, s.seconds) == 0) insertSession(s)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putProgress(p: ChapterProgressEntity)

    /** Marks a chapter read at [at]; the count only goes up if the last mark is older than [countGapMs]. */
    @Transaction
    open suspend fun markRead(chapterId: Int, at: Long, countGapMs: Long = COUNT_GAP_MS) {
        val old = progressOf(chapterId)
        val bump = old?.readAt == null || at - old.readAt >= countGapMs
        putProgress(
            (old ?: ChapterProgressEntity(chapterId)).copy(
                readAt = at,
                readCount = (old?.readCount ?: 0) + if (bump) 1 else 0,
            ),
        )
    }

    @Transaction
    open suspend fun markListened(chapterId: Int, at: Long, countGapMs: Long = COUNT_GAP_MS) {
        val old = progressOf(chapterId)
        val bump = old?.listenedAt == null || at - old.listenedAt >= countGapMs
        putProgress(
            (old ?: ChapterProgressEntity(chapterId)).copy(
                listenedAt = at,
                listenCount = (old?.listenCount ?: 0) + if (bump) 1 else 0,
            ),
        )
    }

    @Query("SELECT * FROM milestones ORDER BY achieved_at") abstract fun observeMilestones(): Flow<List<MilestoneEntity>>
    @Query("SELECT * FROM milestones ORDER BY achieved_at") abstract suspend fun milestones(): List<MilestoneEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertMilestones(l: List<MilestoneEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertMilestones(l: List<MilestoneEntity>)
    @Query("UPDATE milestones SET seen = 1 WHERE id = :id") abstract suspend fun markMilestoneSeen(id: String)
    @Query("DELETE FROM milestones") abstract suspend fun clearMilestones()

    companion object {
        /** Re-reading a chapter within this time does not count as another read. */
        const val COUNT_GAP_MS = 60 * 60 * 1000L
    }
}

/** Subscriptions, progress, custom plans and catch-up overrides. */
@Dao
abstract class PlanDao {
    @Query("SELECT * FROM plans_subscribed ORDER BY start_date, plan_id") abstract fun observeSubscribed(): Flow<List<PlanSubscribedEntity>>
    @Query("SELECT * FROM plans_subscribed ORDER BY start_date, plan_id") abstract suspend fun subscribed(): List<PlanSubscribedEntity>
    @Query("SELECT * FROM plan_progress") abstract fun observeProgress(): Flow<List<PlanProgressEntity>>
    @Query("SELECT * FROM plan_progress") abstract suspend fun progress(): List<PlanProgressEntity>
    @Query("SELECT * FROM custom_plans ORDER BY created") abstract fun observeCustom(): Flow<List<CustomPlanEntity>>
    @Query("SELECT * FROM custom_plans ORDER BY created") abstract suspend fun customPlans(): List<CustomPlanEntity>
    @Query("SELECT * FROM custom_plans WHERE id = :id") abstract suspend fun customPlan(id: String): CustomPlanEntity?
    @Query("SELECT * FROM plan_overrides") abstract fun observeOverrides(): Flow<List<PlanOverrideEntity>>
    @Query("SELECT * FROM plan_overrides") abstract suspend fun overrides(): List<PlanOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putSubscribed(p: PlanSubscribedEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putCustom(p: CustomPlanEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putOverride(o: PlanOverrideEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertProgress(p: PlanProgressEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putCustoms(l: List<CustomPlanEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putOverrides(l: List<PlanOverrideEntity>)

    @Query("DELETE FROM plan_progress WHERE plan_id = :planId AND day = :day") abstract suspend fun deleteProgress(planId: String, day: Int)
    @Query("DELETE FROM plans_subscribed WHERE plan_id = :planId") abstract suspend fun deleteSubscribed(planId: String)
    @Query("DELETE FROM plan_progress WHERE plan_id = :planId") abstract suspend fun deleteAllProgress(planId: String)
    @Query("DELETE FROM plan_overrides WHERE plan_id = :planId") abstract suspend fun deleteOverride(planId: String)
    @Query("DELETE FROM custom_plans WHERE id = :id") abstract suspend fun deleteCustom(id: String)
    @Query("DELETE FROM custom_plans") abstract suspend fun clearCustoms()
    @Query("DELETE FROM plan_overrides") abstract suspend fun clearOverrides()

    @Transaction
    open suspend fun unsubscribe(planId: String) {
        deleteSubscribed(planId); deleteAllProgress(planId); deleteOverride(planId)
    }

    @Transaction
    open suspend fun deleteCustomPlan(id: String) {
        unsubscribe(id); deleteCustom(id)
    }
}

@Dao
abstract class VerseFlagDao {
    @Query("SELECT * FROM verse_flags ORDER BY created DESC, id DESC")
    abstract fun observeAll(): Flow<List<VerseFlagEntity>>

    @Query("SELECT * FROM verse_flags ORDER BY created, id")
    abstract suspend fun all(): List<VerseFlagEntity>

    /** Flagging a verse again moves it back to the top of the queue. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(f: VerseFlagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertAll(l: List<VerseFlagEntity>)

    @Query("SELECT * FROM verse_flags WHERE verse_id = :verse")
    abstract suspend fun get(verse: Int): VerseFlagEntity?

    @Query("DELETE FROM verse_flags WHERE verse_id = :verse")
    abstract suspend fun delete(verse: Int)

    @Query("DELETE FROM verse_flags")
    abstract suspend fun clear()

    /** Flags [verse], or removes the flag if it is already there. Returns true when it was flagged. */
    @Transaction
    open suspend fun toggle(verse: Int, positionMs: Long?, now: Long): Boolean =
        if (get(verse) != null) { delete(verse); false } else { put(VerseFlagEntity(verseId = verse, positionMs = positionMs, created = now)); true }
}

@Dao
abstract class PartnerDao {
    @Query("SELECT * FROM plan_partners ORDER BY name COLLATE NOCASE, plan_name")
    abstract fun observeAll(): Flow<List<PartnerEntity>>

    @Query("SELECT * FROM plan_partners ORDER BY partner_id, plan_id")
    abstract suspend fun all(): List<PartnerEntity>

    @Query("SELECT * FROM plan_partners WHERE partner_id = :partnerId AND plan_id = :planId")
    abstract suspend fun get(partnerId: String, planId: String): PartnerEntity?

    /** A newer check-in replaces the previous one from the same partner for the same plan. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(p: PartnerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putAll(l: List<PartnerEntity>)

    /**
     * Stores [p] unless a newer check-in from the same partner for the same plan is already here (messages can arrive
     * out of order). Returns true when it was stored.
     */
    @Transaction
    open suspend fun putIfNewer(p: PartnerEntity): Boolean {
        val existing = get(p.partnerId, p.planId)
        if (existing != null && existing.asOf > p.asOf) return false
        put(p)
        return true
    }

    @Query("DELETE FROM plan_partners WHERE partner_id = :partnerId AND plan_id = :planId")
    abstract suspend fun delete(partnerId: String, planId: String)

    @Query("DELETE FROM plan_partners")
    abstract suspend fun clear()
}

// ----- schema v5 ---------------------------------------------------------------------------------------------------

/** Prayer requests, the people and groups they're for, linked passages and reminders. */
@Dao
abstract class PrayerDao {
    // groups
    @Query("SELECT * FROM prayer_groups ORDER BY sort, name COLLATE NOCASE") abstract fun observeGroups(): Flow<List<PrayerGroupEntity>>
    @Query("SELECT * FROM prayer_groups ORDER BY sort, name COLLATE NOCASE") abstract suspend fun groups(): List<PrayerGroupEntity>
    // Never REPLACE groups or people: that deletes the row first and the foreign keys would clear or cascade.
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertGroup(g: PrayerGroupEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertGroups(g: List<PrayerGroupEntity>)
    @Query("DELETE FROM prayer_groups WHERE id = :id") abstract suspend fun deleteGroup(id: String)
    @Query("SELECT COALESCE(MAX(sort), -1) + 1 FROM prayer_groups") abstract suspend fun nextGroupSort(): Int

    // people
    @Transaction @Query("SELECT * FROM prayer_people ORDER BY name COLLATE NOCASE") abstract fun observePeople(): Flow<List<PersonWithGroups>>
    @Transaction @Query("SELECT * FROM prayer_people ORDER BY name COLLATE NOCASE") abstract suspend fun people(): List<PersonWithGroups>
    @Transaction @Query("SELECT * FROM prayer_people WHERE id = :id") abstract suspend fun person(id: String): PersonWithGroups?
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertPeople(p: List<PrayerPersonEntity>)
    @Query("DELETE FROM prayer_people WHERE id = :id") abstract suspend fun deletePersonRow(id: String)
    @Query("UPDATE prayers SET person_id = NULL, updated = :now WHERE person_id = :id")
    abstract suspend fun detachPrayers(id: String, now: Long)

    @Transaction
    open suspend fun deletePerson(id: String, now: Long) {
        detachPrayers(id, now)
        deletePersonRow(id)
    }
    @Query("DELETE FROM prayer_person_groups WHERE person_id = :id") abstract suspend fun clearPersonGroups(id: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertPersonGroups(l: List<PrayerPersonGroupEntity>)
    @Query("SELECT * FROM prayer_person_groups") abstract suspend fun personGroups(): List<PrayerPersonGroupEntity>

    /** Inserts or updates a person and replaces their group memberships. An update keeps [PrayerPersonEntity.created]. */
    @Transaction
    open suspend fun savePerson(p: PrayerPersonEntity, groupIds: List<String>) {
        val old = person(p.id)?.person
        if (old != null) updatePerson(p.id, p.name, p.note, p.updated) else insertPeople(listOf(p))
        clearPersonGroups(p.id)
        insertPersonGroups(groupIds.distinct().map { PrayerPersonGroupEntity(p.id, it) })
    }

    @Query("UPDATE prayer_people SET name = :name, note = :note, updated = :updated WHERE id = :id")
    abstract suspend fun updatePerson(id: String, name: String, note: String, updated: Long)

    @Query("UPDATE prayer_groups SET name = :name WHERE id = :id")
    abstract suspend fun renameGroup(id: String, name: String)

    // prayers
    @Transaction @Query("SELECT * FROM prayers ORDER BY updated DESC") abstract fun observePrayers(): Flow<List<PrayerWithLinks>>
    @Transaction @Query("SELECT * FROM prayers ORDER BY created, id") abstract suspend fun prayers(): List<PrayerWithLinks>
    @Transaction @Query("SELECT * FROM prayers WHERE id = :id") abstract fun observePrayer(id: String): Flow<PrayerWithLinks?>
    @Transaction @Query("SELECT * FROM prayers WHERE id = :id") abstract suspend fun prayer(id: String): PrayerWithLinks?
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertPrayer(p: PrayerEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertPrayers(p: List<PrayerEntity>)
    @androidx.room.Update abstract suspend fun updatePrayer(p: PrayerEntity)
    @Query("DELETE FROM prayers WHERE id = :id") abstract suspend fun deletePrayer(id: String)

    /** Inserts or updates a prayer without touching its passages and reminders (a REPLACE would cascade-delete them). */
    @Transaction
    open suspend fun savePrayer(p: PrayerEntity) {
        if (insertPrayer(p) == -1L) updatePrayer(p)
    }

    @Query("UPDATE prayers SET prayed_count = prayed_count + 1, last_prayed = :now WHERE id = :id")
    abstract suspend fun markPrayed(id: String, now: Long)

    // passages
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertVerses(l: List<PrayerVerseEntity>)
    @Query("DELETE FROM prayer_verses WHERE prayer_id = :prayerId AND verse_start = :start AND verse_end = :end")
    abstract suspend fun deleteVerse(prayerId: String, start: Int, end: Int)
    @Query("SELECT * FROM prayer_verses") abstract suspend fun verses(): List<PrayerVerseEntity>

    // reminders
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertReminder(r: PrayerReminderEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertReminders(l: List<PrayerReminderEntity>)
    @Query("DELETE FROM prayer_reminders WHERE id = :id") abstract suspend fun deleteReminder(id: Long)
    @Query("UPDATE prayer_reminders SET enabled = :enabled WHERE id = :id") abstract suspend fun setReminderEnabled(id: Long, enabled: Boolean)
    @Query("SELECT * FROM prayer_reminders") abstract suspend fun reminders(): List<PrayerReminderEntity>
    @Query("SELECT * FROM prayer_reminders WHERE id = :id") abstract suspend fun reminder(id: Long): PrayerReminderEntity?

    /** Every reminder with its prayer's status, for the scheduler. */
    @Query("SELECT prayer_reminders.*, prayers.status AS status FROM prayer_reminders JOIN prayers ON prayers.id = prayer_id")
    abstract fun observeReminderRows(): Flow<List<ReminderRow>>

    @Query("DELETE FROM prayers") abstract suspend fun clearPrayers()
    @Query("DELETE FROM prayer_people") abstract suspend fun clearPeople()
    @Query("DELETE FROM prayer_groups") abstract suspend fun clearGroups()
}

/** Memory verse cards and their review log. */
@Dao
abstract class MemoryDao {
    @Query("SELECT * FROM memory_cards WHERE deleted = 0 ORDER BY due") abstract fun observeActive(): Flow<List<MemoryCardEntity>>
    @Query("SELECT * FROM memory_cards WHERE deleted = 0 ORDER BY due") abstract suspend fun active(): List<MemoryCardEntity>

    /** Every card including soft-deleted ones, for the backup. */
    @Query("SELECT * FROM memory_cards ORDER BY created, id") abstract suspend fun all(): List<MemoryCardEntity>
    @Query("SELECT * FROM memory_cards WHERE id = :id") abstract suspend fun card(id: String): MemoryCardEntity?
    @Query("SELECT * FROM memory_cards WHERE kind = 'verse' AND verse_start = :start AND verse_end = :end LIMIT 1")
    abstract suspend fun byRange(start: Int, end: Int): MemoryCardEntity?

    // Never REPLACE a card: that deletes the row first and the foreign key would cascade away its review log.
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(card: MemoryCardEntity)
    @Update abstract suspend fun update(card: MemoryCardEntity)

    /** Adds a card or replaces the local copy when [card] was updated later; true if the database changed. */
    @Transaction
    open suspend fun mergeCard(card: MemoryCardEntity): Boolean {
        val old = card(card.id)
        return when {
            old == null -> { insert(card); true }
            old.updated < card.updated -> { update(card); true }
            else -> false
        }
    }

    @Query("UPDATE memory_cards SET deleted = 1, updated = :now WHERE id = :id") abstract suspend fun softDelete(id: String, now: Long)

    // reviews
    @Query("SELECT * FROM memory_reviews ORDER BY reviewed_at, id") abstract suspend fun reviews(): List<MemoryReviewEntity>
    @Query("SELECT * FROM memory_reviews WHERE card_id = :cardId ORDER BY reviewed_at") abstract suspend fun reviewsOf(cardId: String): List<MemoryReviewEntity>

    /** Ignores a review already logged for the same card at the same instant, so merging a backup twice adds nothing. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertReviews(reviews: List<MemoryReviewEntity>)

    /** Reviews that were a card's first, since [since]: what the daily limit on new cards counts. */
    @Query("SELECT COUNT(*) FROM memory_reviews WHERE state = 0 AND reviewed_at >= :since")
    abstract suspend fun newCardsStartedSince(since: Long): Int

    @Query("DELETE FROM memory_reviews WHERE card_id = :id AND reviewed_at = :at")
    abstract suspend fun removeReview(id: String, at: Long): Int

    @Transaction
    open suspend fun undoReview(previous: MemoryCardEntity, at: Long): Boolean {
        val current = card(previous.id) ?: return false
        if (current.deleted || current.updated != at || removeReview(previous.id, at) != 1) return false
        update(previous)
        return true
    }

    @Query("SELECT * FROM memory_reviews WHERE reviewed_at >= :since")
    abstract suspend fun recentReviews(since: Long): List<MemoryReviewEntity>

    /** Saves the card's new schedule and logs the review that caused it, together. */
    @Transaction
    open suspend fun applyReview(card: MemoryCardEntity, review: MemoryReviewEntity) {
        update(card)
        insertReviews(listOf(review))
    }

    @Query("DELETE FROM memory_reviews") abstract suspend fun clearReviews()
    @Query("DELETE FROM memory_cards") abstract suspend fun clearCards()

    // catechism cards (kind = 'catechism')
    @Query("SELECT * FROM memory_cards WHERE kind = 'catechism' AND catechism_id = :catechismId ORDER BY created, id")
    abstract suspend fun catechismCards(catechismId: String): List<MemoryCardEntity>
    @Query("SELECT * FROM memory_cards WHERE kind = 'catechism' AND catechism_id = :catechismId AND item_id = :itemId LIMIT 1")
    abstract suspend fun catechismCard(catechismId: String, itemId: String): MemoryCardEntity?
    @Query("UPDATE memory_cards SET deleted = 1, updated = :now WHERE kind = 'catechism' AND catechism_id = :catechismId AND deleted = 0")
    abstract suspend fun softDeleteCatechismCards(catechismId: String, now: Long)
    @Query("UPDATE memory_cards SET deleted = 1, updated = :now WHERE kind = 'catechism' AND catechism_id = :catechismId AND item_id = :itemId AND deleted = 0")
    abstract suspend fun softDeleteCatechismCard(catechismId: String, itemId: String, now: Long)
}

/** Catechisms and their items. Items are only ever rewritten together with their catechism. */
@Dao
abstract class CatechismDao {
    @Transaction @Query("SELECT * FROM catechisms WHERE deleted = 0 ORDER BY title COLLATE NOCASE, created")
    abstract fun observeAll(): Flow<List<CatechismWithItems>>
    @Transaction @Query("SELECT * FROM catechisms WHERE deleted = 0 ORDER BY title COLLATE NOCASE, created")
    abstract suspend fun all(): List<CatechismWithItems>
    @Transaction @Query("SELECT * FROM catechisms WHERE id = :id")
    abstract fun observe(id: String): Flow<CatechismWithItems?>
    @Transaction @Query("SELECT * FROM catechisms WHERE id = :id")
    abstract suspend fun get(id: String): CatechismWithItems?

    /** Every row including soft-deleted ones (backup). */
    @Transaction @Query("SELECT * FROM catechisms ORDER BY created, id")
    abstract suspend fun allIncludingDeleted(): List<CatechismWithItems>

    /** The live copy of a circle catechism, if the user already learned it. */
    @Transaction @Query("SELECT * FROM catechisms WHERE deleted = 0 AND source_circle = :circle AND source_id = :sourceId LIMIT 1")
    abstract suspend fun bySource(circle: String, sourceId: String): CatechismWithItems?

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertCatechism(c: CatechismEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertItems(items: List<CatechismItemEntity>)
    @Query("DELETE FROM catechism_items WHERE catechism_id = :id") abstract suspend fun deleteItems(id: String)

    /** Saves the catechism with exactly these items (the old ones are replaced) in one transaction. */
    @Transaction
    open suspend fun save(c: CatechismEntity, items: List<CatechismItemEntity>) {
        // Not REPLACE on the parent: that deletes the row first and the foreign key would cascade the items (and fire sync triggers twice).
        if (get(c.id) == null) insertCatechism(c) else updateCatechism(c)
        deleteItems(c.id)
        upsertItems(items)
    }

    @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insertCatechism(c: CatechismEntity)
    @androidx.room.Update abstract suspend fun updateCatechism(c: CatechismEntity)

    @Query("UPDATE catechisms SET deleted = 1, updated = :now WHERE id = :id") abstract suspend fun softDelete(id: String, now: Long)
    @Query("UPDATE catechisms SET source_circle = :circle, source_id = :sourceId, source_rev = :rev, updated = :now WHERE id = :id")
    abstract suspend fun setSource(id: String, circle: String?, sourceId: String?, rev: Int?, now: Long)

    @Query("DELETE FROM catechisms") abstract suspend fun clear()
}

// ----- schema v9 ---------------------------------------------------------------------------------------------------

@Dao
abstract class BookStudyDao {
    // highlights
    @Query("SELECT * FROM book_highlights WHERE book_id = :bookId ORDER BY section, block_start")
    abstract fun observeHighlights(bookId: String): Flow<List<BookHighlightEntity>>

    @Query("SELECT * FROM book_highlights WHERE book_id = :bookId AND section = :section ORDER BY block_start")
    abstract fun observeSectionHighlights(bookId: String, section: Int): Flow<List<BookHighlightEntity>>

    @Query("SELECT * FROM book_highlights ORDER BY book_id, section, block_start")
    abstract fun observeAllHighlights(): Flow<List<BookHighlightEntity>>

    @Query("SELECT * FROM book_highlights ORDER BY book_id, section, block_start")
    abstract suspend fun allHighlights(): List<BookHighlightEntity>

    @Query(
        "SELECT * FROM book_highlights WHERE book_id = :bookId AND section = :section " +
            "AND block_end >= :start AND block_start <= :end ORDER BY block_start",
    )
    abstract suspend fun overlappingHighlights(bookId: String, section: Int, start: Int, end: Int): List<BookHighlightEntity>

    @Insert abstract suspend fun insertHighlight(h: BookHighlightEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertHighlights(l: List<BookHighlightEntity>)
    @Query("DELETE FROM book_highlights WHERE id = :id") abstract suspend fun deleteHighlight(id: Long)
    @Query("DELETE FROM book_highlights") abstract suspend fun clearHighlights()

    @Transaction
    open suspend fun applyHighlightColor(bookId: String, section: Int, start: Int, end: Int, color: String?, now: Long) {
        val change = BookHighlightMath.apply(overlappingHighlights(bookId, section, start, end), bookId, section, start, end, color, now)
        change.deleteIds.forEach { deleteHighlight(it) }
        change.insert.forEach { insertHighlight(it) }
    }

    // bookmarks
    @Query("SELECT * FROM book_bookmarks WHERE book_id = :bookId ORDER BY section, block")
    abstract fun observeBookmarks(bookId: String): Flow<List<BookBookmarkEntity>>

    @Query("SELECT * FROM book_bookmarks WHERE book_id = :bookId AND section = :section ORDER BY block")
    abstract fun observeSectionBookmarks(bookId: String, section: Int): Flow<List<BookBookmarkEntity>>

    @Query("SELECT * FROM book_bookmarks ORDER BY book_id, section, block")
    abstract suspend fun allBookmarks(): List<BookBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertBookmark(b: BookBookmarkEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertBookmarks(l: List<BookBookmarkEntity>)

    @Query("SELECT * FROM book_bookmarks WHERE book_id = :bookId AND section = :section AND block = :block LIMIT 1")
    abstract suspend fun getBookmark(bookId: String, section: Int, block: Int): BookBookmarkEntity?

    @Query("DELETE FROM book_bookmarks WHERE book_id = :bookId AND section = :section AND block = :block")
    abstract suspend fun deleteBookmark(bookId: String, section: Int, block: Int)

    @Query("UPDATE book_bookmarks SET label = :label WHERE book_id = :bookId AND section = :section AND block = :block")
    abstract suspend fun setBookmarkLabel(bookId: String, section: Int, block: Int, label: String)

    @Query("DELETE FROM book_bookmarks") abstract suspend fun clearBookmarks()

    @Transaction
    open suspend fun toggleBookmark(bookId: String, section: Int, block: Int, now: Long): Boolean =
        if (getBookmark(bookId, section, block) != null) {
            deleteBookmark(bookId, section, block)
            false
        } else {
            insertBookmark(BookBookmarkEntity(bookId = bookId, section = section, block = block, created = now))
            true
        }

    // progress
    @Query("SELECT * FROM book_progress ORDER BY updated DESC")
    abstract fun observeAllProgress(): Flow<List<BookProgressEntity>>

    @Query("SELECT * FROM book_progress WHERE book_id = :bookId")
    abstract fun observeProgress(bookId: String): Flow<BookProgressEntity?>

    @Query("SELECT * FROM book_progress ORDER BY book_id")
    abstract suspend fun allProgress(): List<BookProgressEntity>

    @Query("SELECT * FROM book_progress WHERE book_id = :bookId")
    abstract suspend fun getProgress(bookId: String): BookProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertProgress(p: BookProgressEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertAllProgress(l: List<BookProgressEntity>)
    @Query("DELETE FROM book_progress") abstract suspend fun clearProgress()

    // cross-links
    @Query("SELECT * FROM cross_links ORDER BY updated DESC")
    abstract fun observeAllCrossLinks(): Flow<List<CrossLinkEntity>>

    @Query("SELECT * FROM cross_links ORDER BY created, id")
    abstract suspend fun allCrossLinks(): List<CrossLinkEntity>

    @Query(
        "SELECT * FROM cross_links WHERE " +
            "(source_kind = 'bible' AND source_start <= :verseEnd AND source_end >= :verseStart) OR " +
            "(target_kind = 'bible' AND target_start <= :verseEnd AND target_end >= :verseStart) " +
            "ORDER BY updated DESC",
    )
    abstract fun observeLinksForBible(verseStart: Int, verseEnd: Int): Flow<List<CrossLinkEntity>>

    @Query(
        "SELECT * FROM cross_links WHERE " +
            "(source_kind = 'book' AND source_book_id = :bookId AND source_section = :section) OR " +
            "(target_kind = 'book' AND target_book_id = :bookId AND target_section = :section) " +
            "ORDER BY updated DESC",
    )
    abstract fun observeLinksForBookSection(bookId: String, section: Int): Flow<List<CrossLinkEntity>>

    @Query(
        "SELECT * FROM cross_links WHERE " +
            "(source_kind = 'book' AND source_book_id = :bookId) OR " +
            "(target_kind = 'book' AND target_book_id = :bookId) " +
            "ORDER BY updated DESC",
    )
    abstract fun observeLinksForBook(bookId: String): Flow<List<CrossLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertCrossLink(link: CrossLinkEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun insertCrossLinks(l: List<CrossLinkEntity>)
    @Query("DELETE FROM cross_links WHERE id = :id") abstract suspend fun deleteCrossLink(id: String)
    @Query("DELETE FROM cross_links") abstract suspend fun clearCrossLinks()
}

data class StudyRecord(val atMs: Long, val activity: String, val verseId: Int, val seconds: Int)
