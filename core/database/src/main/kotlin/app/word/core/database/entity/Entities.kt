package app.word.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

// Entities mirror tools/pipeline/build_bible_db.py SCHEMA exactly (Room validates the asset against them).

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: Int,
    @ColumnInfo(name = "osis") val osis: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "abbrev") val abbrev: String,
    @ColumnInfo(name = "testament") val testament: String,
    @ColumnInfo(name = "chapter_count") val chapterCount: Int,
    @ColumnInfo(name = "aliases") val aliases: String,
)

@Entity(tableName = "chapters", primaryKeys = ["book", "chapter"])
data class ChapterEntity(
    @ColumnInfo(name = "book") val book: Int,
    @ColumnInfo(name = "chapter") val chapter: Int,
    @ColumnInfo(name = "verse_count") val verseCount: Int,
)

@Entity(tableName = "verses")
data class VerseEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: Int,
    @ColumnInfo(name = "book") val book: Int,
    @ColumnInfo(name = "chapter") val chapter: Int,
    @ColumnInfo(name = "verse") val verse: Int,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "tokens") val tokens: String,
    @ColumnInfo(name = "para") val para: Int,
)

@Entity(tableName = "headings", indices = [Index("verse_id")])
data class HeadingEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: Int,
    @ColumnInfo(name = "verse_id") val verseId: Int,
    @ColumnInfo(name = "level") val level: Int,
    @ColumnInfo(name = "text") val text: String,
)

@Entity(tableName = "footnotes", indices = [Index("verse_id")])
data class FootnoteEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: Int,
    @ColumnInfo(name = "verse_id") val verseId: Int,
    @ColumnInfo(name = "marker") val marker: String,
    @ColumnInfo(name = "pos") val pos: Int,
    @ColumnInfo(name = "text") val text: String,
)

/** Standalone FTS4 table; docid = verses.id. Text is the verse text with non-word chars replaced by spaces. */
@Fts4(tokenizer = FtsOptions.TOKENIZER_PORTER)
@Entity(tableName = "verses_fts")
data class VerseFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Int,
    @ColumnInfo(name = "text") val text: String,
)

@Entity(tableName = "lexicon")
data class LexiconEntity(
    @PrimaryKey @ColumnInfo(name = "strongs") val strongs: String,
    @ColumnInfo(name = "lemma") val lemma: String,
    @ColumnInfo(name = "translit") val translit: String,
    @ColumnInfo(name = "pronunciation") val pronunciation: String,
    @ColumnInfo(name = "definition") val definition: String,
    @ColumnInfo(name = "derivation") val derivation: String,
    @ColumnInfo(name = "see_also") val seeAlso: String,
)

@Entity(tableName = "strongs_occ", primaryKeys = ["strongs", "verse_id"])
data class StrongsOccEntity(
    @ColumnInfo(name = "strongs") val strongs: String,
    @ColumnInfo(name = "verse_id") val verseId: Int,
)

@Entity(tableName = "cross_refs", primaryKeys = ["from_verse", "to_start", "to_end"])
data class CrossRefEntity(
    @ColumnInfo(name = "from_verse") val fromVerse: Int,
    @ColumnInfo(name = "to_start") val toStart: Int,
    @ColumnInfo(name = "to_end") val toEnd: Int,
    @ColumnInfo(name = "votes") val votes: Int,
)

@Entity(tableName = "plans")
data class PlanEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "total_days") val totalDays: Int,
    @ColumnInfo(name = "icon") val icon: String,
    @ColumnInfo(name = "json") val json: String,
)

@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
)
