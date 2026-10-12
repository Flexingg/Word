package app.word.core.database.user

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The user's own, writable data (separate from the read-only BibleDatabase asset). Never use destructive
 * migration here: add a Migration for every schema bump and test it (see UserDatabaseMigrationTest and
 * core/database/schemas/app.word.core.database.user.UserDatabase).
 */
@Database(
    entities = [
        HighlightEntity::class, BookmarkEntity::class, NoteEntity::class, NoteTagEntity::class,
        SessionEntity::class, ChapterProgressEntity::class, PlanSubscribedEntity::class, PlanProgressEntity::class,
    ],
    version = UserDatabase.VERSION,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun highlightDao(): HighlightDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun noteDao(): NoteDao
    abstract fun userDataDao(): UserDataDao

    companion object {
        const val VERSION = 1
        const val NAME = "user.db"

        /** All migrations, in order. Empty while the schema is at version 1. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = emptyArray()

        fun create(context: Context): UserDatabase = builder(context, NAME).build()

        fun builder(context: Context, name: String?): RoomDatabase.Builder<UserDatabase> =
            (if (name == null) Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            else Room.databaseBuilder(context, UserDatabase::class.java, name))
                .addMigrations(*MIGRATIONS)
    }
}
