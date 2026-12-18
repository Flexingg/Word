package app.word.core.database.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HabitDaoTest {
    private lateinit var db: UserDatabase

    @Before fun setUp() {
        db = UserDatabase.builder(ApplicationProvider.getApplicationContext<Context>(), null).allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    private fun session(start: Long, seconds: Int, kind: String = "READ") =
        SessionEntity(0, start, start + seconds * 1000L, kind, 43003001, 43003016, seconds)

    @Test fun aGrowingSessionIsUpdatedNotDuplicated() = runBlocking {
        val dao = db.habitDao()
        dao.upsertSession(session(1000, 15))
        dao.upsertSession(session(1000, 30))
        dao.upsertSession(session(1000, 99, "LISTEN")) // same start, other kind: separate row
        val rows = dao.observeSessions().first()
        assertEquals(2, rows.size)
        assertEquals(30, rows.first { it.kind == "READ" }.seconds)
    }

    @Test fun markReadCountsOncePerHour() = runBlocking {
        val dao = db.habitDao()
        dao.markRead(43003, 1_000)
        dao.markRead(43003, 2_000)
        assertEquals(1, dao.progressOf(43003)!!.readCount)
        assertEquals(2_000L, dao.progressOf(43003)!!.readAt)
        dao.markRead(43003, 2_000 + HabitDao.COUNT_GAP_MS + 5)
        assertEquals(2, dao.progressOf(43003)!!.readCount)
    }

    @Test fun readAndListenedAreIndependent() = runBlocking {
        val dao = db.habitDao()
        dao.markRead(1001, 10)
        dao.markListened(1001, 20)
        val p = dao.progressOf(1001)!!
        assertEquals(10L, p.readAt); assertEquals(20L, p.listenedAt)
        assertEquals(1, p.readCount); assertEquals(1, p.listenCount)
    }

    @Test fun sessionStartsSinceFilters() = runBlocking {
        val dao = db.habitDao()
        dao.upsertSession(session(100, 10)); dao.upsertSession(session(500, 10))
        assertEquals(listOf(500L), dao.sessionStartsSince(200))
    }

    @Test fun milestonesInsertOnceAndMarkSeen() = runBlocking {
        val dao = db.habitDao()
        dao.insertMilestones(listOf(MilestoneEntity("first_chapter", 5)))
        dao.insertMilestones(listOf(MilestoneEntity("first_chapter", 99)))
        val m = dao.milestones()
        assertEquals(1, m.size); assertEquals(5L, m[0].achievedAt); assertEquals(false, m[0].seen)
        dao.markMilestoneSeen("first_chapter")
        assertTrue(dao.milestones()[0].seen)
    }

    @Test fun planDaoSubscribeProgressAndUnsubscribe() = runBlocking {
        val dao = db.planDao()
        dao.putSubscribed(PlanSubscribedEntity("p", "2026-10-01", "subscription"))
        assertEquals(1L > 0, dao.insertProgress(PlanProgressEntity("p", 1, 5, "read")) > 0)
        assertTrue(dao.insertProgress(PlanProgressEntity("p", 1, 6, "manual")) <= 0) // already completed: ignored
        dao.putOverride(PlanOverrideEntity("p", "{}", 1))
        dao.unsubscribe("p")
        assertTrue(dao.subscribed().isEmpty()); assertTrue(dao.progress().isEmpty()); assertTrue(dao.overrides().isEmpty())
    }

    @Test fun deletingACustomPlanRemovesItsSubscription() = runBlocking {
        val dao = db.planDao()
        dao.putCustom(CustomPlanEntity("custom-1", "n", "d", "i", "{}", 1))
        dao.putSubscribed(PlanSubscribedEntity("custom-1", "2026-10-01", "subscription"))
        dao.deleteCustomPlan("custom-1")
        assertNull(dao.customPlan("custom-1")); assertTrue(dao.subscribed().isEmpty())
    }

    @Test fun readingGateExcludesListeningAndUsesHalfOpenDates() = runBlocking {
        val dao = db.habitDao()
        dao.upsertSession(session(1000, 30))
        dao.upsertSession(session(1000, 30, "LISTEN"))
        dao.upsertSession(session(60000, 20))
        dao.markRead(43003, 1000)
        dao.markRead(43003, 5000)
        dao.markListened(43004, 5000)
        dao.markRead(43005, 60000)
        assertEquals(1, dao.readChapters(1000, 60000).first())
        assertEquals(listOf(30), dao.readingSessions(1000, 60000).first().map { it.seconds })
        assertEquals(3, dao.studyLog().first().size)
    }
}
