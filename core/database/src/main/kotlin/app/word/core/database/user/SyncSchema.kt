package app.word.core.database.user

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema-level support for cloud sync (version 6, memory verses added in 8, catechisms in 9): a uuid per highlight and session, three bookkeeping tables, and
 * SQLite triggers that record every local change of a synced table in `sync_outbox`.
 *
 * Why triggers: highlights, bookmarks, sessions and friends are hard-deleted by many DAO queries and replaced with
 * INSERT OR REPLACE all over the app. Triggers see every change (and every deletion, which becomes a tombstone)
 * without touching those DAOs. Changes the sync engine itself applies are not recorded: it sets
 * `sync_meta('applying') = '1'` inside the same transaction.
 *
 * Collections follow the Firestore layout (`users/{uid}/apps/word/{collection}/{docId}`); merged documents map
 * several tables onto one doc id (see [SyncCollections]).
 */
object SyncSchema {
    const val APPLYING_KEY = "applying"

    private const val GUARD = "(SELECT value FROM sync_meta WHERE key = 'applying') IS NOT '1'"

    /** Epoch milliseconds from SQLite's clock. */
    private const val NOW_MS =
        "(CAST(strftime('%s','now') AS INTEGER) * 1000 + CAST(substr(strftime('%f','now'), 4, 3) AS INTEGER))"

    private const val UUID_EXPR =
        "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || substr(lower(hex(randomblob(2))), 2) || '-' || " +
            "substr('89ab', abs(random()) % 4 + 1, 1) || substr(lower(hex(randomblob(2))), 2) || '-' || lower(hex(randomblob(6)))"

    /** Adds the uuid columns (with unique ids for existing rows) and the bookkeeping tables. Migration 5 -> 6. */
    fun migrate5To6(db: SupportSQLiteDatabase) {
        for (table in listOf("highlights", "sessions")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE `$table` SET `uuid` = $UUID_EXPR")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_uuid` ON `$table` (`uuid`)")
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_outbox` (`collection` TEXT NOT NULL, `doc_id` TEXT NOT NULL, " +
                "`ts` INTEGER NOT NULL, PRIMARY KEY(`collection`, `doc_id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_remote` (`collection` TEXT NOT NULL, `doc_id` TEXT NOT NULL, " +
                "`updated` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`collection`, `doc_id`))",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_meta` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
        createTriggers(db, sources.filter { it !in memorySources && it !in catechismSources })
    }

    /**
     * Migration 7 -> 8: memory verses join cloud sync. The tables are unchanged; this installs their triggers (they
     * are only created on a fresh database and in 5 -> 6, so existing installs would otherwise never record a change)
     * and queues the rows that already exist, since an account that finished its first sync never seeds the outbox again.
     */
    fun migrate7To8(db: SupportSQLiteDatabase) {
        createTriggers(db, memorySources)
        db.execSQL("INSERT OR IGNORE INTO sync_outbox (collection, doc_id, ts) SELECT 'memoryCards', id, updated FROM memory_cards")
        db.execSQL(
            "INSERT OR IGNORE INTO sync_outbox (collection, doc_id, ts) " +
                "SELECT 'memoryReviews', card_id || '_' || reviewed_at, reviewed_at FROM memory_reviews",
        )
    }

    /**
     * Migration 8 -> 9: catechisms. Creates the tables, adds the card columns and installs the triggers (the tables
     * are new, so there is nothing to queue; memory_cards' own triggers already fire for the new columns).
     */
    fun migrate8To9(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `catechisms` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`source_circle` TEXT, `source_id` TEXT, `source_rev` INTEGER, `created` INTEGER NOT NULL, `updated` INTEGER NOT NULL, " +
                "`deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_catechisms_updated` ON `catechisms` (`updated`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `catechism_items` (`catechism_id` TEXT NOT NULL, `item_id` TEXT NOT NULL, `number` INTEGER NOT NULL, " +
                "`question` TEXT NOT NULL, `answer_md` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`catechism_id`, `item_id`), " +
                "FOREIGN KEY(`catechism_id`) REFERENCES `catechisms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("ALTER TABLE `memory_cards` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'verse'")
        db.execSQL("ALTER TABLE `memory_cards` ADD COLUMN `catechism_id` TEXT")
        db.execSQL("ALTER TABLE `memory_cards` ADD COLUMN `item_id` TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_cards_catechism_id_item_id` ON `memory_cards` (`catechism_id`, `item_id`)")
        createTriggers(db, catechismSources)
    }

    private class Source(val table: String, val collection: String, val idExpr: String, val updateOf: String? = null)

