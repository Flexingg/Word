package app.word.core.sync

import app.word.core.database.user.BookmarkEntity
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
}
