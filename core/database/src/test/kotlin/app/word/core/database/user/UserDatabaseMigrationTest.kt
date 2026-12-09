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

    @Test fun migration5To6KeepsEveryRowAndAddsSyncIdsAndTriggers() {
        helper.createDatabase("migration-test-7", 5).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
            db.execSQL("INSERT INTO note_tags (note_id, tag) VALUES ('a','faith')")
            for (i in 1..3) db.execSQL("INSERT INTO highlights (verse_start, verse_end, color, created, updated) VALUES (${43003000 + i}, ${43003000 + i}, 'red', $i, $i)")
            for (i in 1..2) db.execSQL("INSERT INTO sessions (start, `end`, kind, verse_start, verse_end, seconds) VALUES (${i * 1000}, ${i * 1000 + 600}, 'READ', 1, 2, 60)")
            db.execSQL("INSERT INTO bookmarks (verse_id, label, created) VALUES (43003016, 'x', 1)")
            db.execSQL("INSERT INTO chapter_progress (chapter_id, read_at, listened_at, read_count, listen_count) VALUES (43003, 5, NULL, 1, 0)")
            db.execSQL("INSERT INTO plans_subscribed (plan_id, start_date, mode) VALUES ('p', '2026-10-01', 'subscription')")
            db.execSQL("INSERT INTO plan_progress (plan_id, day, completed_at, via) VALUES ('p', 1, 9, 'read')")
            db.execSQL("INSERT INTO prayer_groups (id, name, sort, created) VALUES ('g','Family',0,1)")
        }
        helper.runMigrationsAndValidate("migration-test-7", 6, true, UserDatabase.MIGRATION_5_6).use { db ->
            // Nothing lost.
            fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
            assertEquals(1, count("notes")); assertEquals(1, count("note_tags")); assertEquals(3, count("highlights"))
            assertEquals(2, count("sessions")); assertEquals(1, count("bookmarks")); assertEquals(1, count("chapter_progress"))
            assertEquals(1, count("plans_subscribed")); assertEquals(1, count("plan_progress")); assertEquals(1, count("prayer_groups"))
            // Every existing highlight and session got its own uuid.
            for (table in listOf("highlights", "sessions")) {
                val ids = db.query("SELECT uuid FROM $table").use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
                assertEquals(ids.size, ids.toSet().size)
                val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
                assertEquals("bad uuid in $table: $ids", true, ids.all { uuid.matches(it) })
            }
            db.query("SELECT verse_start, color FROM highlights ORDER BY verse_start").use { it.moveToFirst(); assertEquals(43003001, it.getInt(0)); assertEquals("red", it.getString(1)) }
            // The migration itself does not mark anything dirty (the first sign-in seeds the outbox), the triggers do from now on.
            assertEquals(0, count("sync_outbox"))
            db.execSQL("INSERT INTO bookmarks (verse_id, label, created) VALUES (1001001, '', 2)")
            db.execSQL("DELETE FROM highlights WHERE verse_start = 43003001")
            db.execSQL("UPDATE notes SET title = 'new' WHERE id = 'a'")
            db.execSQL("UPDATE notes SET export_path = 'x.md' WHERE id = 'a'") // export bookkeeping is not a content change
            db.execSQL("INSERT INTO plan_progress (plan_id, day, completed_at, via) VALUES ('p', 2, 10, 'listen')")
            val dirty = db.query("SELECT collection, doc_id FROM sync_outbox").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(0) to c.getString(1) else null }.toList()
            }
            assertEquals(true, ("bookmarks" to "1001001") in dirty)
            assertEquals(true, ("notes" to "a") in dirty)
            assertEquals(true, ("plans" to "p") in dirty)
            assertEquals("a deleted highlight is recorded under its uuid", 1, dirty.count { it.first == "highlights" })
            // Changes made while applying cloud data are not recorded.
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("INSERT INTO sync_meta (key, value) VALUES ('applying', '1')")
            db.execSQL("INSERT INTO bookmarks (verse_id, label, created) VALUES (2002002, '', 2)")
            db.execSQL("DELETE FROM sync_meta WHERE key = 'applying'")
            assertEquals(0, count("sync_outbox"))
        }
    }

    @Test fun migration6To7AddsTheMemoryTablesAndKeepsEverythingElse() {
        helper.createDatabase("migration-test-8", 6).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('a','free','t','b',1,1,0)")
            db.execSQL("INSERT INTO bookmarks (verse_id, label, created) VALUES (43003016, 'x', 1)")
        }
        helper.runMigrationsAndValidate("migration-test-8", 7, true, UserDatabase.MIGRATION_6_7).use { db ->
            db.query("SELECT title FROM notes WHERE id = 'a'").use { assertEquals(true, it.moveToFirst()); assertEquals("t", it.getString(0)) }
            db.execSQL(
                "INSERT INTO memory_cards (id, verse_start, verse_end, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, last_review, cloze_stage) " +
                    "VALUES ('c', 43003016, 43003016, 1, 1, 0, 5, 0.0, 0.0, 0, 0, 0, 0, NULL, 0)",
            )
            db.execSQL("INSERT INTO memory_reviews (card_id, reviewed_at, rating, state, elapsed_days, scheduled_days) VALUES ('c', 9, 3, 0, 0.0, 0.0069)")
            db.query("SELECT COUNT(*) FROM memory_reviews").use { assertEquals(true, it.moveToFirst()); assertEquals(1, it.getInt(0)) }
            // At version 7 the memory tables have no sync triggers yet (installed by 7 -> 8): changing them queues nothing.
            db.query("SELECT COUNT(*) FROM sync_outbox WHERE collection LIKE 'memory%'").use { assertEquals(true, it.moveToFirst()); assertEquals(0, it.getInt(0)) }
        }
    }

    @Test fun migration7To8InstallsMemorySyncTriggersAndQueuesExistingRows() {
        helper.createDatabase("migration-test-9", 7).use { db ->
            db.execSQL(
                "INSERT INTO memory_cards (id, verse_start, verse_end, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, last_review, cloze_stage) " +
                    "VALUES ('c', 43003016, 43003016, 1, 7, 0, 5, 0.0, 0.0, 0, 0, 0, 0, NULL, 0)",
            )
            db.execSQL("INSERT INTO memory_reviews (card_id, reviewed_at, rating, state, elapsed_days, scheduled_days) VALUES ('c', 9, 3, 0, 0.0, 0.0069)")
        }
        helper.runMigrationsAndValidate("migration-test-9", 8, true, UserDatabase.MIGRATION_7_8).use { db ->
            fun outbox(collection: String) =
                db.query("SELECT doc_id FROM sync_outbox WHERE collection = '$collection'").use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
            assertEquals(listOf("c"), outbox("memoryCards"))
            assertEquals(listOf("c_9"), outbox("memoryReviews"))
            // Triggers are live: a new card and a later review are recorded, and the cloud's own writes are not.
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("UPDATE memory_cards SET reps = 1 WHERE id = 'c'")
            db.execSQL("INSERT INTO memory_reviews (card_id, reviewed_at, rating, state, elapsed_days, scheduled_days) VALUES ('c', 20, 3, 0, 0.0, 1.0)")
            assertEquals(listOf("c"), outbox("memoryCards"))
            assertEquals(listOf("c_20"), outbox("memoryReviews"))
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("INSERT INTO sync_meta (key, value) VALUES ('applying', '1')")
            db.execSQL("UPDATE memory_cards SET reps = 2 WHERE id = 'c'")
            assertEquals(emptyList<String>(), outbox("memoryCards"))
        }
    }

    @Test fun migration8To9AddsCatechismsAndKeepsVerseCards() {
        helper.createDatabase("migration-test-10", 8).use { db ->
            db.execSQL(
                "INSERT INTO memory_cards (id, verse_start, verse_end, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, last_review, cloze_stage) " +
                    "VALUES ('c', 43003016, 43003016, 1, 7, 0, 5, 4.5, 5.0, 3, 0, 2, 0, 3, 2)",
            )
            db.execSQL("INSERT INTO sync_meta (key, value) VALUES ('uid', 'u')")
        }
        helper.runMigrationsAndValidate("migration-test-10", 9, true, UserDatabase.MIGRATION_8_9).use { db ->
            // The existing card is untouched and is a verse card.
            db.query("SELECT kind, catechism_id, item_id, verse_start, stability, cloze_stage FROM memory_cards WHERE id = 'c'").use {
                assertEquals(true, it.moveToFirst())
                assertEquals("verse", it.getString(0)); assertEquals(true, it.isNull(1)); assertEquals(true, it.isNull(2))
                assertEquals(43003016, it.getInt(3)); assertEquals(4.5, it.getDouble(4), 0.0); assertEquals(2, it.getInt(5))
            }
            fun outbox(collection: String) =
                db.query("SELECT doc_id FROM sync_outbox WHERE collection = '$collection'").use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
            assertEquals(emptyList<String>(), outbox("catechisms"))
            // Catechism tables and the sync triggers work: the items queue under the parent catechism's doc.
            db.execSQL("INSERT INTO catechisms (id, title, description, created, updated, deleted) VALUES ('k', 'WSC', '', 1, 1, 0)")
            assertEquals(listOf("k"), outbox("catechisms"))
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("INSERT INTO catechism_items (catechism_id, item_id, number, question, answer_md, position) VALUES ('k', 'i1', 1, 'Q?', 'A', 0)")
            assertEquals(listOf("k"), outbox("catechisms"))
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("UPDATE catechism_items SET answer_md = 'B' WHERE item_id = 'i1'")
            assertEquals(listOf("k"), outbox("catechisms"))
            // A catechism card.
            db.execSQL(
                "INSERT INTO memory_cards (id, verse_start, verse_end, created, updated, deleted, due, stability, difficulty, reps, lapses, state, step, last_review, cloze_stage, kind, catechism_id, item_id) " +
                    "VALUES ('cc', 0, 0, 1, 1, 0, 5, 0.0, 0.0, 0, 0, 0, 0, NULL, 0, 'catechism', 'k', 'i1')",
            )
            // The cloud's own writes are not recorded.
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("INSERT INTO sync_meta (key, value) VALUES ('applying', '1')")
            db.execSQL("INSERT INTO catechisms (id, title, description, created, updated, deleted) VALUES ('k2', 'x', '', 1, 1, 0)")
            assertEquals(emptyList<String>(), outbox("catechisms"))
        }
    }

    @Test fun migration9To10AddsBookColumnsTablesAndTriggers() {
        helper.createDatabase("migration-test-11", 9).use { db ->
            db.execSQL("INSERT INTO notes (id, kind, title, body_md, created, updated, deleted) VALUES ('v9n','free','Old','body',1,1,0)")
        }
        helper.runMigrationsAndValidate("migration-test-11", 10, true, UserDatabase.MIGRATION_9_10).use { db ->
            fun outbox(collection: String) =
                db.query("SELECT doc_id FROM sync_outbox WHERE collection = '$collection'").use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }

            db.query("SELECT title, book_id, book_section FROM notes WHERE id = 'v9n'").use {
                assertEquals(true, it.moveToFirst())
                assertEquals("Old", it.getString(0))
                assertEquals(true, it.isNull(1))
                assertEquals(true, it.isNull(2))
            }
            db.execSQL(
                "INSERT INTO notes (id, kind, title, body_md, created, updated, deleted, book_id, book_title, book_section, book_start, book_end, book_quote) " +
                    "VALUES ('bn1','book','Ch 1 note','body',2,2,0,'confessions','Confessions',0,3,3,'quote')",
            )
            db.execSQL(
                "INSERT INTO book_highlights (book_id, section, block_start, block_end, color, created, updated, uuid) " +
                    "VALUES ('confessions', 0, 1, 2, 'yellow', 1, 1, 'hl-uuid-1')",
            )
            db.execSQL(
                "INSERT INTO book_bookmarks (book_id, section, block, label, created) " +
                    "VALUES ('confessions', 0, 4, 'Key para', 1)",
            )
            db.execSQL(
                "INSERT INTO book_progress (book_id, section, block, scroll_offset, read_sections, updated) " +
                    "VALUES ('confessions', 0, 4, 120, '0', 5)",
            )
            db.execSQL(
                "INSERT INTO cross_links (id, source_kind, source_book_id, source_section, source_start, source_end, " +
                    "target_kind, target_book_id, target_section, target_start, target_end, source_label, target_label, note, created, updated) " +
                    "VALUES ('xl1','book','confessions',0,1,1,'bible',NULL,NULL,43003016,43003016,'Confessions ¶1','John 3:16','great',1,1)",
            )
            assertEquals(listOf("bn1"), outbox("notes"))
            assertEquals(listOf("hl-uuid-1"), outbox("bookHighlights"))
            assertEquals(listOf("confessions:0:4"), outbox("bookBookmarks"))
            assertEquals(listOf("confessions"), outbox("bookProgress"))
            assertEquals(listOf("xl1"), outbox("crossLinks"))

            // Updating a book column on notes also triggers sync_outbox.
            db.execSQL("DELETE FROM sync_outbox")
            db.execSQL("UPDATE notes SET book_quote = 'edited quote' WHERE id = 'bn1'")
            assertEquals(listOf("bn1"), outbox("notes"))
        }
    }

    @Test fun migrateAll() {
        helper.createDatabase("migration-test-2", 1).close()
        helper.runMigrationsAndValidate("migration-test-2", UserDatabase.VERSION, true, *UserDatabase.MIGRATIONS).close()
    }
}
