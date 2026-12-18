package app.word.core.database.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemoryDaoTest {
    private lateinit var db: UserDatabase
    private val dao get() = db.memoryDao()

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = UserDatabase.builder(context, null).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private fun card(id: String, updated: Long = 1, start: Int = 43003016, due: Long = 10) =
        MemoryCardEntity(id, start, start, created = 1, updated = updated, due = due)

    private fun review(cardId: String, at: Long) =
        MemoryReviewEntity(cardId = cardId, reviewedAt = at, rating = 3, state = 0, elapsedDays = 0.0, scheduledDays = 1.0)

    @Test fun activeCardsAreOrderedByDueAndExcludeDeleted() = runBlocking {
        dao.insert(card("late", due = 50)); dao.insert(card("soon", due = 5)); dao.insert(card("gone", due = 1))
        dao.softDelete("gone", now = 99)
        assertEquals(listOf("soon", "late"), dao.observeActive().first().map { it.id })
        assertEquals(3, dao.all().size) // the backup still sees the tombstone
        assertEquals(99, dao.card("gone")!!.updated)
    }

    @Test fun mergeKeepsTheNewerCopyAndReportsChanges() = runBlocking {
        assertTrue(dao.mergeCard(card("a", updated = 5).copy(reps = 1)))
        assertFalse("older copy loses", dao.mergeCard(card("a", updated = 4).copy(reps = 9)))
        assertFalse("same time keeps the local copy", dao.mergeCard(card("a", updated = 5).copy(reps = 7)))
        assertTrue(dao.mergeCard(card("a", updated = 6).copy(reps = 2, deleted = true)))
        assertEquals(2, dao.card("a")!!.reps)
        assertTrue(dao.card("a")!!.deleted)
    }

    @Test fun updatingACardKeepsItsReviewLog() = runBlocking {
        dao.insert(card("a"))
        dao.applyReview(card("a", updated = 2).copy(reps = 1), review("a", 100))
        dao.applyReview(card("a", updated = 3).copy(reps = 2), review("a", 200))
        dao.mergeCard(card("a", updated = 4).copy(reps = 3))
        assertEquals(listOf(100L, 200L), dao.reviewsOf("a").map { it.reviewedAt })
    }

    @Test fun reviewsAreDeduplicatedPerCardAndInstant() = runBlocking {
        dao.insert(card("a"))
        dao.insertReviews(listOf(review("a", 100), review("a", 100), review("a", 101)))
        dao.insertReviews(listOf(review("a", 100)))
        assertEquals(2, dao.reviews().size)
    }

    @Test fun newCardsStartedCountsFirstReviewsOnly() = runBlocking {
        dao.insert(card("a")); dao.insert(card("b"))
        dao.insertReviews(
            listOf(
                review("a", 100), review("a", 500).copy(state = 1), review("b", 90),
                review("b", 5).copy(state = 0),
            ),
        )
        assertEquals(2, dao.newCardsStartedSince(50))
    }

    @Test fun clearingRemovesReviewsAndCards() = runBlocking {
        dao.insert(card("a")); dao.insertReviews(listOf(review("a", 1)))
        dao.clearReviews(); dao.clearCards()
        assertNull(dao.card("a")); assertTrue(dao.reviews().isEmpty())
    }

    @Test fun changesAreQueuedForCloudSync() = runBlocking {
        dao.insert(card("a")); dao.insertReviews(listOf(review("a", 7))); dao.softDelete("a", 2)
        val queued = db.openHelper.readableDatabase.query("SELECT collection, doc_id FROM sync_outbox ORDER BY collection").use { c ->
            generateSequence { if (c.moveToNext()) c.getString(0) to c.getString(1) else null }.toList()
        }
        assertEquals(listOf("memoryCards" to "a", "memoryReviews" to "a_7"), queued)
    }

    @Test fun undoGuardsAgainstLaterChangesAndRestoresReviewLog() = runBlocking {
        dao.insert(card("a"))
        dao.applyReview(card("a", updated = 10, due = 90), review("a", 10))
        assertEquals(false, dao.undoReview(card("a"), 9))
        assertEquals(1, dao.reviews().size)
        assertEquals(true, dao.undoReview(card("a", updated = 12), 10))
        assertEquals(10L, dao.card("a")!!.due)
        assertEquals(0, dao.reviews().size)
    }
}