    // idExpr is applied to NEW. (insert/update) or OLD. (delete); it uses the `ROW.` placeholder.
    // Tables added in version 7 (their triggers arrive in migration 7 -> 8; migration 5 -> 6 predates the tables).
    private val memorySources = listOf(
        Source("memory_cards", "memoryCards", "ROW.id"),
        // The review log is append-only; its natural key (the table has a unique (card_id, reviewed_at) index) is the doc id.
        Source("memory_reviews", "memoryReviews", "(ROW.card_id || '_' || ROW.reviewed_at)"),
    )

    // Tables added in version 9 (triggers arrive in migration 8 -> 9). The items are folded into the catechism doc, like note_tags into notes.
    private val catechismSources = listOf(
        Source("catechisms", "catechisms", "ROW.id"),
        Source("catechism_items", "catechisms", "ROW.catechism_id"),
    )

    private val sources = listOf(
        Source("notes", "notes", "ROW.id", "kind, title, body_md, anchor_start, anchor_end, created, updated, deleted, day, plan_id, plan_day"),
        Source("note_tags", "notes", "ROW.note_id"),
        Source("highlights", "highlights", "ROW.uuid"),
        Source("bookmarks", "bookmarks", "CAST(ROW.verse_id AS TEXT)"),
        Source("sessions", "sessions", "ROW.uuid"),
        Source("chapter_progress", "chapterProgress", "CAST(ROW.chapter_id AS TEXT)"),
        Source("plans_subscribed", "plans", "ROW.plan_id"),
        Source("plan_progress", "plans", "ROW.plan_id"),
        Source("plan_overrides", "plans", "ROW.plan_id"),
        Source("custom_plans", "customPlans", "ROW.id"),
        Source("milestones", "milestones", "ROW.id"),
        Source("verse_flags", "verseFlags", "CAST(ROW.verse_id AS TEXT)"),
        Source("prayer_groups", "prayerGroups", "ROW.id"),
        Source("prayer_people", "prayerPeople", "ROW.id"),
        Source("prayer_person_groups", "prayerPeople", "ROW.person_id"),
        Source("prayers", "prayers", "ROW.id"),
        Source("prayer_verses", "prayers", "ROW.prayer_id"),
        Source("prayer_reminders", "prayers", "ROW.prayer_id"),
    ) + memorySources + catechismSources

    /** (Re)creates the change-recording triggers. Idempotent. */
    fun createTriggers(db: SupportSQLiteDatabase) = createTriggers(db, sources)

    private fun createTriggers(db: SupportSQLiteDatabase, which: List<Source>) {
        for (s in which) {
            for (event in listOf("INSERT", "UPDATE", "DELETE")) {
                val row = if (event == "DELETE") "OLD" else "NEW"
                val on = if (event == "UPDATE" && s.updateOf != null) "UPDATE OF ${s.updateOf}" else event
                // Not INSERT OR REPLACE: inside a trigger the outer statement's conflict policy wins (a plain INSERT would abort).
                val id = s.idExpr.replace("ROW.", "$row.")
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS `sync_${s.table}_${event.lowercase()}` AFTER $on ON `${s.table}` " +
                        "WHEN $GUARD BEGIN " +
                        "UPDATE sync_outbox SET ts = $NOW_MS WHERE collection = '${s.collection}' AND doc_id = $id; " +
                        "INSERT INTO sync_outbox (collection, doc_id, ts) SELECT '${s.collection}', $id, $NOW_MS " +
                        "WHERE NOT EXISTS (SELECT 1 FROM sync_outbox WHERE collection = '${s.collection}' AND doc_id = $id); END",
                )
            }
        }
    }
}

/** The Firestore collections, in the order they are pulled (parents before children). */
object SyncCollections {
    const val NOTES = "notes"
    const val HIGHLIGHTS = "highlights"
    const val BOOKMARKS = "bookmarks"
    const val SESSIONS = "sessions"
    const val CHAPTER_PROGRESS = "chapterProgress"
    const val PLANS = "plans"
    const val CUSTOM_PLANS = "customPlans"
    const val MILESTONES = "milestones"
    const val VERSE_FLAGS = "verseFlags"
    const val PRAYER_GROUPS = "prayerGroups"
    const val PRAYER_PEOPLE = "prayerPeople"
    const val PRAYERS = "prayers"
    const val MEMORY_CARDS = "memoryCards"
    const val MEMORY_REVIEWS = "memoryReviews"
    const val CATECHISMS = "catechisms"

    val ALL = listOf(
        NOTES, HIGHLIGHTS, BOOKMARKS, SESSIONS, CHAPTER_PROGRESS, CUSTOM_PLANS, PLANS, MILESTONES, VERSE_FLAGS,
        PRAYER_GROUPS, PRAYER_PEOPLE, PRAYERS, CATECHISMS, MEMORY_CARDS, MEMORY_REVIEWS,
    )
}
