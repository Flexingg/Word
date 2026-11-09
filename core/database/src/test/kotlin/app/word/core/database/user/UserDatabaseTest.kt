package app.word.core.database.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class UserDatabaseTest {
    private lateinit var db: UserDatabase

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = UserDatabase.builder(context, null).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private fun note(id: String, title: String = "t", body: String = "b", kind: String = "free", s: Int? = null, e: Int? = null, updated: Long = 1) =
        NoteEntity(id, kind, title, body, s, e, created = 1, updated = updated)

    @Test fun highlightApplySplitsAndClears() = runBlocking {
        val dao = db.highlightDao()
        dao.applyColor(43003016, 43003020, "yellow", 1)
        // paint the middle blue: yellow is split in two
        dao.applyColor(43003017, 43003018, "blue", 2)
        val rows = dao.all().map { Triple(it.verseStart, it.verseEnd, it.color) }
        assertEquals(
            listOf(Triple(43003016, 43003016, "yellow"), Triple(43003017, 43003018, "blue"), Triple(43003019, 43003020, "yellow")),
            rows,
        )
        // clear a verse in the middle of blue
        dao.applyColor(43003017, 43003017, null, 3)
        assertEquals(
            listOf(43003016 to 43003016, 43003018 to 43003018, 43003019 to 43003020),
            dao.all().map { it.verseStart to it.verseEnd },
        )
        // observeAll emits current rows
        assertEquals(3, dao.observeAll().first().size)
    }

    @Test fun highlightMathPure() {
        val existing = listOf(HighlightEntity(1, 10, 20, "red", 0, 0))
        val change = HighlightMath.apply(existing, 12, 14, "green", 5)
        assertEquals(listOf(1L), change.deleteIds)
        assertEquals(listOf(10 to 11, 15 to 20, 12 to 14), change.insert.map { it.verseStart to it.verseEnd })
        assertTrue(HighlightMath.apply(existing, 30, 40, null, 5).let { it.deleteIds.isEmpty() && it.insert.isEmpty() })
    }

    @Test fun bookmarkToggle() = runBlocking {
        val dao = db.bookmarkDao()
        assertTrue(dao.toggle(listOf(43003016), 1))
        assertEquals(listOf(43003016), dao.all().map { it.verseId })
        assertFalse(dao.toggle(listOf(43003016), 2))
        assertTrue(dao.all().isEmpty())
        // partially bookmarked selection adds the missing ones
        dao.toggle(listOf(1001001), 3)
        assertTrue(dao.toggle(listOf(1001001, 1001002), 4))
        assertEquals(listOf(1001001, 1001002), dao.all().map { it.verseId })
        dao.setLabel(1001002, "Hi")
        assertEquals("Hi", dao.all().last().label)
    }

    @Test fun noteSaveTagsSearchAndFilters() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("a", "Jesus wept", "grief and love", "verse", 43011035, 43011035, updated = 10), listOf("grief", "john"))
        dao.save(note("b", "Prayer list", "100% sure_thing", "free", updated = 20), listOf("prayer"))
        dao.save(note("c", "Ch note", "x", "chapter", 43011000, 43011000, updated = 5), listOf("john"))

        assertEquals(listOf("b", "a", "c"), dao.observe("", null, null).first().map { it.note.id })
        assertEquals(listOf("a"), dao.observe("wept", null, null).first().map { it.note.id })
        assertEquals(listOf("a"), dao.observe("GRIEF", null, null).first().map { it.note.id })
        assertEquals(listOf("b"), dao.observe("100\\%", null, null).first().map { it.note.id })
        assertEquals(listOf("b"), dao.observe("sure\\_", null, null).first().map { it.note.id })
        assertEquals(listOf("a", "c"), dao.observe("", null, "john").first().map { it.note.id })
        assertEquals(listOf("c"), dao.observe("", "chapter", null).first().map { it.note.id })
        assertEquals(listOf("grief", "john"), dao.get("a")!!.tagNames)
        assertEquals(listOf("grief" to 1, "john" to 2, "prayer" to 1), dao.observeTags().first().map { it.tag to it.count })

        // re-save replaces tags and keeps export bookkeeping
        dao.markExported("a", "Notes/2026/a.md", "hash")
        dao.save(note("a", "Jesus wept", "edited", "verse", 43011035, 43011035, updated = 30), listOf("john"))
        val a = dao.get("a")!!
        assertEquals(listOf("john"), a.tagNames)
        assertEquals("Notes/2026/a.md", a.note.exportPath)
        assertEquals("hash", a.note.exportHash)
        assertEquals("a", dao.observe("", null, null).first().first().note.id)
    }

    @Test fun anchorsAndCovering() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("r", kind = "verse", s = 43011035, e = 43011037), emptyList())
        dao.save(note("s", kind = "verse", s = 43011036, e = 43011036), emptyList())
        dao.save(note("c", kind = "chapter", s = 43011000, e = 43011000), emptyList())
        dao.save(note("f"), emptyList())
        assertEquals(setOf("r", "s"), dao.covering(43011036).map { it.note.id }.toSet())
        assertEquals(listOf("r"), dao.covering(43011035).map { it.note.id })
        assertEquals(listOf("c"), dao.covering(43011000).map { it.note.id })
        assertEquals(3, dao.observeAnchors().first().size)
    }

    @Test fun softDeleteHidesThenPurgeCascadesTags() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("a"), listOf("x"))
        dao.setDeleted("a", true, 5)
        assertTrue(dao.observe("", null, null).first().isEmpty())
        assertTrue(dao.observeTags().first().isEmpty())
        assertEquals(1, dao.allIncludingDeleted().size)
        assertTrue(dao.allIncludingDeleted().single().note.deleted)
        dao.setDeleted("a", false, 6)
        assertEquals(1, dao.observe("", null, null).first().size)
        dao.purge("a")
        assertNull(dao.get("a"))
        val cur = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM note_tags")
        cur.use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    @Test fun laterPhaseTablesRoundTrip() = runBlocking {
        val dao = db.userDataDao()
        dao.insertSessions(listOf(SessionEntity(start = 100, end = 200, kind = "READ", verseStart = 1001001, verseEnd = 1001010, seconds = 100)))
        dao.insertSessions(listOf(SessionEntity(start = 100, end = 300, kind = "READ", verseStart = 1, verseEnd = 2, seconds = 1))) // duplicate ignored
        dao.upsertChapterProgress(listOf(ChapterProgressEntity(43011, readAt = 5, readCount = 1)))
        dao.upsertPlansSubscribed(listOf(PlanSubscribedEntity("bible-in-a-year", "2026-01-01", "calendar")))
        dao.upsertPlanProgress(listOf(PlanProgressEntity("bible-in-a-year", 1, 9, "read")))
        assertEquals(1, dao.sessions().size)
        assertEquals(100, dao.sessions().single().seconds)
        assertEquals(1, dao.chapterProgress().single().readCount)
        assertNotNull(dao.plansSubscribed().singleOrNull())
        assertEquals("read", dao.planProgress().single().via)
    }

    // ----- daily notes, plan-day notes and partners (schema v4) ------------------------------------------------------

    private fun dated(id: String, kind: String, day: String, planId: String? = null, planDay: Int? = null, created: Long = 1, deleted: Boolean = false) =
        NoteEntity(id, kind, "t", "b", null, null, created = created, updated = created, deleted = deleted, day = day, planId = planId, planDay = planDay)

    @Test fun dayNoteIsFoundByDateAndIgnoresOtherKinds() = runBlocking {
        val dao = db.noteDao()
        dao.save(dated("d1", "day", "2026-11-09"), emptyList())
        dao.save(dated("d2", "day", "2026-11-10"), emptyList())
        // A plan note on the same date is a different note and never answers for the daily one.
        dao.save(dated("p1", "plan", "2026-11-09", "bible-in-a-year", 9), emptyList())
        assertEquals("d1", dao.dayNote("2026-11-09")?.note?.id)
        assertEquals("d2", dao.dayNote("2026-11-10")?.note?.id)
        assertNull(dao.dayNote("2026-11-11"))
        assertEquals("d1", dao.observeDayNote("2026-11-09").first()?.note?.id)
    }

    @Test fun deletingOrUndoingStampsTheNoteSoSyncSeesItAsAnEdit() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("a", updated = 10), emptyList())
        dao.setDeleted("a", true, now = 500)
        assertEquals(500L, dao.get("a")!!.note.updated)
        assertTrue(dao.get("a")!!.note.deleted)
        dao.setDeleted("a", false, now = 900)
        assertEquals(900L, dao.get("a")!!.note.updated)
        assertFalse(dao.get("a")!!.note.deleted)
        assertEquals(1, dao.observeAllIncludingDeleted().first().size)
    }

    @Test fun aTombstoneKeepsTheDeletionButNotTheContent() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("a", title = "Secret title", body = "Secret body", kind = "verse", s = 43003016, e = 43003016, updated = 10), listOf("private"))
        dao.setDeleted("a", true, now = 500)
        dao.tombstone("a")
        val row = dao.get("a")!!
        assertTrue(row.note.deleted)
        assertEquals("the deletion time survives for sync", 500L, row.note.updated)
        assertEquals("", row.note.title)
        assertEquals("", row.note.bodyMd)
        assertNull(row.note.anchorStart)
        assertTrue(row.tags.isEmpty())
        // It is still part of what sync sees, and never listed as a note.
        assertEquals(listOf("a"), dao.observeAllIncludingDeleted().first().map { it.note.id })
        assertTrue(dao.observe("", null, null).first().isEmpty())
    }

    @Test fun tombstoningALiveNoteDoesNothing() = runBlocking {
        val dao = db.noteDao()
        dao.save(note("a", title = "Keep me", body = "body"), listOf("t"))
        dao.tombstone("a")
        val row = dao.get("a")!!
        assertFalse(row.note.deleted)
        assertEquals("Keep me", row.note.title)
        assertEquals(listOf("t"), row.tagNames)
    }

    @Test fun aDeletedDayNoteIsGone() = runBlocking {
        val dao = db.noteDao()
        dao.save(dated("d1", "day", "2026-11-09"), emptyList())
        dao.setDeleted("d1", true, 7)
        assertNull(dao.dayNote("2026-11-09"))
    }

    @Test fun planDayNoteIsFoundByPlanAndDay() = runBlocking {
        val dao = db.noteDao()
        dao.save(dated("p5", "plan", "2026-11-09", "bible-in-a-year", 5), emptyList())
        dao.save(dated("p6", "plan", "2026-11-10", "bible-in-a-year", 6), emptyList())
        dao.save(dated("q5", "plan", "2026-11-09", "gospels-30", 5), emptyList())
        assertEquals("p5", dao.planDayNote("bible-in-a-year", 5)?.note?.id)
        assertEquals("q5", dao.planDayNote("gospels-30", 5)?.note?.id)
        assertNull(dao.planDayNote("bible-in-a-year", 7))
        assertEquals(setOf(5, 6), dao.observePlanNoteDays("bible-in-a-year").first().toSet())
        assertEquals(setOf(5), dao.observePlanNoteDays("gospels-30").first().toSet())
    }

    @Test fun datedNotesKeepTheirFieldsThroughSave() = runBlocking {
        val dao = db.noteDao()
        dao.save(dated("p5", "plan", "2026-11-09", "bible-in-a-year", 5), listOf("plan"))
        val back = dao.get("p5")!!
        assertEquals("2026-11-09", back.note.day)
        assertEquals("bible-in-a-year", back.note.planId)
        assertEquals(5, back.note.planDay)
        assertEquals(listOf("plan"), back.tagNames)
    }

    @Test fun datedNotesNeverAppearAsPassageNotes() = runBlocking {
        val dao = db.noteDao()
        dao.save(dated("d1", "day", "2026-11-09"), emptyList())
        assertTrue(dao.covering(43003016).isEmpty())
        assertTrue(dao.observeAnchors().first().isEmpty())
    }

    @Test fun aRunOfChaptersIsCoveredByEveryChapterAndVerseInside() = runBlocking {
        val dao = db.noteDao()
        // Genesis 1-9: from the start of chapter 1 to the end of chapter 9.
        dao.save(note("g", kind = "chapter", s = 1001000, e = 1009999), emptyList())
        for (verse in listOf(1001000, 1001001, 1005003, 1009000, 1009029)) {
            assertEquals("verse id $verse", listOf("g"), dao.covering(verse).map { it.note.id })
        }
        assertTrue(dao.covering(1010001).isEmpty())
        assertTrue(dao.covering(2001001).isEmpty())
    }

    @Test fun anOlderCheckInNeverOverwritesANewerOne() = runBlocking {
        val dao = db.partnerDao()
        fun p(completed: String, asOf: Long) = PartnerEntity("anna", "a", "Anna", "Plan", "2026-11-01", 365, completed, asOf, updated = 99)
        assertTrue(dao.putIfNewer(p("1-3", 20)))
        assertFalse("older one arriving late", dao.putIfNewer(p("1", 10)))
        assertEquals("1-3", dao.get("anna", "a")?.completed)
        assertTrue("newer one", dao.putIfNewer(p("1-9", 30)))
        assertTrue("the very same check-in again is harmless", dao.putIfNewer(p("1-9", 30)))
        assertEquals("1-9", dao.get("anna", "a")?.completed)
    }

    @Test fun partnerCheckInReplacesTheOldOneForTheSamePlan() = runBlocking {
        val dao = db.partnerDao()
        fun p(plan: String, completed: String, asOf: Long) =
            PartnerEntity("anna", plan, "Anna", "Plan $plan", "2026-11-01", 365, completed, asOf, updated = asOf)
        dao.put(p("a", "1-3", 10))
        dao.put(p("b", "1", 11))
        dao.put(p("a", "1-8", 20))
        val all = dao.all()
        assertEquals(2, all.size)
        assertEquals("1-8", dao.get("anna", "a")?.completed)
        assertEquals("1", dao.get("anna", "b")?.completed)
        assertEquals(2, dao.observeAll().first().size)
        dao.delete("anna", "a")
        assertNull(dao.get("anna", "a"))
        assertNotNull(dao.get("anna", "b"))
        dao.clear()
        assertTrue(dao.all().isEmpty())
    }
}
