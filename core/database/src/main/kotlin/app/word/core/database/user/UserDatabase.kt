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
        CustomPlanEntity::class, PlanOverrideEntity::class, MilestoneEntity::class,
    ],
    version = UserDatabase.VERSION,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun highlightDao(): HighlightDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun noteDao(): NoteDao
    abstract fun userDataDao(): UserDataDao
    abstract fun habitDao(): HabitDao
    abstract fun planDao(): PlanDao

    companion object {
        const val VERSION = 2
        const val NAME = "user.db"

        /** 1 -> 2: custom plans, per-subscription plan overrides (catch-up) and achieved milestones. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `custom_plans` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, `icon` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                        "`created` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plan_overrides` (`plan_id` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                        "`updated` INTEGER NOT NULL, PRIMARY KEY(`plan_id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `milestones` (`id` TEXT NOT NULL, `achieved_at` INTEGER NOT NULL, " +
                        "`seen` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))",
                )
            }
        }

        /** All migrations, in order. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = arrayOf(MIGRATION_1_2)

        fun create(context: Context): UserDatabase = builder(context, NAME).build()

        fun builder(context: Context, name: String?): RoomDatabase.Builder<UserDatabase> =
            (if (name == null) Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            else Room.databaseBuilder(context, UserDatabase::class.java, name))
                .addMigrations(*MIGRATIONS)
    }
}
