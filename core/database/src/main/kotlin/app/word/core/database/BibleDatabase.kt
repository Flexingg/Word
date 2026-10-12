package app.word.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import app.word.core.database.dao.BookDao
import app.word.core.database.dao.CrossRefDao
import app.word.core.database.dao.LexiconDao
import app.word.core.database.dao.MetaDao
import app.word.core.database.dao.VerseDao
import app.word.core.database.entity.BookEntity
import app.word.core.database.entity.ChapterEntity
import app.word.core.database.entity.CrossRefEntity
import app.word.core.database.entity.FootnoteEntity
import app.word.core.database.entity.HeadingEntity
import app.word.core.database.entity.LexiconEntity
import app.word.core.database.entity.MetaEntity
import app.word.core.database.entity.PlanEntity
import app.word.core.database.entity.StrongsOccEntity
import app.word.core.database.entity.VerseEntity
import app.word.core.database.entity.VerseFtsEntity

/**
 * Read-only Bible content, shipped as the prebuilt asset `bible.db`.
 * [version] equals the asset's `PRAGMA user_version` (see tools/pipeline). When the asset is rebuilt with a
 * higher version, bump both; the destructive fallback makes Room re-copy the asset.
 */
@Database(
    entities = [
        BookEntity::class, ChapterEntity::class, VerseEntity::class, HeadingEntity::class,
        FootnoteEntity::class, VerseFtsEntity::class, LexiconEntity::class, StrongsOccEntity::class,
        CrossRefEntity::class, PlanEntity::class, MetaEntity::class,
    ],
    version = BibleDatabase.VERSION,
    exportSchema = true,
)
abstract class BibleDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun verseDao(): VerseDao
    abstract fun lexiconDao(): LexiconDao
    abstract fun crossRefDao(): CrossRefDao
    abstract fun metaDao(): MetaDao

    companion object {
        const val VERSION = 1
        const val ASSET = "bible.db"
        const val NAME = "bible.db"

        fun create(context: Context): BibleDatabase =
            builder(context, NAME).build()

        fun builder(context: Context, name: String?): RoomDatabase.Builder<BibleDatabase> =
            (if (name == null) Room.inMemoryDatabaseBuilder(context, BibleDatabase::class.java)
            else Room.databaseBuilder(context, BibleDatabase::class.java, name))
                .createFromAsset(ASSET)
                .fallbackToDestructiveMigration(dropAllTables = true)
    }
}
