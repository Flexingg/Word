package app.word.core.database.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatechismDaoTest {
    private lateinit var db: UserDatabase
    private val dao get() = db.catechismDao()

    @Before fun setUp() {
        db = UserDatabase.builder(ApplicationProvider.getApplicationContext<Context>(), null).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private fun cat(id: String, title: String = "WSC", updated: Long = 1) = CatechismEntity(id, title, created = 1, updated = updated)
    private fun item(cid: String, id: String, n: Int, pos: Int = n - 1, a: String = "A$n") = CatechismItemEntity(cid, id, n, "Q$n?", a, pos)

    @Test fun saveReplacesTheItemsAndKeepsOrder() = runBlocking {
        dao.save(cat("k"), listOf(item("k", "b", 2), item("k", "a", 1), item("k", "c", 3)))
        assertEquals(listOf("a", "b", "c"), dao.get("k")!!.sortedItems.map { it.itemId })
        dao.save(cat("k", "Renamed", updated = 2), listOf(item("k", "a", 1, a = "changed"), item("k", "d", 2)))
        val got = dao.get("k")!!
        assertEquals("Renamed", got.catechism.title)
        assertEquals(listOf("a", "d"), got.sortedItems.map { it.itemId })
        assertEquals("changed", got.sortedItems[0].answerMd)
    }

    @Test fun deletingTheCatechismRowCascadesItsItems() = runBlocking {
        dao.save(cat("k"), listOf(item("k", "a", 1)))
        db.openHelper.writableDatabase.execSQL("DELETE FROM catechisms WHERE id = 'k'")
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM catechism_items").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun softDeletedAreHiddenFromTheListButKeptForBackup() = runBlocking {
        dao.save(cat("a", "Zeta"), listOf(item("a", "x", 1))); dao.save(cat("b", "alpha"), emptyList())
        dao.softDelete("a", now = 9)
        assertEquals(listOf("b"), dao.observeAll().first().map { it.catechism.id })
        assertEquals(2, dao.allIncludingDeleted().size)
    }

    @Test fun findsTheCopyOfACircleCatechism() = runBlocking {
        dao.save(cat("k").copy(sourceCircle = "c1", sourceId = "s1", sourceRev = 2), emptyList())
        assertEquals("k", dao.bySource("c1", "s1")!!.catechism.id)
        assertNull(dao.bySource("c1", "other"))
        dao.setSource("k", null, null, null, now = 5)
        assertNull(dao.bySource("c1", "s1"))
    }

    @Test fun catechismCardsDoNotCollideWithVerseCardsAtRangeZero() = runBlocking {
        val m = db.memoryDao()
        m.insert(MemoryCardEntity("cc", 0, 0, created = 1, updated = 1, due = 1, kind = MemoryCardEntity.KIND_CATECHISM, catechismId = "k", itemId = "a"))
        assertNull(m.byRange(0, 0))
        assertEquals("cc", m.catechismCard("k", "a")!!.id)
        m.softDeleteCatechismCards("k", now = 7)
        assertEquals(true, m.card("cc")!!.deleted)
    }
}
