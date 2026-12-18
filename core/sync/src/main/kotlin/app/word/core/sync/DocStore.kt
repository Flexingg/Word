package app.word.core.sync

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import app.word.core.database.user.SyncCollections as C
import app.word.core.database.user.UserDatabase
import app.word.core.model.NoteKind
import java.util.UUID

/** A local document in its Firestore shape. A null field value means "absent" (deleted on write). */
data class BuiltDoc(val fields: Map<String, Any?>, val created: Long?, val deleted: Boolean)

/**
 * The mapping between the Room tables and Firestore documents (`users/{uid}/apps/word/{collection}/{docId}`), field
 * for field as in web/src/data/schema.ts + codec.ts. See [build] (Room -> doc) and [apply] (doc -> Room).
 *
 * Merged documents: `plans` = plans_subscribed + plan_progress + plan_overrides; `notes.tags` = note_tags;
 * `prayerPeople.groupIds` = prayer_person_groups; `catechisms.items` = catechism_items; `prayers.verses` / `.reminders` = prayer_verses / prayer_reminders.
 * `plan_partners` has no collection and stays local. All methods are blocking: call from a background thread. Calls
 * that write expect the caller to hold a transaction with the `applying` flag set (see [SyncEngine]).
 */
class DocStore(private val db: UserDatabase) {
    private val sql: SupportSQLiteDatabase get() = db.openHelper.writableDatabase

    // Bind null-safely: SupportSQLiteDatabase.query(String, Object[]) binds args by type.
    private fun query(query: String, vararg args: Any?): List<Map<String, Any?>> =
        sql.query(query, arrayOf(*args)).use { it.toRows() }

