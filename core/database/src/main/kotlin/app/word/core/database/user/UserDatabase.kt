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
        CustomPlanEntity::class, PlanOverrideEntity::class, MilestoneEntity::class, VerseFlagEntity::class, PartnerEntity::class,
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
    abstract fun verseFlagDao(): VerseFlagDao
    abstract fun partnerDao(): PartnerDao

    companion object {
        const val VERSION = 4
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

        /** 2 -> 3: verses flagged while listening (the study queue). */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `verse_flags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`verse_id` INTEGER NOT NULL, `position_ms` INTEGER, `created` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_verse_flags_verse_id` ON `verse_flags` (`verse_id`)")
            }
        }

        /** 3 -> 4: daily notes (date and plan-day columns on notes) and the reading partners table. */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `day` TEXT")
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `plan_id` TEXT")
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `plan_day` INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_day` ON `notes` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_plan_id_plan_day` ON `notes` (`plan_id`, `plan_day`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plan_partners` (`partner_id` TEXT NOT NULL, `plan_id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, `plan_name` TEXT NOT NULL, `start_date` TEXT NOT NULL, " +
                        "`total_days` INTEGER NOT NULL, `completed` TEXT NOT NULL, `as_of` INTEGER NOT NULL, " +
                        "`updated` INTEGER NOT NULL, PRIMARY KEY(`partner_id`, `plan_id`))",
                )
            }
        }

        /** All migrations, in order. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun create(context: Context): UserDatabase = builder(context, NAME).build()

        fun builder(context: Context, name: String?): RoomDatabase.Builder<UserDatabase> =
            (if (name == null) Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            else Room.databaseBuilder(context, UserDatabase::class.java, name))
                .addMigrations(*MIGRATIONS)
    }
}
