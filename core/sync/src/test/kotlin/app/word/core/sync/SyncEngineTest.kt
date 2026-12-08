package app.word.core.sync

import app.word.core.database.user.BookmarkEntity
import app.word.core.database.user.CatechismEntity
import app.word.core.database.user.CatechismItemEntity
import app.word.core.database.user.MemoryCardEntity
import app.word.core.database.user.MemoryReviewEntity
import app.word.core.database.user.NoteEntity
import app.word.core.database.user.PlanProgressEntity
import app.word.core.database.user.PlanSubscribedEntity
import app.word.core.database.user.SyncCollections as C
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncEngineTest {
    private val db = newDb()
    private val store = DocStore(db)
    private val remote = FakeRemote()
    private val engine = SyncEngine(store, remote)
    private val uid = "user-1"

    @Before fun open() { db.openHelper.writableDatabase }
    @After fun close() = db.close()

    private fun note(id: String, title: String, body: String = "b", updated: Long = System.currentTimeMillis(), kind: String = "free") =
        NoteEntity(id = id, kind = kind, title = title, bodyMd = body, created = 5, updated = updated)

    /** A first sync so later changes go through the ordinary path. */
    private fun firstSync() = runBlocking { engine.sync(uid) }

    // ----- Android -> web --------------------------------------------------------------------------------------

    @Test fun noteHighlightBookmarkAndPlanReachFirestoreInTheWebSchema() = runBlocking {
        firstSync()
        db.noteDao().save(note("11111111-1111-4111-8111-111111111111", "Hello", "**body**", kind = "verse").copy(anchorStart = 43003016, anchorEnd = 43003016), listOf("faith", "love"))
        db.highlightDao().applyColor(43003016, 43003018, "yellow", 10)
        db.bookmarkDao().insert(BookmarkEntity(verseId = 43003016, label = "fav", created = 7))
        db.planDao().putSubscribed(PlanSubscribedEntity("bible-in-a-year", "2026-01-01", "subscription"))
        db.planDao().insertProgress(PlanProgressEntity("bible-in-a-year", 1, 1234, "read"))
        assertEquals(4, store.outbox().map { it.collection }.toSet().size)
        engine.push()

        val n = remote.get(C.NOTES, "11111111-1111-4111-8111-111111111111")!!
        assertEquals(mapOf("kind" to "verse", "title" to "Hello", "bodyMd" to "**body**", "tags" to listOf("faith", "love"), "anchorStart" to 43003016L, "anchorEnd" to 43003016L), normalize(n.fields))
        assertEquals(false, n.deleted); assertEquals(5L, n.created)

        val hl = remote.docs[C.HIGHLIGHTS]!!.values.single()
        assertEquals(mapOf("verseStart" to 43003016L, "verseEnd" to 43003018L, "color" to "yellow"), normalize(hl.fields))
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(hl.id))

        assertEquals(mapOf("label" to "fav"), normalize(remote.get(C.BOOKMARKS, "43003016")!!.fields))
        assertEquals(
            mapOf("startDate" to "2026-01-01", "mode" to "subscription", "progress" to mapOf("1" to mapOf("completedAt" to 1234L, "via" to "read"))),
            normalize(remote.get(C.PLANS, "bible-in-a-year")!!.fields),
        )
        assertEquals(0, store.outboxCount())
    }

    @Test fun clearedOptionalFieldsAreDeletedInTheCloud() = runBlocking {
        db.noteDao().save(note("n1", "t", kind = "verse").copy(anchorStart = 1001001, anchorEnd = 1001002), emptyList())
        firstSync()
        db.noteDao().save(note("n1", "t", kind = "free"), emptyList())
        engine.push()
        val w = remote.writes.last { it.id == "n1" }
        assertTrue(w.fields.containsKey("anchorStart") && w.fields["anchorStart"] == null)
        assertNull(remote.get(C.NOTES, "n1")!!.fields["anchorStart"])
    }

    // ----- web -> Android ----------------------------------------------------------------------------------------

    @Test fun aNoteWrittenByTheWebAppearsLocallyAndIsNotEchoed() = runBlocking {
        remote.putWeb(C.NOTES, "web-note", mapOf("kind" to "day", "title" to "Journal", "bodyMd" to "hi", "tags" to listOf("x"), "day" to "2026-02-03"), created = 42)
        remote.putWeb(C.HIGHLIGHTS, "hl-web", mapOf("verseStart" to 1001001L, "verseEnd" to 1001003L, "color" to "blue"))
        remote.putWeb(C.PLANS, "nt-90", mapOf("startDate" to "2026-03-01", "mode" to "subscription", "progress" to mapOf("2" to mapOf("completedAt" to 9L, "via" to "listen"))))
        firstSync()
        val n = db.noteDao().get("web-note")!!
        assertEquals("Journal", n.note.title); assertEquals("day", n.note.kind); assertEquals("2026-02-03", n.note.day)
        assertEquals(listOf("x"), n.tagNames); assertEquals(42L, n.note.created)
        assertEquals("blue", db.highlightDao().all().single().color)
        assertEquals("hl-web", db.highlightDao().all().single().uuid)
        assertEquals("listen", db.planDao().progress().single().via)
        assertEquals(0, store.outboxCount())
        val before = remote.writes.size
        engine.sync(uid)
        assertEquals("nothing to push back", before, remote.writes.size)
    }

    // ----- deletions -----------------------------------------------------------------------------------------------

    @Test fun localDeletionTombstonesAndRemoteTombstoneRemovesLocally() = runBlocking {
        db.highlightDao().applyColor(1001001, 1001002, "red", 1)
        db.bookmarkDao().insert(BookmarkEntity(verseId = 5005005, label = "", created = 1))
        db.noteDao().save(note("n-del", "x"), emptyList())
        remote.putWeb(C.BOOKMARKS, "6006006", mapOf("label" to ""))
        firstSync()
        val hlId = remote.docs[C.HIGHLIGHTS]!!.keys.single()
        // Android deletes -> tombstone.
        db.highlightDao().delete(db.highlightDao().all().single().id)
        db.noteDao().setDeleted("n-del", true)
        db.bookmarkDao().deleteVerses(listOf(5005005))
        engine.push()
        assertEquals(true, remote.get(C.HIGHLIGHTS, hlId)!!.deleted)
        assertEquals(true, remote.get(C.NOTES, "n-del")!!.deleted)
        assertEquals(true, remote.get(C.BOOKMARKS, "5005005")!!.deleted)
        assertEquals("the doc is kept, never hard-deleted", "red", remote.get(C.HIGHLIGHTS, hlId)!!.fields["color"])
        // The web deletes -> removed here.
        remote.putWeb(C.BOOKMARKS, "6006006", mapOf("label" to ""), deleted = true)
        remote.putWeb(C.NOTES, "n-web", mapOf("kind" to "free", "title" to "t", "bodyMd" to "", "tags" to emptyList<String>()))
        engine.sync(uid)
        assertEquals(0, db.bookmarkDao().all().count { it.verseId == 6006006 })
        assertEquals(false, db.noteDao().get("n-web")!!.note.deleted)
        remote.putWeb(C.NOTES, "n-web", mapOf("kind" to "free", "title" to "t", "bodyMd" to "", "tags" to emptyList<String>()), deleted = true)
        engine.sync(uid)
        assertEquals(true, db.noteDao().get("n-web")!!.note.deleted)
        assertEquals(0, store.outboxCount())
    }

    // ----- conflicts -----------------------------------------------------------------------------------------------

    @Test fun lastWriteWinsOnUpdated() = runBlocking {
        db.noteDao().save(note("a", "local-a"), emptyList())
        db.noteDao().save(note("b", "local-b"), emptyList())
        remote.putWeb(C.NOTES, "a", mapOf("kind" to "free", "title" to "remote-a", "bodyMd" to "", "tags" to emptyList<String>())) // older than the local edit
        firstSync()
        assertEquals("local newer: kept and pushed", "local-a", remote.get(C.NOTES, "a")!!.fields["title"])
        // Now the remote is newer than a pending local edit.
        db.noteDao().save(note("b", "local-b2"), emptyList())
        remote.serverTime = System.currentTimeMillis() + 3_600_000
        remote.putWeb(C.NOTES, "b", mapOf("kind" to "free", "title" to "remote-b", "bodyMd" to "", "tags" to emptyList<String>()))
        engine.sync(uid)
        assertEquals("remote newer: wins", "remote-b", db.noteDao().get("b")!!.note.title)
        assertEquals(0, store.outboxCount())
    }

    @Test fun aTombstoneBeatsAnOlderEditAndANewerEditBeatsATombstone() = runBlocking {
        db.noteDao().save(note("t", "old"), emptyList())
        db.noteDao().save(note("u", "old"), emptyList())
        firstSync()
        val body = mapOf("kind" to "free", "title" to "old", "bodyMd" to "b", "tags" to emptyList<String>())
        db.noteDao().save(note("t", "edited"), emptyList())
        db.noteDao().save(note("u", "edited"), emptyList())
        remote.serverTime = System.currentTimeMillis() + 3_600_000 // t: the delete is newer than the edit
        remote.putWeb(C.NOTES, "t", body, deleted = true)
        remote.serverTime = System.currentTimeMillis() - 3_600_000 // u: the delete is older than the edit
        remote.putWeb(C.NOTES, "u", body, deleted = true)
        engine.sync(uid)
        assertEquals(true, db.noteDao().get("t")!!.note.deleted)
        assertEquals(false, db.noteDao().get("u")!!.note.deleted)
        assertEquals(false, remote.get(C.NOTES, "u")!!.deleted)
        assertEquals("edited", remote.get(C.NOTES, "u")!!.fields["title"])
    }

    // ----- first sign-in --------------------------------------------------------------------------------------------

    @Test fun firstSignInMergesAndNeverWipes() = runBlocking {
        db.noteDao().save(note("local-only", "mine"), listOf("t"))
        db.highlightDao().applyColor(1001001, 1001001, "green", 1)
        db.habitDao().putProgress(app.word.core.database.user.ChapterProgressEntity(43003, readAt = 100, listenedAt = null, readCount = 5, listenCount = 0))
        db.planDao().putSubscribed(PlanSubscribedEntity("p1", "2026-01-01", "subscription"))
        db.planDao().insertProgress(PlanProgressEntity("p1", 1, 10, "read"))
        remote.putWeb(C.NOTES, "remote-only", mapOf("kind" to "free", "title" to "theirs", "bodyMd" to "", "tags" to emptyList<String>()))
        remote.putWeb(C.CHAPTER_PROGRESS, "43003", mapOf("readAt" to 900L, "listenedAt" to 50L, "readCount" to 2L, "listenCount" to 1L))
        remote.putWeb(C.PLANS, "p1", mapOf("startDate" to "2026-01-01", "mode" to "subscription", "progress" to mapOf("2" to mapOf("completedAt" to 20L, "via" to "listen"))))
        firstSync()
        assertNotNull(db.noteDao().get("local-only")); assertNotNull(db.noteDao().get("remote-only"))
        assertNotNull(remote.get(C.NOTES, "local-only"))
        assertEquals(1, db.highlightDao().all().size); assertEquals(1, remote.docs[C.HIGHLIGHTS]!!.size)
        val cp = db.habitDao().progressOf(43003)!!
        assertEquals(900L, cp.readAt); assertEquals(50L, cp.listenedAt); assertEquals(5, cp.readCount); assertEquals(1, cp.listenCount)
        assertEquals(setOf(1, 2), db.planDao().progress().map { it.day }.toSet())
        assertEquals(setOf("1", "2"), (remote.get(C.PLANS, "p1")!!.fields["progress"] as Map<*, *>).keys)
        assertEquals(0, store.outboxCount())
    }

    @Test fun signOutKeepsLocalDataAndTheNextSignInMergesAgain() = runBlocking {
        db.noteDao().save(note("keep", "kept"), emptyList())
        firstSync()
        engine.reset()
        assertNotNull(db.noteDao().get("keep"))
        assertEquals(0, store.outboxCount()); assertNull(store.meta(SyncEngine.metaInitial(uid))); assertNull(store.remoteState(C.NOTES, "keep"))
        db.noteDao().save(note("keep2", "offline edit"), emptyList())
        engine.sync(uid) // merge again
        assertNotNull(remote.get(C.NOTES, "keep2")); assertNotNull(db.noteDao().get("keep"))
    }

    @Test fun failedPushKeepsChangesPendingForTheNextTry() = runBlocking {
        firstSync()
        db.noteDao().save(note("o", "offline"), emptyList())
        remote.failWrites = true
        try { engine.push(); error("should fail") } catch (e: IllegalStateException) { assertEquals("offline", e.message) }
        assertEquals(1, store.outboxCount())
        remote.failWrites = false
        engine.push()
        assertEquals(0, store.outboxCount()); assertNotNull(remote.get(C.NOTES, "o"))
    }

    @Test fun prayerGraphSyncsWithPersonGroupsVersesAndReminders() = runBlocking {
        for (c in listOf(C.PRAYER_GROUPS, C.PRAYER_PEOPLE, C.PRAYERS)) for (d in loadFixture(c)) if (!d.deleted) remote.putWeb(c, d.id, d.data)
        firstSync()
        val p = db.prayerDao().prayer("00000000-0000-4000-8000-000000000500")!!
        assertEquals(2, p.verses.size); assertEquals(2, p.reminders.size)
        assertEquals(2, db.prayerDao().person("00000000-0000-4000-8000-000000000600")!!.groups.size)
        // Edit a reminder locally -> the whole prayer doc is pushed with the new reminders list.
        db.openHelper.writableDatabase.execSQL("UPDATE prayer_reminders SET enabled = 0 WHERE prayer_id = '00000000-0000-4000-8000-000000000500'")
        engine.push()
        val reminders = remote.get(C.PRAYERS, "00000000-0000-4000-8000-000000000500")!!.fields["reminders"] as List<*>
        assertTrue(reminders.all { (it as Map<*, *>)["enabled"] == false })
    }

    // ----- memory verses -------------------------------------------------------------------------------------------

    private fun card(id: String, start: Int = 43003016, updated: Long = 100) =
        MemoryCardEntity(id = id, verseStart = start, verseEnd = start, created = 50, updated = updated, due = 9_000, stability = 2.5, difficulty = 6.0, reps = 1, state = 2, lastReview = 80, clozeStage = 1)

    @Test fun memoryCardsAndTheirReviewLogReachFirestore() = runBlocking {
        firstSync()
        val cardId = "aaaaaaaa-1111-4111-8111-aaaaaaaaaaaa"
        db.memoryDao().insert(card(cardId))
        db.memoryDao().insertReviews(listOf(MemoryReviewEntity(cardId = cardId, reviewedAt = 80, rating = 3, state = 0, elapsedDays = 0.0, scheduledDays = 2.5)))
        assertEquals(setOf(C.MEMORY_CARDS, C.MEMORY_REVIEWS), store.outbox().map { it.collection }.toSet())
        engine.push()
        val doc = remote.get(C.MEMORY_CARDS, cardId)!!
        assertEquals(
            mapOf(
                "verseStart" to 43003016L, "verseEnd" to 43003016L, "due" to 9000L, "stability" to 2.5, "difficulty" to 6L, "reps" to 1L,
                "lapses" to 0L, "state" to 2L, "step" to 0L, "clozeStage" to 1L, "lastReview" to 80L,
            ),
            normalize(doc.fields),
        )
        assertEquals(50L, doc.created); assertEquals(false, doc.deleted)
        val rev = remote.get(C.MEMORY_REVIEWS, "${cardId}_80")!!
        assertEquals(
            mapOf("cardId" to cardId, "reviewedAt" to 80L, "rating" to 3L, "state" to 0L, "elapsedDays" to 0L, "scheduledDays" to 2.5),
            normalize(rev.fields),
        )
        assertEquals(0, store.outboxCount())
    }

    @Test fun gradingACardPushesTheNewScheduleAndSoftDeleteBecomesATombstone() = runBlocking {
        val cardId = "bbbbbbbb-1111-4111-8111-bbbbbbbbbbbb"
        db.memoryDao().insert(card(cardId))
        firstSync()
        db.memoryDao().applyReview(
            card(cardId, updated = 200).copy(reps = 2, due = 99_000),
            MemoryReviewEntity(cardId = cardId, reviewedAt = 150, rating = 4, state = 2, elapsedDays = 3.0, scheduledDays = 9.0),
        )
        engine.push()
        assertEquals(99_000L, (normalize(remote.get(C.MEMORY_CARDS, cardId)!!.fields) as Map<*, *>)["due"])
        assertNotNull(remote.get(C.MEMORY_REVIEWS, "${cardId}_150"))
        db.memoryDao().softDelete(cardId, 300)
        engine.push()
        assertEquals(true, remote.get(C.MEMORY_CARDS, cardId)!!.deleted)
    }

    @Test fun memoryCardsFromAnotherDeviceArriveCardsFirstAndTombstonesSoftDelete() = runBlocking {
        firstSync()
        val cardId = "cccccccc-1111-4111-8111-cccccccccccc"
        val fields = mapOf("verseStart" to 19023001L, "verseEnd" to 19023001L, "due" to 5L, "stability" to 1.0, "difficulty" to 5.0, "reps" to 1L, "lapses" to 0L, "state" to 2L, "step" to 0L, "clozeStage" to 0L)
        // The review is written first on purpose: it must wait for its card, which is pulled earlier in the same sync.
        remote.putWeb(C.MEMORY_REVIEWS, "${cardId}_70", mapOf("cardId" to cardId, "reviewedAt" to 70L, "rating" to 3L, "state" to 0L, "elapsedDays" to 0L, "scheduledDays" to 1.0))
        remote.putWeb(C.MEMORY_CARDS, cardId, fields)
        engine.sync(uid)
        assertEquals(1, db.memoryDao().active().size)
        assertEquals(1, db.memoryDao().reviewsOf(cardId).size)
        assertEquals("pulled data is not echoed back", 0, store.outboxCount())
        assertEquals(0, remote.writes.count { it.collection == C.MEMORY_CARDS })
        remote.putWeb(C.MEMORY_CARDS, cardId, fields, deleted = true)
        engine.sync(uid)
        assertEquals(0, db.memoryDao().active().size)
        assertEquals("the row and its history stay", true, db.memoryDao().card(cardId)!!.deleted)
        assertEquals(1, db.memoryDao().reviewsOf(cardId).size)
        assertEquals(0, store.outboxCount())
    }

    @Test fun memoryRowsThatExistBeforeTheFirstSyncAreUploaded() = runBlocking {
        val cardId = "dddddddd-1111-4111-8111-dddddddddddd"
        db.memoryDao().insert(card(cardId))
        engine.sync(uid)
        assertNotNull(remote.get(C.MEMORY_CARDS, cardId))
    }

    // ----- catechisms ----------------------------------------------------------------------------------------------

    private val catId = "11111111-aaaa-4aaa-8aaa-111111111111"
    private fun catechism(title: String = "WSC", updated: Long = 100) = CatechismEntity(catId, title, "desc", created = 50, updated = updated)
    private fun items() = listOf(
        CatechismItemEntity(catId, "i2", 2, "Second?", "Two (Rom 3:23)", 1),
        CatechismItemEntity(catId, "i1", 1, "First?", "One", 0),
    )

    @Test fun aCatechismReachesFirestoreWithItsItemsFoldedIntoOneDoc() = runBlocking {
        firstSync()
        db.catechismDao().save(catechism().copy(sourceCircle = "circ", sourceId = "cc1", sourceRev = 4), items())
        // The items are queued under the parent catechism, like note_tags under notes.
        assertEquals(listOf(C.CATECHISMS to catId), store.outbox().map { it.collection to it.docId })
        engine.push()
        val doc = remote.get(C.CATECHISMS, catId)!!
        assertEquals(
            mapOf(
                "title" to "WSC", "description" to "desc",
                "items" to listOf(
                    mapOf("id" to "i1", "n" to 1L, "q" to "First?", "a" to "One"),
                    mapOf("id" to "i2", "n" to 2L, "q" to "Second?", "a" to "Two (Rom 3:23)"),
                ),
                "source" to mapOf("circle" to "circ", "id" to "cc1", "rev" to 4L),
            ),
            normalize(doc.fields),
        )
        assertEquals(50L, doc.created); assertEquals(false, doc.deleted)
        assertEquals(0, store.outboxCount())
    }

    @Test fun editingOneItemRequeuesTheWholeCatechismAndClearingTheSourceRemovesIt() = runBlocking {
        db.catechismDao().save(catechism().copy(sourceCircle = "circ", sourceId = "cc1", sourceRev = 4), items())
        firstSync()
        db.openHelper.writableDatabase.execSQL("UPDATE catechism_items SET answer_md = 'changed' WHERE item_id = 'i1'")
        assertEquals(1, store.outboxCount())
        engine.push()
        assertEquals("changed", ((remote.get(C.CATECHISMS, catId)!!.fields["items"] as List<*>)[0] as Map<*, *>)["a"])
        db.catechismDao().setSource(catId, null, null, null, now = 500)
        engine.push()
        assertNull(remote.get(C.CATECHISMS, catId)!!.fields["source"])
    }

    @Test fun aCatechismFromTheWebArrivesWithItsItemsAndIsNotEchoed() = runBlocking {
        remote.putWeb(
            C.CATECHISMS, "web-cat",
            mapOf(
                "title" to "From web", "description" to "",
                "items" to listOf(mapOf("id" to "w1", "n" to 3L, "q" to "Q3?", "a" to "A3"), mapOf("id" to "w2", "n" to 4L, "q" to "Q4?", "a" to "A4")),
                "source" to mapOf("circle" to "c", "id" to "s", "rev" to 2L),
            ),
            created = 42,
        )
        firstSync()
        val got = db.catechismDao().get("web-cat")!!
        assertEquals("From web", got.catechism.title); assertEquals(42L, got.catechism.created)
        assertEquals(listOf(3, 4), got.sortedItems.map { it.number }); assertEquals(listOf("w1", "w2"), got.sortedItems.map { it.itemId })
        assertEquals(Triple("c", "s", 2), Triple(got.catechism.sourceCircle, got.catechism.sourceId, got.catechism.sourceRev))
        assertEquals(0, store.outboxCount())
        val before = remote.writes.size
        engine.sync(uid)
        assertEquals("nothing to push back", before, remote.writes.size)
    }

    @Test fun catechismTombstonesSoftDeleteBothWays() = runBlocking {
        db.catechismDao().save(catechism(), items())
        firstSync()
        db.catechismDao().softDelete(catId, now = System.currentTimeMillis() + 10)
        engine.push()
        assertEquals(true, remote.get(C.CATECHISMS, catId)!!.deleted)
        remote.putWeb(C.CATECHISMS, "web-del", mapOf("title" to "x", "description" to "", "items" to emptyList<Any>()))
        engine.sync(uid)
        remote.putWeb(C.CATECHISMS, "web-del", mapOf("title" to "x", "description" to "", "items" to emptyList<Any>()), deleted = true)
        engine.sync(uid)
        assertEquals(true, db.catechismDao().get("web-del")!!.catechism.deleted)
        assertEquals(0, store.outboxCount())
    }

    @Test fun catechismCardsCarryKindCatechismIdAndItemIdAndVerseCardsStayInTheOldShape() = runBlocking {
        firstSync()
        val cc = "dddddddd-2222-4222-8222-dddddddddddd"
        db.memoryDao().insert(card(cc, start = 0).copy(kind = "catechism", catechismId = catId, itemId = "i1"))
        db.memoryDao().insert(card("eeeeeeee-2222-4222-8222-eeeeeeeeeeee"))
        engine.push()
        val doc = normalize(remote.get(C.MEMORY_CARDS, cc)!!.fields) as Map<*, *>
        assertEquals("catechism", doc["kind"]); assertEquals(catId, doc["catechismId"]); assertEquals("i1", doc["itemId"])
        val verse = normalize(remote.get(C.MEMORY_CARDS, "eeeeeeee-2222-4222-8222-eeeeeeeeeeee")!!.fields) as Map<*, *>
        assertEquals(false, verse.containsKey("kind")); assertEquals(false, verse.containsKey("catechismId"))
    }

    @Test fun catechismCardsFromTheWebBecomeCatechismCardsAndOldDocsAreVerseCards() = runBlocking {
        firstSync()
        val base = mapOf("due" to 5L, "stability" to 1.0, "difficulty" to 5.0, "reps" to 1L, "lapses" to 0L, "state" to 2L, "step" to 0L, "clozeStage" to 2L)
        remote.putWeb(C.MEMORY_CARDS, "web-cc", base + mapOf("verseStart" to 0L, "verseEnd" to 0L, "kind" to "catechism", "catechismId" to catId, "itemId" to "i2"))
        remote.putWeb(C.MEMORY_CARDS, "web-verse", base + mapOf("verseStart" to 19023001L, "verseEnd" to 19023001L))
        engine.sync(uid)
        val cc = db.memoryDao().card("web-cc")!!
        assertEquals(Triple("catechism", catId, "i2"), Triple(cc.kind, cc.catechismId, cc.itemId))
        assertEquals(0, cc.verseStart)
        val v = db.memoryDao().card("web-verse")!!
        assertEquals(Triple("verse", null, null), Triple(v.kind, v.catechismId, v.itemId))
        assertEquals(0, store.outboxCount())
    }

    @Test fun catechismsThatExistBeforeTheFirstSyncAreUploaded() = runBlocking {
        db.catechismDao().save(catechism(), items())
        engine.sync(uid)
        assertNotNull(remote.get(C.CATECHISMS, catId))
    }

    // ----- Markdown vault coexistence ------------------------------------------------------------------------------

    @Test fun vaultBookkeepingNeverQueuesACloudWriteButAnImportedEditDoes() = runBlocking {
        firstSync()
        db.noteDao().save(note("vault-note", "T", "one"), emptyList())
        engine.push()
        assertEquals(0, store.outboxCount())
        // Writing a file into the vault only records its path and hash on the note: nothing to upload.
        db.noteDao().markExported("vault-note", "Notes/2026/t--vault.md", "hash")
        assertEquals(0, store.outboxCount())
        // An edit imported from the folder goes through the normal save and is queued like any other.
        db.noteDao().save(note("vault-note", "T", "two", updated = System.currentTimeMillis() + 10), emptyList())
        assertEquals(1, store.outboxCount())
        engine.push()
        assertEquals("two", remote.get(C.NOTES, "vault-note")!!.fields["bodyMd"])
        // A note the cloud delivers does not queue an upload (so it cannot echo back and forth).
        remote.putWeb(C.NOTES, "from-cloud", mapOf("kind" to "free", "title" to "c", "bodyMd" to "x", "tags" to emptyList<String>()))
        engine.sync(uid)
        assertEquals(0, store.outboxCount())
    }
}