    private fun Cursor.toRows(): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>()
        while (moveToNext()) {
            val m = LinkedHashMap<String, Any?>()
            for (i in 0 until columnCount) {
                m[getColumnName(i)] = when (getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> getLong(i)
                    Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
                    else -> getString(i)
                }
            }
            out += m
        }
        return out
    }

    private fun exec(statement: String, vararg args: Any?) = sql.execSQL(statement, arrayOf(*args))

    /** Runs the statement and returns the number of rows it changed. */
    private fun update(statement: String, vararg args: Any?): Int {
        sql.compileStatement(statement).use { st ->
            args.forEachIndexed { i, a ->
                when (a) {
                    null -> st.bindNull(i + 1)
                    is Int -> st.bindLong(i + 1, a.toLong())
                    is Long -> st.bindLong(i + 1, a)
                    is Boolean -> st.bindLong(i + 1, if (a) 1 else 0)
                    is Double -> st.bindDouble(i + 1, a)
                    else -> st.bindString(i + 1, a.toString())
                }
            }
            return st.executeUpdateDelete()
        }
    }

    private fun one(query: String, vararg args: Any?) = query(query, *args).firstOrNull()

    // ----- ids -------------------------------------------------------------------------------------------------

    /** Every local document id of [collection] with its best-known local update time (for seeding the outbox). */
    fun localIds(collection: String): List<Pair<String, Long>> = when (collection) {
        C.NOTES -> query("SELECT id, updated AS t FROM notes")
        C.HIGHLIGHTS -> query("SELECT uuid AS id, updated AS t FROM highlights")
        C.BOOKMARKS -> query("SELECT CAST(verse_id AS TEXT) AS id, created AS t FROM bookmarks")
        C.SESSIONS -> query("SELECT uuid AS id, `end` AS t FROM sessions")
        C.CHAPTER_PROGRESS -> query(
            "SELECT CAST(chapter_id AS TEXT) AS id, MAX(COALESCE(read_at, 0), COALESCE(listened_at, 0)) AS t FROM chapter_progress",
        )
        C.PLANS -> query(
            "SELECT plan_id AS id, COALESCE((SELECT MAX(completed_at) FROM plan_progress p WHERE p.plan_id = s.plan_id), 0) AS t " +
                "FROM plans_subscribed s",
        )
        C.CUSTOM_PLANS -> query("SELECT id, created AS t FROM custom_plans")
        C.MILESTONES -> query("SELECT id, achieved_at AS t FROM milestones")
        C.VERSE_FLAGS -> query("SELECT CAST(verse_id AS TEXT) AS id, created AS t FROM verse_flags")
        C.PRAYER_GROUPS -> query("SELECT id, created AS t FROM prayer_groups")
        C.PRAYER_PEOPLE -> query("SELECT id, updated AS t FROM prayer_people")
        C.PRAYERS -> query("SELECT id, updated AS t FROM prayers")
        C.CATECHISMS -> query("SELECT id, updated AS t FROM catechisms")
        C.MEMORY_CARDS -> query("SELECT id, updated AS t FROM memory_cards")
        C.MEMORY_REVIEWS -> query("SELECT card_id || '_' || reviewed_at AS id, reviewed_at AS t FROM memory_reviews")
        C.BOOK_HIGHLIGHTS -> query("SELECT uuid AS id, updated AS t FROM book_highlights")
        C.BOOK_BOOKMARKS -> query("SELECT (book_id || ':' || section || ':' || block) AS id, created AS t FROM book_bookmarks")
        C.BOOK_PROGRESS -> query("SELECT book_id AS id, updated AS t FROM book_progress")
        C.CROSS_LINKS -> query("SELECT id, updated AS t FROM cross_links")
        else -> emptyList()
    }.map { (it["id"] as String) to ((it["t"] as? Long) ?: 0L) }

    // ----- Room -> document ------------------------------------------------------------------------------------

    /** The document for local row(s) [id], or null when there is none (it was deleted). */
    fun build(collection: String, id: String): BuiltDoc? = when (collection) {
        C.NOTES -> one("SELECT * FROM notes WHERE id = ?", id)?.let { r ->
            val tags = query("SELECT tag FROM note_tags WHERE note_id = ? ORDER BY rowid", id).map { it["tag"] as String }
            BuiltDoc(
                mapOf(
                    "kind" to r["kind"], "title" to r["title"], "bodyMd" to r["body_md"], "tags" to tags,
                    "anchorStart" to r["anchor_start"], "anchorEnd" to r["anchor_end"], "day" to r["day"],
                    "planId" to r["plan_id"], "planDay" to r["plan_day"],
                    "bookId" to r["book_id"], "bookTitle" to r["book_title"], "bookSection" to r["book_section"],
                    "bookStart" to r["book_start"], "bookEnd" to r["book_end"], "bookQuote" to r["book_quote"],
                ),
                r["created"] as Long, (r["deleted"] as Long) != 0L,
            )
        }
        C.HIGHLIGHTS -> one("SELECT * FROM highlights WHERE uuid = ?", id)?.let { r ->
            BuiltDoc(mapOf("verseStart" to r["verse_start"], "verseEnd" to r["verse_end"], "color" to r["color"]), r["created"] as Long, false)
        }
        C.BOOKMARKS -> id.toIntOrNull()?.let { v -> one("SELECT * FROM bookmarks WHERE verse_id = ?", v) }?.let { r ->
            BuiltDoc(mapOf("label" to r["label"]), r["created"] as Long, false)
        }
        C.SESSIONS -> one("SELECT * FROM sessions WHERE uuid = ?", id)?.let { r ->
            BuiltDoc(
                mapOf(
                    "start" to r["start"], "end" to r["end"], "kind" to (r["kind"] as String).lowercase(),
                    "verseStart" to r["verse_start"], "verseEnd" to r["verse_end"], "seconds" to r["seconds"],
                ),
                r["start"] as Long, false,
            )
        }
        C.CHAPTER_PROGRESS -> id.toIntOrNull()?.let { v -> one("SELECT * FROM chapter_progress WHERE chapter_id = ?", v) }?.let { r ->
            BuiltDoc(
                mapOf("readAt" to r["read_at"], "listenedAt" to r["listened_at"], "readCount" to r["read_count"], "listenCount" to r["listen_count"]),
                null, false,
            )
        }
        C.PLANS -> one("SELECT * FROM plans_subscribed WHERE plan_id = ?", id)?.let { r ->
            val progress = query("SELECT day, completed_at, via FROM plan_progress WHERE plan_id = ? ORDER BY day", id)
                .associate { p -> (p["day"] as Long).toString() to mapOf("completedAt" to p["completed_at"], "via" to p["via"]) }
            val override = one("SELECT json FROM plan_overrides WHERE plan_id = ?", id)?.get("json")
            BuiltDoc(mapOf("startDate" to r["start_date"], "mode" to r["mode"], "progress" to progress, "override" to override), null, false)
        }
        C.CUSTOM_PLANS -> one("SELECT * FROM custom_plans WHERE id = ?", id)?.let { r ->
            BuiltDoc(
                mapOf("name" to r["name"], "description" to r["description"], "icon" to r["icon"], "json" to r["json"]),
                r["created"] as Long, false,
            )
        }
        C.MILESTONES -> one("SELECT * FROM milestones WHERE id = ?", id)?.let { r ->
            BuiltDoc(mapOf("achievedAt" to r["achieved_at"], "seen" to ((r["seen"] as Long) != 0L)), r["achieved_at"] as Long, false)
        }
        C.VERSE_FLAGS -> id.toIntOrNull()?.let { v -> one("SELECT * FROM verse_flags WHERE verse_id = ?", v) }?.let { r ->
            BuiltDoc(mapOf("positionMs" to r["position_ms"]), r["created"] as Long, false)
        }
        C.PRAYER_GROUPS -> one("SELECT * FROM prayer_groups WHERE id = ?", id)?.let { r ->
            BuiltDoc(mapOf("name" to r["name"], "sort" to r["sort"]), r["created"] as Long, false)
        }
        C.PRAYER_PEOPLE -> one("SELECT * FROM prayer_people WHERE id = ?", id)?.let { r ->
            val groups = query("SELECT group_id FROM prayer_person_groups WHERE person_id = ? ORDER BY rowid", id).map { it["group_id"] as String }
            BuiltDoc(mapOf("name" to r["name"], "note" to r["note"], "groupIds" to groups), r["created"] as Long, false)
        }
        C.PRAYERS -> one("SELECT * FROM prayers WHERE id = ?", id)?.let { r ->
            val verses = query("SELECT verse_start, verse_end FROM prayer_verses WHERE prayer_id = ? ORDER BY rowid", id)
                .map { mapOf("start" to it["verse_start"], "end" to it["verse_end"]) }
            val reminders = query("SELECT * FROM prayer_reminders WHERE prayer_id = ? ORDER BY id", id).map {
                buildMap<String, Any?> {
                    put("minuteOfDay", it["minute_of_day"]); put("days", it["days"]); put("enabled", (it["enabled"] as Long) != 0L)
                    (it["date"] as? String)?.takeIf { d -> d.isNotEmpty() }?.let { d -> put("date", d) }
                }
            }
            BuiltDoc(
                mapOf(
                    "title" to r["title"], "details" to r["details"], "personId" to r["person_id"], "groupId" to r["group_id"],
                    "status" to r["status"], "answeredAt" to r["answered_at"], "answerNote" to r["answer_note"],
                    "prayedCount" to r["prayed_count"], "lastPrayed" to r["last_prayed"], "verses" to verses, "reminders" to reminders,
                ),
                r["created"] as Long, false,
            )
        }
        C.CATECHISMS -> one("SELECT * FROM catechisms WHERE id = ?", id)?.let { r ->
            val items = query("SELECT * FROM catechism_items WHERE catechism_id = ? ORDER BY position, number", id).map {
                mapOf("id" to it["item_id"], "n" to it["number"], "q" to it["question"], "a" to it["answer_md"])
            }
            val source = if (r["source_circle"] != null && r["source_id"] != null && r["source_rev"] != null) {
                mapOf("circle" to r["source_circle"], "id" to r["source_id"], "rev" to r["source_rev"])
            } else null
            BuiltDoc(
                mapOf("title" to r["title"], "description" to r["description"], "items" to items, "source" to source),
                r["created"] as Long, (r["deleted"] as Long) != 0L,
            )
        }
        C.MEMORY_CARDS -> one("SELECT * FROM memory_cards WHERE id = ?", id)?.let { r ->
            val catechism = r["kind"] == "catechism"
            BuiltDoc(
                mapOf(
                    "verseStart" to r["verse_start"], "verseEnd" to r["verse_end"], "due" to r["due"],
                    "stability" to r["stability"], "difficulty" to r["difficulty"], "reps" to r["reps"], "lapses" to r["lapses"],
                    "state" to r["state"], "step" to r["step"], "lastReview" to r["last_review"], "clozeStage" to r["cloze_stage"],
                    // A doc without `kind` is a verse card (docs/catechism.md), so verse cards stay in the older shape.
                    "kind" to if (catechism) "catechism" else null,
                    "catechismId" to if (catechism) r["catechism_id"] else null,
                    "itemId" to if (catechism) r["item_id"] else null,
                ),
                r["created"] as Long, (r["deleted"] as Long) != 0L,
            )
        }
        C.MEMORY_REVIEWS -> reviewKey(id)?.let { (card, at) ->
            one("SELECT * FROM memory_reviews WHERE card_id = ? AND reviewed_at = ?", card, at)
        }?.let { r ->
            BuiltDoc(
                mapOf(
                    "cardId" to r["card_id"], "reviewedAt" to r["reviewed_at"], "rating" to r["rating"], "state" to r["state"],
                    "elapsedDays" to r["elapsed_days"], "scheduledDays" to r["scheduled_days"],
                ),
                r["reviewed_at"] as Long, false,
            )
        }
        C.BOOK_HIGHLIGHTS -> one("SELECT * FROM book_highlights WHERE uuid = ?", id)?.let { r ->
            BuiltDoc(
                mapOf(
                    "bookId" to r["book_id"], "section" to r["section"],
                    "blockStart" to r["block_start"], "blockEnd" to r["block_end"], "color" to r["color"],
                ),
                r["created"] as Long, false,
            )
        }
        C.BOOK_BOOKMARKS -> bookmarkKey(id)?.let { (bookId, section, block) ->
            one("SELECT * FROM book_bookmarks WHERE book_id = ? AND section = ? AND block = ?", bookId, section, block)
        }?.let { r ->
            BuiltDoc(
                mapOf("bookId" to r["book_id"], "section" to r["section"], "block" to r["block"], "label" to r["label"]),
                r["created"] as Long, false,
            )
        }
        C.BOOK_PROGRESS -> one("SELECT * FROM book_progress WHERE book_id = ?", id)?.let { r ->
            BuiltDoc(
                mapOf(
                    "section" to r["section"], "block" to r["block"], "scrollOffset" to r["scroll_offset"],
                    "readSections" to parseReadSections((r["read_sections"] as? String).orEmpty()),
                ),
                null, false,
            )
        }
        C.CROSS_LINKS -> one("SELECT * FROM cross_links WHERE id = ?", id)?.let { r ->
            BuiltDoc(
                mapOf(
                    "sourceKind" to r["source_kind"], "sourceBookId" to r["source_book_id"], "sourceSection" to r["source_section"],
                    "sourceStart" to r["source_start"], "sourceEnd" to r["source_end"],
                    "targetKind" to r["target_kind"], "targetBookId" to r["target_book_id"], "targetSection" to r["target_section"],
                    "targetStart" to r["target_start"], "targetEnd" to r["target_end"],
                    "sourceLabel" to r["source_label"], "targetLabel" to r["target_label"], "note" to r["note"],
                ),
                r["created"] as Long, false,
            )
        }
        else -> null
    }

    /** A review document id is `{cardId}_{reviewedAt}`; card ids are UUIDs, so the last underscore splits it. */
    private fun reviewKey(id: String): Pair<String, Long>? {
        val i = id.lastIndexOf('_')
        if (i <= 0) return null
        return id.substring(0, i) to (id.substring(i + 1).toLongOrNull() ?: return null)
    }

    /** A book bookmark document id is `{bookId}:{section}:{block}`; parse from the last two colons. */
    private fun bookmarkKey(id: String): Triple<String, Int, Int>? {
        val i2 = id.lastIndexOf(':')
        if (i2 <= 0) return null
        val i1 = id.lastIndexOf(':', i2 - 1)
        if (i1 <= 0) return null
        val bookId = id.substring(0, i1)
        val section = id.substring(i1 + 1, i2).toIntOrNull() ?: return null
        val block = id.substring(i2 + 1).toIntOrNull() ?: return null
        return Triple(bookId, section, block)
    }

    private fun parseReadSections(raw: String): List<Int> =
        raw.split(',').mapNotNull { it.trim().toIntOrNull() }.distinct().sorted()

    // ----- document -> Room ------------------------------------------------------------------------------------

    /** Removes the local rows of document [id] (notes are soft-deleted so the vault file can be cleaned up). */
    fun deleteLocal(collection: String, id: String) {
        when (collection) {
            C.NOTES -> exec("UPDATE notes SET deleted = 1 WHERE id = ?", id)
            // Catechisms are soft-deleted like notes: their cards and the circle copy bookkeeping refer to the row.
            C.CATECHISMS -> exec("UPDATE catechisms SET deleted = 1 WHERE id = ?", id)
            C.HIGHLIGHTS -> exec("DELETE FROM highlights WHERE uuid = ?", id)
            C.BOOKMARKS -> exec("DELETE FROM bookmarks WHERE verse_id = ?", id.toIntOrNull() ?: return)
            C.SESSIONS -> exec("DELETE FROM sessions WHERE uuid = ?", id)
            C.CHAPTER_PROGRESS -> exec("DELETE FROM chapter_progress WHERE chapter_id = ?", id.toIntOrNull() ?: return)
            C.PLANS -> {
                exec("DELETE FROM plan_progress WHERE plan_id = ?", id)
                exec("DELETE FROM plan_overrides WHERE plan_id = ?", id)
                exec("DELETE FROM plans_subscribed WHERE plan_id = ?", id)
            }
            C.CUSTOM_PLANS -> exec("DELETE FROM custom_plans WHERE id = ?", id)
            C.MILESTONES -> exec("DELETE FROM milestones WHERE id = ?", id)
            C.VERSE_FLAGS -> exec("DELETE FROM verse_flags WHERE verse_id = ?", id.toIntOrNull() ?: return)
            C.PRAYER_GROUPS -> exec("DELETE FROM prayer_groups WHERE id = ?", id)
            C.PRAYER_PEOPLE -> {
                // The person tombstone can arrive before the detached prayer documents.
                exec("UPDATE prayers SET person_id = NULL WHERE person_id = ?", id)
                exec("DELETE FROM prayer_people WHERE id = ?", id)
            }
            C.PRAYERS -> exec("DELETE FROM prayers WHERE id = ?", id)
            // Cards are soft-deleted locally (the review log and the "never seen this card" check depend on the row).
            C.MEMORY_CARDS -> exec("UPDATE memory_cards SET deleted = 1 WHERE id = ?", id)
            C.MEMORY_REVIEWS -> reviewKey(id)?.let { (card, at) -> exec("DELETE FROM memory_reviews WHERE card_id = ? AND reviewed_at = ?", card, at) }
            C.BOOK_HIGHLIGHTS -> exec("DELETE FROM book_highlights WHERE uuid = ?", id)
            C.BOOK_BOOKMARKS -> bookmarkKey(id)?.let { (bookId, section, block) ->
                exec("DELETE FROM book_bookmarks WHERE book_id = ? AND section = ? AND block = ?", bookId, section, block)
            }
            C.BOOK_PROGRESS -> exec("DELETE FROM book_progress WHERE book_id = ?", id)
            C.CROSS_LINKS -> exec("DELETE FROM cross_links WHERE id = ?", id)
        }
    }

    /**
     * Writes a live document into Room. [created]/[updated] are epoch ms (created falls back to updated). A
     * tombstoned note ([deleted]) is soft-deleted; other tombstones go through [deleteLocal]. Returns false when the
     * document cannot be stored yet (a prayer whose person is not here) and should be retried on a later pull.
     */
    fun apply(collection: String, id: String, f: Map<String, Any?>, created: Long?, updated: Long, deleted: Boolean = false): Boolean {
        val cr = created ?: updated
        when (collection) {
            C.NOTES -> {
                val kind = NoteKind.fromId(f.str("kind")).id
                val args = arrayOf<Any?>(
                    kind, f.str("title") ?: "", f.str("bodyMd") ?: "", f.int("anchorStart"), f.int("anchorEnd"), updated,
                    if (deleted) 1 else 0, f.str("day"), f.str("planId"), f.int("planDay"),
                    f.str("bookId"), f.str("bookTitle"), f.int("bookSection"), f.int("bookStart"), f.int("bookEnd"), f.str("bookQuote"),
                    id,
                )
                val n = update(
                    "UPDATE notes SET kind=?, title=?, body_md=?, anchor_start=?, anchor_end=?, updated=?, deleted=?, day=?, plan_id=?, plan_day=?, " +
                        "book_id=?, book_title=?, book_section=?, book_start=?, book_end=?, book_quote=? WHERE id=?",
                    *args,
                )
                if (n == 0) {
                    update(
                        "INSERT INTO notes (kind, title, body_md, anchor_start, anchor_end, updated, deleted, day, plan_id, plan_day, " +
                            "book_id, book_title, book_section, book_start, book_end, book_quote, id, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        *args, cr,
                    )
                }
                exec("DELETE FROM note_tags WHERE note_id = ?", id)
                f.list("tags")?.filterIsInstance<String>()?.distinct()?.forEach { exec("INSERT OR IGNORE INTO note_tags (note_id, tag) VALUES (?, ?)", id, it) }
            }
            C.HIGHLIGHTS -> {
                val color = f.str("color") ?: "yellow"
                val a = arrayOf<Any?>(f.int("verseStart") ?: return true, f.int("verseEnd") ?: return true, color, updated)
                if (update("UPDATE highlights SET verse_start=?, verse_end=?, color=?, updated=? WHERE uuid=?", *a, id) == 0) {
                    update("INSERT INTO highlights (verse_start, verse_end, color, updated, uuid, created) VALUES (?,?,?,?,?,?)", *a, id, cr)
                }
            }
            C.BOOKMARKS -> {
                val verse = id.toIntOrNull() ?: return true
                val label = f.str("label") ?: ""
                if (update("UPDATE bookmarks SET label=? WHERE verse_id=?", label, verse) == 0) {
                    update("INSERT INTO bookmarks (verse_id, label, created) VALUES (?,?,?)", verse, label, cr)
                }
            }
            C.SESSIONS -> {
                val start = f.long("start") ?: return true
                val kind = (f.str("kind") ?: "read").uppercase()
                val a = arrayOf<Any?>(f.long("end") ?: start, f.int("verseStart") ?: 0, f.int("verseEnd") ?: 0, f.int("seconds") ?: 0)
                val set = "`end`=?, verse_start=?, verse_end=?, seconds=?"
                var n = update("UPDATE sessions SET $set WHERE uuid=?", *a, id)
                // The same session already exists here under another id: adopt the cloud id.
                if (n == 0) n = update("UPDATE sessions SET $set, uuid=? WHERE start=? AND kind=?", *a, id, start, kind)
                if (n == 0) update("INSERT INTO sessions (start, `end`, kind, verse_start, verse_end, seconds, uuid) VALUES (?,?,?,?,?,?,?)", start, a[0], kind, a[1], a[2], a[3], id)
            }
            C.CHAPTER_PROGRESS -> {
                val ch = id.toIntOrNull() ?: return true
                exec(
                    "INSERT OR REPLACE INTO chapter_progress (chapter_id, read_at, listened_at, read_count, listen_count) VALUES (?,?,?,?,?)",
                    ch, f.long("readAt"), f.long("listenedAt"), f.int("readCount") ?: 0, f.int("listenCount") ?: 0,
                )
            }
            C.PLANS -> {
                exec(
                    "INSERT OR REPLACE INTO plans_subscribed (plan_id, start_date, mode) VALUES (?,?,?)",
                    id, f.str("startDate") ?: return true, f.str("mode") ?: "subscription",
                )
                exec("DELETE FROM plan_progress WHERE plan_id = ?", id)
                f.map("progress")?.forEach { (day, e) ->
                    @Suppress("UNCHECKED_CAST") val entry = e as? Map<String, Any?> ?: return@forEach
                    val d = day.toIntOrNull() ?: return@forEach
                    val at = entry.long("completedAt") ?: return@forEach
                    val via = entry.str("via")?.takeIf { it == "read" || it == "listen" || it == "manual" } ?: "read"
                    exec("INSERT OR REPLACE INTO plan_progress (plan_id, day, completed_at, via) VALUES (?,?,?,?)", id, d, at, via)
                }
                val override = f.str("override")
                if (override != null) exec("INSERT OR REPLACE INTO plan_overrides (plan_id, json, updated) VALUES (?,?,?)", id, override, updated)
                else exec("DELETE FROM plan_overrides WHERE plan_id = ?", id)
            }
            C.CUSTOM_PLANS -> exec(
                "INSERT OR REPLACE INTO custom_plans (id, name, description, icon, json, created) VALUES (?,?,?,?,?,?)",
                id, f.str("name") ?: return true, f.str("description") ?: "", f.str("icon") ?: "menu_book", f.str("json") ?: return true, cr,
            )
            C.MILESTONES -> exec(
                "INSERT OR REPLACE INTO milestones (id, achieved_at, seen) VALUES (?,?,?)",
                id, f.long("achievedAt") ?: return true, if (f.bool("seen") == true) 1 else 0,
            )
            C.VERSE_FLAGS -> {
                val verse = id.toIntOrNull() ?: return true
                val pos = f.long("positionMs")
                if (update("UPDATE verse_flags SET position_ms=? WHERE verse_id=?", pos, verse) == 0) {
                    update("INSERT INTO verse_flags (verse_id, position_ms, created) VALUES (?,?,?)", verse, pos, cr)
                }
            }
            C.PRAYER_GROUPS -> {
                val name = f.str("name") ?: return true
                if (update("UPDATE prayer_groups SET name=?, sort=? WHERE id=?", name, f.int("sort") ?: 0, id) == 0) {
                    update("INSERT INTO prayer_groups (id, name, sort, created) VALUES (?,?,?,?)", id, name, f.int("sort") ?: 0, cr)
                }
            }
            C.PRAYER_PEOPLE -> {
                val name = f.str("name") ?: return true
                if (update("UPDATE prayer_people SET name=?, note=?, updated=? WHERE id=?", name, f.str("note") ?: "", updated, id) == 0) {
                    update("INSERT INTO prayer_people (id, name, note, created, updated) VALUES (?,?,?,?,?)", id, name, f.str("note") ?: "", cr, updated)
                }
                exec("DELETE FROM prayer_person_groups WHERE person_id = ?", id)
                f.list("groupIds")?.filterIsInstance<String>()?.distinct()?.forEach { g ->
                    if (one("SELECT 1 AS x FROM prayer_groups WHERE id = ?", g) != null) {
                        exec("INSERT OR IGNORE INTO prayer_person_groups (person_id, group_id) VALUES (?, ?)", id, g)
                    }
                }
            }
            C.PRAYERS -> {
                val title = f.str("title") ?: return true
                val person = f.str("personId")
                if (person != null && one("SELECT 1 AS x FROM prayer_people WHERE id = ?", person) == null) return false
                val group = f.str("groupId")?.takeIf { one("SELECT 1 AS x FROM prayer_groups WHERE id = ?", it) != null }
                val a = arrayOf<Any?>(
                    title, f.str("details") ?: "", person, group, f.str("status")?.takeIf { it == "active" || it == "answered" } ?: "active",
                    updated, f.long("answeredAt"), f.str("answerNote") ?: "", f.int("prayedCount") ?: 0, f.long("lastPrayed"),
                )
                val set = "title=?, details=?, person_id=?, group_id=?, status=?, updated=?, answered_at=?, answer_note=?, prayed_count=?, last_prayed=?"
                if (update("UPDATE prayers SET $set WHERE id=?", *a, id) == 0) {
                    update(
                        "INSERT INTO prayers (title, details, person_id, group_id, status, updated, answered_at, answer_note, prayed_count, last_prayed, id, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                        *a, id, cr,
                    )
                }
                exec("DELETE FROM prayer_verses WHERE prayer_id = ?", id)
                f.list("verses")?.forEach { v ->
                    @Suppress("UNCHECKED_CAST") val m = v as? Map<String, Any?> ?: return@forEach
                    val s = m.int("start") ?: return@forEach
                    val e = m.int("end") ?: return@forEach
                    exec("INSERT OR IGNORE INTO prayer_verses (prayer_id, verse_start, verse_end) VALUES (?,?,?)", id, s, e)
                }
                exec("DELETE FROM prayer_reminders WHERE prayer_id = ?", id)
                f.list("reminders")?.forEach { r ->
                    @Suppress("UNCHECKED_CAST") val m = r as? Map<String, Any?> ?: return@forEach
                    val minute = m.int("minuteOfDay") ?: return@forEach
                    exec(
                        "INSERT INTO prayer_reminders (prayer_id, minute_of_day, days, date, enabled) VALUES (?,?,?,?,?)",
                        id, minute, m.int("days") ?: 0, m.str("date"), if (m.bool("enabled") == false) 0 else 1,
                    )
                }
            }
            C.CATECHISMS -> {
                val source = f.map("source")
                val circle = source?.str("circle"); val sourceId = source?.str("id"); val rev = source?.int("rev")
                val hasSource = circle != null && sourceId != null && rev != null
                val a = arrayOf<Any?>(
                    f.str("title") ?: "", f.str("description") ?: "",
                    if (hasSource) circle else null, if (hasSource) sourceId else null, if (hasSource) rev else null,
                    updated, if (deleted) 1 else 0,
                )
                val set = "title=?, description=?, source_circle=?, source_id=?, source_rev=?, updated=?, deleted=?"
                if (update("UPDATE catechisms SET $set WHERE id=?", *a, id) == 0) {
                    update("INSERT INTO catechisms (title, description, source_circle, source_id, source_rev, updated, deleted, id, created) VALUES (?,?,?,?,?,?,?,?,?)", *a, id, cr)
                }
                exec("DELETE FROM catechism_items WHERE catechism_id = ?", id)
                val seen = HashSet<String>()
                f.list("items")?.take(500)?.forEachIndexed { position, raw ->
                    @Suppress("UNCHECKED_CAST") val m = raw as? Map<String, Any?> ?: return@forEachIndexed
                    val itemId = m.str("id") ?: return@forEachIndexed
                    if (!seen.add(itemId)) return@forEachIndexed
                    exec(
                        "INSERT INTO catechism_items (catechism_id, item_id, number, question, answer_md, position) VALUES (?,?,?,?,?,?)",
                        id, itemId, m.int("n") ?: (position + 1), m.str("q") ?: "", m.str("a") ?: "", position,
                    )
                }
            }
            C.MEMORY_CARDS -> {
                val catechism = f.str("kind") == "catechism" && f.str("catechismId") != null && f.str("itemId") != null
                val a = arrayOf<Any?>(
                    if (catechism) 0 else f.int("verseStart") ?: return true, if (catechism) 0 else f.int("verseEnd") ?: return true,
                    updated, if (deleted) 1 else 0,
                    f.long("due") ?: updated, f.double("stability") ?: 0.0, f.double("difficulty") ?: 0.0, f.int("reps") ?: 0,
                    f.int("lapses") ?: 0, f.int("state") ?: 0, f.int("step") ?: 0, f.long("lastReview"), f.int("clozeStage") ?: 0,
                    if (catechism) "catechism" else "verse", if (catechism) f.str("catechismId") else null, if (catechism) f.str("itemId") else null,
                )
                val set = "verse_start=?, verse_end=?, updated=?, deleted=?, due=?, stability=?, difficulty=?, reps=?, lapses=?, state=?, step=?, last_review=?, cloze_stage=?, kind=?, catechism_id=?, item_id=?"
                if (update("UPDATE memory_cards SET $set WHERE id=?", *a, id) == 0) {
                    update(
                        "INSERT INTO memory_cards (verse_start, verse_end, updated, deleted, due, stability, difficulty, reps, lapses, state, step, last_review, cloze_stage, kind, catechism_id, item_id, id, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        *a, id, cr,
                    )
                }
            }
            C.MEMORY_REVIEWS -> {
                val card = f.str("cardId") ?: return true
                val at = f.long("reviewedAt") ?: return true
                // The log belongs to a card: wait for the card (cards are pulled first) instead of dropping the review.
                if (one("SELECT 1 AS x FROM memory_cards WHERE id = ?", card) == null) return false
                exec(
                    "INSERT OR IGNORE INTO memory_reviews (card_id, reviewed_at, rating, state, elapsed_days, scheduled_days) VALUES (?,?,?,?,?,?)",
                    card, at, f.int("rating") ?: return true, f.int("state") ?: 0, f.double("elapsedDays") ?: 0.0, f.double("scheduledDays") ?: 0.0,
                )
            }
            C.BOOK_HIGHLIGHTS -> {
                val bookId = f.str("bookId") ?: return true
                val section = f.int("section") ?: return true
                val blockStart = f.int("blockStart") ?: return true
                val blockEnd = f.int("blockEnd") ?: return true
                val color = f.str("color") ?: "yellow"
                val a = arrayOf<Any?>(bookId, section, blockStart, blockEnd, color, updated)
                if (update("UPDATE book_highlights SET book_id=?, section=?, block_start=?, block_end=?, color=?, updated=? WHERE uuid=?", *a, id) == 0) {
                    update("INSERT INTO book_highlights (book_id, section, block_start, block_end, color, updated, uuid, created) VALUES (?,?,?,?,?,?,?,?)", *a, id, cr)
                }
            }
            C.BOOK_BOOKMARKS -> {
                val key = bookmarkKey(id)
                val bookId = f.str("bookId") ?: key?.first ?: return true
                val section = f.int("section") ?: key?.second ?: return true
                val block = f.int("block") ?: key?.third ?: return true
                val label = f.str("label") ?: ""
                if (update("UPDATE book_bookmarks SET label=? WHERE book_id=? AND section=? AND block=?", label, bookId, section, block) == 0) {
                    update("INSERT INTO book_bookmarks (book_id, section, block, label, created) VALUES (?,?,?,?,?)", bookId, section, block, label, cr)
                }
            }
            C.BOOK_PROGRESS -> {
                val readSections = (f.list("readSections")?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList())
                    .distinct().sorted().joinToString(",")
                exec(
                    "INSERT OR REPLACE INTO book_progress (book_id, section, block, scroll_offset, read_sections, updated) VALUES (?,?,?,?,?,?)",
                    id, f.int("section") ?: 0, f.int("block") ?: 0, f.int("scrollOffset") ?: 0, readSections, updated,
                )
            }
            C.CROSS_LINKS -> {
                val sourceKind = f.str("sourceKind") ?: return true
                val targetKind = f.str("targetKind") ?: return true
                val sourceStart = f.int("sourceStart") ?: return true
                val sourceEnd = f.int("sourceEnd") ?: return true
                val targetStart = f.int("targetStart") ?: return true
                val targetEnd = f.int("targetEnd") ?: return true
                val a = arrayOf<Any?>(
                    sourceKind, f.str("sourceBookId"), f.int("sourceSection"), sourceStart, sourceEnd,
                    targetKind, f.str("targetBookId"), f.int("targetSection"), targetStart, targetEnd,
                    f.str("sourceLabel") ?: "", f.str("targetLabel") ?: "", f.str("note") ?: "", updated,
                )
                val set = "source_kind=?, source_book_id=?, source_section=?, source_start=?, source_end=?, " +
                    "target_kind=?, target_book_id=?, target_section=?, target_start=?, target_end=?, " +
                    "source_label=?, target_label=?, note=?, updated=?"
                if (update("UPDATE cross_links SET $set WHERE id=?", *a, id) == 0) {
                    update(
                        "INSERT INTO cross_links (source_kind, source_book_id, source_section, source_start, source_end, " +
                            "target_kind, target_book_id, target_section, target_start, target_end, " +
                            "source_label, target_label, note, updated, id, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        *a, id, cr,
                    )
                }
            }
        }
        return true
    }

    /**
     * First-sign-in union of a local and a remote document that both exist, for collections where last-write-wins
     * would lose history: chapter progress (newest times, highest counts), plan subscriptions (every completed
     * day from either side), and book progress (union of read sections). Null for the other collections.
     */
    fun mergeInitial(collection: String, id: String, remote: Map<String, Any?>): Map<String, Any?>? {
        val local = build(collection, id)?.fields ?: return null
        return when (collection) {
            C.CHAPTER_PROGRESS -> mapOf(
                "readAt" to maxOfNullable(local.long("readAt"), remote.long("readAt")),
                "listenedAt" to maxOfNullable(local.long("listenedAt"), remote.long("listenedAt")),
                "readCount" to maxOf(local.int("readCount") ?: 0, remote.int("readCount") ?: 0),
                "listenCount" to maxOf(local.int("listenCount") ?: 0, remote.int("listenCount") ?: 0),
            )
            C.PLANS -> {
                val progress = LinkedHashMap<String, Any?>()
                for (src in listOf(remote.map("progress"), local.map("progress"))) {
                    src?.forEach { (d, e) ->
                        val old = progress[d]
                        @Suppress("UNCHECKED_CAST")
                        val oldAt = (old as? Map<String, Any?>)?.long("completedAt") ?: Long.MIN_VALUE
                        @Suppress("UNCHECKED_CAST")
                        if (((e as? Map<String, Any?>)?.long("completedAt") ?: Long.MIN_VALUE) > oldAt || old == null) progress[d] = e
                    }
                }
                // The remote subscription's start date and override win (it is the account's plan); progress is the union.
                remote + mapOf("progress" to progress)
            }
            C.BOOK_PROGRESS -> {
                val localRead = local.list("readSections")?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()
                val remoteRead = remote.list("readSections")?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()
                remote + mapOf("readSections" to (localRead + remoteRead).distinct().sorted())
            }
            else -> null
        }
    }

    private fun maxOfNullable(a: Long?, b: Long?): Long? = if (a == null) b else if (b == null) a else maxOf(a, b)

    // ----- bookkeeping ------------------------------------------------------------------------------------------

    data class OutboxEntry(val collection: String, val docId: String, val ts: Long)
    data class RemoteState(val updated: Long, val deleted: Boolean)

    fun outbox(): List<OutboxEntry> =
        query("SELECT collection, doc_id, ts FROM sync_outbox ORDER BY ts").map { OutboxEntry(it["collection"] as String, it["doc_id"] as String, it["ts"] as Long) }

    fun outboxCount(): Int = (one("SELECT COUNT(*) AS n FROM sync_outbox")?.get("n") as? Long)?.toInt() ?: 0

    fun outboxEntry(collection: String, id: String): OutboxEntry? =
        one("SELECT ts FROM sync_outbox WHERE collection = ? AND doc_id = ?", collection, id)?.let { OutboxEntry(collection, id, it["ts"] as Long) }

    /** Marks a document as changed locally at [ts] without overwriting an existing, newer mark. */
    fun markDirty(collection: String, id: String, ts: Long) {
        exec("INSERT OR IGNORE INTO sync_outbox (collection, doc_id, ts) VALUES (?,?,?)", collection, id, ts)
    }

    /** Clears the mark, but only if the row has not changed again since [ts] (a change during a push stays dirty). */
    fun clearDirty(collection: String, id: String, ts: Long) {
        exec("DELETE FROM sync_outbox WHERE collection = ? AND doc_id = ? AND ts = ?", collection, id, ts)
    }

    fun remoteState(collection: String, id: String): RemoteState? =
        one("SELECT updated, deleted FROM sync_remote WHERE collection = ? AND doc_id = ?", collection, id)
            ?.let { RemoteState(it["updated"] as Long, (it["deleted"] as Long) != 0L) }

    fun putRemoteState(collection: String, id: String, updated: Long, deleted: Boolean) {
        exec("INSERT OR REPLACE INTO sync_remote (collection, doc_id, updated, deleted) VALUES (?,?,?,?)", collection, id, updated, if (deleted) 1 else 0)
    }

    fun meta(key: String): String? = one("SELECT value FROM sync_meta WHERE key = ?", key)?.get("value") as? String
    fun setMeta(key: String, value: String) = exec("INSERT OR REPLACE INTO sync_meta (key, value) VALUES (?,?)", key, value)
    fun metaLong(key: String): Long? = meta(key)?.toLongOrNull()

    /** Forgets everything sync knows (sign-out): the next sign-in does a full merge. Local data is untouched. */
    fun resetBookkeeping() {
        transaction {
            exec("DELETE FROM sync_outbox"); exec("DELETE FROM sync_remote"); exec("DELETE FROM sync_meta")
        }
    }

    /** Runs [block] in one transaction. */
    fun <T> transaction(block: () -> T): T {
        sql.beginTransaction()
        try {
            val r = block()
            sql.setTransactionSuccessful()
            return r
        } finally {
            sql.endTransaction()
            db.invalidationTracker.refreshVersionsAsync()
        }
    }

    /**
     * Like [transaction], with the `applying` flag set so the change-recording triggers stay quiet: what comes from
     * the cloud must not be pushed back. The flag lives and dies inside the transaction.
     */
    fun <T> applying(block: () -> T): T = transaction {
        exec("INSERT OR REPLACE INTO sync_meta (key, value) VALUES ('applying', '1')")
        val r = block()
        exec("DELETE FROM sync_meta WHERE key = 'applying'")
        r
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}
