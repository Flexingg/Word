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
        PrayerGroupEntity::class, PrayerPersonEntity::class, PrayerPersonGroupEntity::class, PrayerEntity::class,
        PrayerVerseEntity::class, PrayerReminderEntity::class, MemoryCardEntity::class, MemoryReviewEntity::class,
        SyncOutboxEntity::class, SyncRemoteEntity::class, SyncMetaEntity::class,
        CatechismEntity::class, CatechismItemEntity::class,
        BookHighlightEntity::class, BookBookmarkEntity::class, BookProgressEntity::class, CrossLinkEntity::class,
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
    abstract fun prayerDao(): PrayerDao
    abstract fun memoryDao(): MemoryDao
    abstract fun catechismDao(): CatechismDao
    abstract fun bookStudyDao(): BookStudyDao

    companion object {
        const val VERSION = 10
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

        /** 4 -> 5: the prayer list (groups, people, prayers, linked passages and reminders). */
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayer_groups` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `sort` " +
                        "INTEGER NOT NULL, `created` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayer_people` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `note` " +
                        "TEXT NOT NULL, `created` INTEGER NOT NULL, `updated` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayer_person_groups` (`person_id` TEXT NOT NULL, `group_id` TEXT " +
                        "NOT NULL, PRIMARY KEY(`person_id`, `group_id`), FOREIGN KEY(`person_id`) REFERENCES " +
                        "`prayer_people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`group_id`) " +
                        "REFERENCES `prayer_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_prayer_person_groups_group_id` ON `prayer_person_groups` " +
                        "(`group_id`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayers` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `details` TEXT " +
                        "NOT NULL, `person_id` TEXT, `group_id` TEXT, `status` TEXT NOT NULL, `created` INTEGER NOT " +
                        "NULL, `updated` INTEGER NOT NULL, `answered_at` INTEGER, `answer_note` TEXT NOT NULL, " +
                        "`prayed_count` INTEGER NOT NULL, `last_prayed` INTEGER, PRIMARY KEY(`id`), FOREIGN " +
                        "KEY(`person_id`) REFERENCES `prayer_people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                        "FOREIGN KEY(`group_id`) REFERENCES `prayer_groups`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL " +
                        ")",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prayers_person_id` ON `prayers` (`person_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prayers_group_id` ON `prayers` (`group_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prayers_status` ON `prayers` (`status`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayer_verses` (`prayer_id` TEXT NOT NULL, `verse_start` INTEGER " +
                        "NOT NULL, `verse_end` INTEGER NOT NULL, PRIMARY KEY(`prayer_id`, `verse_start`, `verse_end`), " +
                        "FOREIGN KEY(`prayer_id`) REFERENCES `prayers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prayer_reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`prayer_id` TEXT NOT NULL, `minute_of_day` INTEGER NOT NULL, `days` INTEGER NOT NULL, `date` " +
                        "TEXT, `enabled` INTEGER NOT NULL DEFAULT 1, FOREIGN KEY(`prayer_id`) REFERENCES `prayers`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_prayer_reminders_prayer_id` ON `prayer_reminders` " +
                        "(`prayer_id`)",
                )
            }
        }

        /**
         * 5 -> 6: cloud sync. uuid columns on highlights and sessions (the other tables already have a stable text id
         * or a natural key), the sync bookkeeping tables, and the triggers that fill the outbox. See [SyncSchema].
         */
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = SyncSchema.migrate5To6(db)
        }

        /**
         * 6 -> 7: memory verses (spaced-repetition cards and their review log). New tables only, so nothing existing is
         * touched. Cloud sync for them arrives in 7 -> 8.
         */
        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memory_cards` (`id` TEXT NOT NULL, `verse_start` INTEGER NOT NULL, " +
                        "`verse_end` INTEGER NOT NULL, `created` INTEGER NOT NULL, `updated` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, `due` INTEGER NOT NULL, `stability` REAL NOT NULL, " +
                        "`difficulty` REAL NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, " +
                        "`state` INTEGER NOT NULL, `step` INTEGER NOT NULL, `last_review` INTEGER, " +
                        "`cloze_stage` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_cards_due` ON `memory_cards` (`due`)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_memory_cards_verse_start_verse_end` ON `memory_cards` " +
                        "(`verse_start`, `verse_end`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memory_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`card_id` TEXT NOT NULL, `reviewed_at` INTEGER NOT NULL, `rating` INTEGER NOT NULL, " +
                        "`state` INTEGER NOT NULL, `elapsed_days` REAL NOT NULL, `scheduled_days` REAL NOT NULL, " +
                        "FOREIGN KEY(`card_id`) REFERENCES `memory_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_memory_reviews_card_id_reviewed_at` ON `memory_reviews` " +
                        "(`card_id`, `reviewed_at`)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_reviews_reviewed_at` ON `memory_reviews` (`reviewed_at`)")
            }
        }

        /** 7 -> 8: memory verses sync to the cloud. No schema change; installs triggers and queues existing rows. */
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = SyncSchema.migrate7To8(db)
        }

        /**
         * 8 -> 9: catechisms. Two new tables, three columns on memory_cards (`kind` defaults to 'verse', so every existing
         * card stays a verse card) and the sync triggers of the new tables. See [SyncSchema.migrate8To9].
         */
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = SyncSchema.migrate8To9(db)
        }

        /** 9 -> 10: imported book notes, highlights, bookmarks, progress, and bidirectional cross-links. */
        val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = SyncSchema.migrate9To10(db)
        }

        /** All migrations, in order. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> =
            arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)

        fun create(context: Context): UserDatabase = builder(context, NAME).build()

        fun builder(context: Context, name: String?): RoomDatabase.Builder<UserDatabase> =
            (if (name == null) Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            else Room.databaseBuilder(context, UserDatabase::class.java, name))
                .addMigrations(*MIGRATIONS)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = SyncSchema.createTriggers(db)
                })
    }
}
