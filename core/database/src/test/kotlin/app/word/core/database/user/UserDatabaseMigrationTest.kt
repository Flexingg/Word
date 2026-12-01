package app.word.core.database.user

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration test harness. It loads the exported schema JSON (core/database/schemas, wired as test assets) and
 * validates it against the current entities. When you bump [UserDatabase.VERSION], add the new Migration to
 * [UserDatabase.MIGRATIONS] and extend [migrateAll] with `helper.runMigrationsAndValidate(NAME, <new>, true, *MIGRATIONS)`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        UserDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test fun createsVersion1FromExportedSchema() {
        helper.createDatabase("migration-test", 1).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
        }
    }

    @Test fun migration1To2KeepsDataAndAddsTheHabitTables() {
        helper.createDatabase("migration-test-3", 1).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
            db.execSQL("INSERT INTO sessions (start, `end`, kind, verse_start, verse_end, seconds) VALUES (1000, 61000, 'READ', 43003001, 43003016, 60)")
            db.execSQL("INSERT INTO chapter_progress (chapter_id, read_at, listened_at, read_count, listen_count) VALUES (43003, 5, NULL, 1, 0)")
            db.execSQL("INSERT INTO plans_subscribed (plan_id, start_date, mode) VALUES ('bible-in-a-year', '2026-10-01', 'subscription')")
            db.execSQL("INSERT INTO plan_progress (plan_id, day, completed_at, via) VALUES ('bible-in-a-year', 1, 9, 'read')")
        }
        helper.runMigrationsAndValidate("migration-test-3", 2, true, UserDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT title FROM notes WHERE id = 'a'").use { assertEquals(true, it.moveToFirst()); assertEquals("t", it.getString(0)) }
            db.query("SELECT seconds FROM sessions").use { assertEquals(true, it.moveToFirst()); assertEquals(60, it.getInt(0)) }
            db.query("SELECT read_count FROM chapter_progress WHERE chapter_id = 43003").use { assertEquals(true, it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            db.query("SELECT via FROM plan_progress").use { assertEquals(true, it.moveToFirst()); assertEquals("read", it.getString(0)) }
            // The new tables work, and milestones default to unseen.
            db.execSQL("INSERT INTO milestones (id, achieved_at) VALUES ('first_chapter', 7)")
            db.query("SELECT seen FROM milestones").use { assertEquals(true, it.moveToFirst()); assertEquals(0, it.getInt(0)) }
            db.execSQL("INSERT INTO custom_plans (id, name, description, icon, json, created) VALUES ('c1','n','d','i','{}',1)")
            db.execSQL("INSERT INTO plan_overrides (plan_id, json, updated) VALUES ('p','{}',1)")
        }
    }

    @Test fun migration2To3AddsTheFlagQueue() {
        helper.createDatabase("migration-test-4", 2).use { db ->
            db.execSQL("INSERT INTO bookmarks (verse_id, label, created) VALUES (43003016, '', 1)")
        }
        helper.runMigrationsAndValidate("migration-test-4", 3, true, UserDatabase.MIGRATION_2_3).use { db ->
            db.query("SELECT verse_id FROM bookmarks").use { assertEquals(true, it.moveToFirst()); assertEquals(43003016, it.getInt(0)) }
            db.execSQL("INSERT INTO verse_flags (verse_id, position_ms, created) VALUES (43003016, NULL, 5)")
            db.execSQL("INSERT INTO verse_flags (verse_id, position_ms, created) VALUES (43003000, 61000, 6)")
            db.query("SELECT COUNT(*) FROM verse_flags").use { assertEquals(true, it.moveToFirst()); assertEquals(2, it.getInt(0)) }
        }
    }

    @Test fun migration3To4KeepsNotesAndAddsDailyNoteColumnsAndPartners() {
        helper.createDatabase("migration-test-5", 3).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, anchor_start, anchor_end, created, updated, deleted) VALUES ('a','verse','t','b',43003016,43003016,1,1,0)")
            db.execSQL("INSERT INTO verse_flags (verse_id, position_ms, created) VALUES (43003016, NULL, 5)")
        }
        helper.runMigrationsAndValidate("migration-test-5", 4, true, UserDatabase.MIGRATION_3_4).use { db ->
            db.query("SELECT title, day, plan_id, plan_day FROM notes WHERE id = 'a'").use {
                assertEquals(true, it.moveToFirst()); assertEquals("t", it.getString(0))
                assertEquals(true, it.isNull(1)); assertEquals(true, it.isNull(2)); assertEquals(true, it.isNull(3))
            }
            db.query("SELECT verse_id FROM verse_flags").use { assertEquals(true, it.moveToFirst()); assertEquals(43003016, it.getInt(0)) }
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted, day) VALUES ('d','day','Journal','',2,2,0,'2026-11-09')")
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted, day, plan_id, plan_day) VALUES ('p','plan','Day 5','',3,3,0,'2026-11-09','bible-in-a-year',5)")
            db.execSQL("INSERT INTO plan_partners (partner_id, plan_id, name, plan_name, start_date, total_days, completed, as_of, updated) VALUES ('x','bible-in-a-year','Anna','Bible in a Year','2026-11-01',365,'1-8',10,11)")
            db.query("SELECT COUNT(*) FROM plan_partners").use { assertEquals(true, it.moveToFirst()); assertEquals(1, it.getInt(0)) }
        }
    }

    @Test fun migration4To5KeepsNotesAndAddsThePrayerTables() {
        helper.createDatabase("migration-test-6", 4).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
        }
        helper.runMigrationsAndValidate("migration-test-6", 5, true, UserDatabase.MIGRATION_4_5).use { db ->
            db.query("SELECT title FROM notes WHERE id = 'a'").use { assertEquals(true, it.moveToFirst()); assertEquals("t", it.getString(0)) }
            db.execSQL("INSERT INTO prayer_groups (id, name, sort, created) VALUES ('g','Family',0,1)")
            db.execSQL("INSERT INTO prayer_people (id, name, note, created, updated) VALUES ('p','Anna','',1,1)")
            db.execSQL("INSERT INTO prayer_person_groups (person_id, group_id) VALUES ('p','g')")
            db.execSQL(
                "INSERT INTO prayers (id, title, details, person_id, group_id, status, created, updated, answer_note, prayed_count) " +
                    "VALUES ('r','Healing','','p',NULL,'active',1,1,'',0)",
            )
            db.execSQL("INSERT INTO prayer_verses (prayer_id, verse_start, verse_end) VALUES ('r', 50004006, 50004007)")
            db.execSQL("INSERT INTO prayer_reminders (prayer_id, minute_of_day, days) VALUES ('r', 420, 127)")
            db.query("SELECT enabled FROM prayer_reminders").use { assertEquals(true, it.moveToFirst()); assertEquals(1, it.getInt(0)) }
        }
    }

    @Test fun migrateAll() {
        helper.createDatabase("migration-test-2", 1).close()
        helper.runMigrationsAndValidate("migration-test-2", UserDatabase.VERSION, true, *UserDatabase.MIGRATIONS).close()
    }
}
