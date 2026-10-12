package app.word.core.database.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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
