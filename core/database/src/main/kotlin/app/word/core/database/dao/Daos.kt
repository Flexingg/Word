package app.word.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import app.word.core.database.entity.BookEntity
import app.word.core.database.entity.CrossRefEntity
import app.word.core.database.entity.FootnoteEntity
import app.word.core.database.entity.HeadingEntity
import app.word.core.database.entity.LexiconEntity
import app.word.core.database.entity.MetaEntity
import app.word.core.database.entity.PlanEntity
import app.word.core.database.entity.VerseEntity

/** Raw FTS row; [offsets] is SQLite's `offsets()` string ("col term byteOffset size" quadruples). */
data class SearchRow(val id: Int, val text: String, val offsets: String)

/** Lightweight projection of lexicon entries for search indexing. */
data class LexiconHead(val strongs: String, val lemma: String, val translit: String)


@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY id")
    suspend fun all(): List<BookEntity>

    @Query("SELECT verse_count FROM chapters WHERE book = :book AND chapter = :chapter")
    suspend fun verseCount(book: Int, chapter: Int): Int?
}

@Dao
interface VerseDao {
    @Query("SELECT * FROM verses WHERE book = :book AND chapter = :chapter ORDER BY verse")
    suspend fun chapter(book: Int, chapter: Int): List<VerseEntity>

    @Query("SELECT * FROM headings WHERE verse_id BETWEEN :from AND :to ORDER BY id")
    suspend fun headings(from: Int, to: Int): List<HeadingEntity>

    @Query("SELECT * FROM footnotes WHERE verse_id BETWEEN :from AND :to ORDER BY id")
    suspend fun footnotes(from: Int, to: Int): List<FootnoteEntity>

    @Query("SELECT * FROM verses WHERE id = :id")
    suspend fun verse(id: Int): VerseEntity?

    /** Verses per chapter, for every chapter of the Bible (plan balancing, progress). */
    @Query("SELECT book, chapter, COUNT(*) AS n FROM verses GROUP BY book, chapter")
    suspend fun verseCounts(): List<ChapterVerseCount>

    @Query("SELECT * FROM verses WHERE id BETWEEN :from AND :to ORDER BY id")
    suspend fun range(from: Int, to: Int): List<VerseEntity>

    @Query("SELECT * FROM verses WHERE id BETWEEN :from AND :to ORDER BY id LIMIT :limit")
    suspend fun rangeLimited(from: Int, to: Int, limit: Int): List<VerseEntity>

    /** [match] must already be a valid FTS4 MATCH expression. Results in canonical Bible order. */
    @Query(
        "SELECT v.id AS id, v.text AS text, offsets(verses_fts) AS offsets " +
            "FROM verses_fts JOIN verses v ON v.id = verses_fts.docid " +
            "WHERE verses_fts MATCH :match AND v.book BETWEEN :minBook AND :maxBook " +
            "ORDER BY v.id LIMIT :limit OFFSET :offset",
    )
    suspend fun search(match: String, minBook: Int, maxBook: Int, limit: Int, offset: Int): List<SearchRow>
}

@Dao
interface LexiconDao {
    @Query("SELECT strongs, lemma, translit FROM lexicon")
    suspend fun allHeads(): List<LexiconHead>

    @Query("SELECT * FROM lexicon WHERE strongs = :strongs")
    suspend fun entry(strongs: String): LexiconEntity?

    @Query("SELECT COUNT(*) FROM strongs_occ o JOIN verses v ON v.id = o.verse_id WHERE o.strongs = :strongs AND v.book BETWEEN :lo AND :hi")
    suspend fun occurrenceCount(strongs: String, lo: Int = 1, hi: Int = 66): Int

    @Query(
        "SELECT v.* FROM strongs_occ o JOIN verses v ON v.id = o.verse_id " +
            "WHERE o.strongs = :strongs AND v.book BETWEEN :lo AND :hi ORDER BY o.verse_id LIMIT :limit OFFSET :offset",
    )
    suspend fun occurrences(strongs: String, limit: Int, offset: Int, lo: Int = 1, hi: Int = 66): List<VerseEntity>
}

@Dao
interface CrossRefDao {
    @Query("SELECT * FROM cross_refs WHERE from_verse = :verse ORDER BY votes DESC, to_start")
    suspend fun forVerse(verse: Int): List<CrossRefEntity>
}

@Dao
interface MetaDao {
    @Query("SELECT * FROM meta ORDER BY key")
    suspend fun all(): List<MetaEntity>

    @Query("SELECT value FROM meta WHERE key = :key")
    suspend fun value(key: String): String?

    @Query("SELECT * FROM plans ORDER BY id")
    suspend fun plans(): List<PlanEntity>
}

data class ChapterVerseCount(val book: Int, val chapter: Int, val n: Int)
