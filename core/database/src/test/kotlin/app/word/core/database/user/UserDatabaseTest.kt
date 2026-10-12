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
        dao.setDeleted("a", true)
        assertTrue(dao.observe("", null, null).first().isEmpty())
        assertTrue(dao.observeTags().first().isEmpty())
        assertEquals(1, dao.allIncludingDeleted().size)
        assertTrue(dao.allIncludingDeleted().single().note.deleted)
        dao.setDeleted("a", false)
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
}
