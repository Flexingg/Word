package app.word.core.circles

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.word.core.data.BibleRepository
import app.word.core.data.CatechismContent
import app.word.core.data.CatechismItem
import app.word.core.data.CatechismRepository
import app.word.core.data.HabitClock
import app.word.core.data.MemoryRepository
import app.word.core.database.BibleDatabase
import app.word.core.database.user.UserDatabase
import app.word.core.sync.Account
import app.word.core.sync.AccountManager
import app.word.core.sync.SignInResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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

private class Accounts(acc: Account?) : AccountManager {
    override val isAvailable = true
    override val account: StateFlow<Account?> = MutableStateFlow(acc)
    override suspend fun signInWithGoogle(activityContext: Context) = SignInResult.Cancelled
    override suspend fun signOut() = Unit
}

private class NoPrayers : PersonalPrayerSource { override suspend fun prayer(id: String): PersonalPrayer? = null }

private class Clock : HabitClock() {
    override fun nowMs() = 1_000L
    override fun zone(): java.time.ZoneId = java.time.ZoneOffset.UTC
}

/** The circle store with just the catechism part: published docs are kept in memory, everything else is the no-op backend's. */
private class CatBackend : CirclesBackend by NoopCirclesBackend {
    override val isAvailable = true
    val docs = linkedMapOf<String, CircleCatechism>()
    val circleUpdates = mutableListOf<Map<String, Any?>>()
    val activity = mutableListOf<Map<String, Any?>>()
    var nextId = 1
    var published: Map<String, Any?>? = null
    var lastUpdate: Map<String, Any?>? = null

    override suspend fun publishCatechism(cid: String, fields: Map<String, Any?>): String {
        published = fields
        val id = "cat${nextId++}"
        docs[id] = ContractCatechism.catechismFromMap(id, fields.mapValues { if (it.value === ServerTime) 1L else it.value })
        return id
    }

    override suspend fun updateCatechism(cid: String, id: String, build: (CircleCatechism) -> Map<String, Any?>?): Int? {
        val cur = docs[id] ?: throw IllegalStateException("gone")
        val fields = build(cur) ?: return null
        lastUpdate = fields
        docs[id] = ContractCatechism.catechismFromMap(id, fields.mapValues { if (it.value === ServerTime) 1L else it.value } + ("publishedBy" to cur.publishedBy))
        return docs.getValue(id).rev
    }

    override fun observeCatechisms(cid: String): Flow<List<CircleCatechism>> = flowOf(docs.values.toList())
    override suspend fun updateCircle(cid: String, fields: Map<String, Any?>) { circleUpdates += fields }
    override suspend fun addActivity(cid: String, fields: Map<String, Any?>) { activity += fields }
    override suspend fun deleteCatechism(cid: String, id: String) { docs.remove(id) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatechismCirclesTest {
    private lateinit var user: UserDatabase
    private lateinit var bibleDb: BibleDatabase
    private lateinit var local: CatechismRepository
    private val backend = CatBackend()
    private val me = Account("u1", "Randall", "r@example.com", null)

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        user = UserDatabase.builder(context, null).allowMainThreadQueries().build()
        bibleDb = androidx.room.Room.inMemoryDatabaseBuilder(context, BibleDatabase::class.java).allowMainThreadQueries().build()
        val bible = BibleRepository(bibleDb.bookDao(), bibleDb.verseDao(), bibleDb.lexiconDao(), bibleDb.crossRefDao(), bibleDb.metaDao())
        local = CatechismRepository(user.catechismDao(), user.memoryDao(), MemoryRepository(user.memoryDao(), bible))
    }

    @After fun tearDown() { user.close(); bibleDb.close() }

    private fun repo(acc: Account? = me) = CirclesRepository(Accounts(acc), backend, NoPrayers(), Clock(), null, null, local)

    private suspend fun myCatechism(title: String = "WSC"): String {
        val id = local.create(title, "Desc", now = 1)
        local.saveItem(id, null, 1, "Who?", "God (Gen 1:1).", 1)
        local.saveItem(id, null, 2, "Why?", "To glorify him (1 Cor 10:31).", 1)
        return id
    }

    // ----- contract mapping ---------------------------------------------------------------------------------------

    @Test fun newCatechismMapsToTheContractShape() = runBlocking {
        val items = listOf(CatechismItem("a", 1, " Q? ", " A "), CatechismItem("b", 2, "Q2?", "A2"))
        val m = ContractCatechism.newCatechism(CatechismContent(" WSC ", " d ", items), "u1", "Randall")
        assertEquals(setOf("title", "description", "items", "rev", "publishedBy", "publishedByName", "created", "updated"), m.keys)
        assertEquals("WSC", m["title"]); assertEquals("d", m["description"]); assertEquals(1, m["rev"])
        assertEquals(ServerTime, m["created"]); assertEquals(ServerTime, m["updated"])
        assertEquals(listOf(mapOf("id" to "a", "n" to 1, "q" to "Q?", "a" to "A"), mapOf("id" to "b", "n" to 2, "q" to "Q2?", "a" to "A2")), m["items"])
        assertEquals(setOf("title", "description", "items", "rev", "updated"), ContractCatechism.catechismUpdate(CatechismContent("t", "", items), 4).keys)
    }

    @Test fun capsAreEnforcedBeforeWriting() {
        val many = (1..600).map { CatechismItem("i$it", it, "q".repeat(1500), "a".repeat(9000)) }
        val m = ContractCatechism.newCatechism(CatechismContent("t".repeat(300), "d".repeat(5000), many), "u", "n")
        assertEquals(200, (m["title"] as String).length); assertEquals(4000, (m["description"] as String).length)
        @Suppress("UNCHECKED_CAST") val items = m["items"] as List<Map<String, Any?>>
        assertEquals(500, items.size); assertEquals(1000, (items[0]["q"] as String).length); assertEquals(8000, (items[0]["a"] as String).length)
    }

    @Test fun docAndCircleFieldsReadBack() {
        val cat = ContractCatechism.catechismFromMap(
            "c1",
            mapOf("title" to "T", "description" to "d", "items" to listOf(mapOf("id" to "i", "n" to 3L, "q" to "Q", "a" to "A"), mapOf("n" to 1L)), "rev" to 4L, "publishedBy" to "u", "publishedByName" to "R", "created" to 1L, "updated" to 2L),
        )
        assertEquals(4, cat.rev); assertEquals(listOf(CatechismItem("i", 3, "Q", "A")), cat.items)
        assertTrue(ContractCatechism.updateAvailable(cat, 3)); assertFalse(ContractCatechism.updateAvailable(cat, 4)); assertFalse(ContractCatechism.updateAvailable(cat, null))
        val circle = Contract.circleFromMap("c", mapOf("name" to "n", "catechismOfWeek" to mapOf("catechismId" to "c1", "itemId" to "i", "n" to 12L, "q" to "Why?", "setBy" to "u", "at" to 9L)))
        assertEquals(CatechismOfWeek("c1", "i", 12, "Why?", "u", 9L), circle.catechismOfWeek)
        assertNull(Contract.circleFromMap("c", mapOf("name" to "n", "catechismOfWeek" to mapOf("q" to "x"))).catechismOfWeek)
        assertEquals(ActivityType.CATECHISM, ActivityType.of("catechism")); assertEquals(ActivityType.CATECHISM_OF_WEEK, ActivityType.of("catechismOfWeek"))
    }

    @Test fun ofWeekWriteIsASnapshotOfTheQuestion() {
        val m = ContractCatechism.ofWeekWrite("u1", "c1", CatechismItem("i", 12, "Why?", "A"))
        @Suppress("UNCHECKED_CAST") val w = m["catechismOfWeek"] as Map<String, Any?>
        assertEquals(mapOf("catechismId" to "c1", "itemId" to "i", "n" to 12, "q" to "Why?", "setBy" to "u1", "at" to ServerTime), w)
        assertEquals(ServerTime, m["updated"])
    }

    @Test fun progressCarriesCatechismCountsOnlyWhenGiven() {
        assertFalse(Contract.progressToMap(ProgressSummary(1, true, "John 3", null, null)).containsKey("catechisms"))
        val m = Contract.progressToMap(ProgressSummary(1, true, "", null, null, catechisms = mapOf("c1" to 12, "c2" to 0)))
        assertEquals(mapOf("c1" to 12, "c2" to 0), m["catechisms"])
        val p = Contract.progressFromMap("u", m + ("updated" to 5L))
        assertEquals(mapOf("c1" to 12, "c2" to 0), p.catechisms)
    }

    @Test fun noticesAreBuiltForTheNewActivityTypes() {
        val circle = Circle("c1", "Family", CircleKind.GROUP, listOf("o"), listOf("o", "m"), null, null)
        fun act(type: ActivityType, id: String) = Activity(id, "c1", type, "m", "Mia", null, "Mia did it", emptyMap(), 1L)
        val notices = NoticeBuilder.build(circle, "o", CircleChanges(listOf(act(ActivityType.CATECHISM, "a"), act(ActivityType.CATECHISM_OF_WEEK, "b"))), 0)
        assertEquals(listOf("Mia shared a catechism in Family", "New question of the week in Family"), notices.map { it.title })
        assertTrue(notices.all { it.link == "word://circle/c1" })
        assertTrue("own actions never notify", NoticeBuilder.build(circle, "m", CircleChanges(listOf(act(ActivityType.CATECHISM, "a"))), 0).isEmpty())
    }

    // ----- publishing ---------------------------------------------------------------------------------------------

    @Test fun firstPublishCreatesTheDocRememberstheSourceAndPostsActivity() = runBlocking {
        val id = myCatechism()
        val r = repo().publishCatechism("c1", id).getOrThrow() as CirclesRepository.Published.New
        assertEquals("cat1", r.id)
        assertEquals(1, backend.published!!["rev"]); assertEquals("u1", backend.published!!["publishedBy"]); assertEquals("Randall", backend.published!!["publishedByName"])
        val c = local.get(id)!!
        assertEquals(Triple("c1", "cat1", 1), Triple(c.sourceCircle, c.sourceId, c.sourceRev))
        val a = backend.activity.single()
        assertEquals("catechism", a["type"]); assertEquals("Randall shared the WSC", a["summary"]); assertEquals("circles/c1/catechisms/cat1", a["ref"])
    }

    @Test fun publishingAgainSendsAnUpdateWithTheNextRevOrNothingWhenUnchanged() = runBlocking {
        val id = myCatechism()
        repo().publishCatechism("c1", id)
        backend.activity.clear()
        assertEquals(CirclesRepository.Published.Unchanged, repo().publishCatechism("c1", id).getOrThrow())
        assertTrue(backend.activity.isEmpty())
        local.saveItem(id, null, 3, "How?", "Grace.", 5)
        val r = repo().publishCatechism("c1", id).getOrThrow() as CirclesRepository.Published.Updated
        assertEquals(2, r.rev)
        assertEquals(2, local.get(id)!!.sourceRev)
        assertEquals(3, (backend.lastUpdate!!["items"] as List<*>).size)
        assertEquals("Randall updated the WSC", backend.activity.single()["summary"])
    }

    @Test fun anEmptyCatechismOrASignedOutUserCannotPublish() = runBlocking {
        val empty = local.create("Empty", now = 1)
        assertEquals("Add a question before sharing it", repo().publishCatechism("c1", empty).exceptionOrNull()?.message)
        assertEquals("Sign in to use Circles", repo(acc = null).publishCatechism("c1", myCatechism()).exceptionOrNull()?.message)
        assertTrue(backend.docs.isEmpty())
    }

    // ----- learning, updates, question of the week ----------------------------------------------------------------

    @Test fun learnThisCopiesTheCatechismAndAnUpdateCanBeApplied() = runBlocking {
        val theirs = CircleCatechism("cat9", "Kids", "d", listOf(CatechismItem("i1", 1, "Q1?", "A1"), CatechismItem("i2", 2, "Q2?", "A2")), 1, "u2", "Mia", 1, 1)
        val id = repo().learnCatechism("c1", theirs).getOrThrow()
        val c = local.get(id)!!
        assertEquals(Triple("c1", "cat9", 1), Triple(c.sourceCircle, c.sourceId, c.sourceRev))
        assertEquals(2, local.cardsOf(id).first().size)
        assertFalse(ContractCatechism.updateAvailable(theirs, c.sourceRev))
        val v2 = theirs.copy(rev = 2, title = "Kids 2", items = theirs.items + CatechismItem("i3", 3, "Q3?", "A3"))
        assertTrue(ContractCatechism.updateAvailable(v2, c.sourceRev))
        repo().applyCatechismUpdate(id, v2).getOrThrow()
        val after = local.get(id)!!
        assertEquals("Kids 2", after.title); assertEquals(2, after.sourceRev); assertEquals(3, after.items.size)
        assertEquals(3, local.cardsOf(id).first().size)
        assertFalse(ContractCatechism.updateAvailable(v2, after.sourceRev))
        assertNotNull(local.bySource("c1", "cat9"))
    }

    @Test fun settingTheQuestionOfTheWeekWritesTheCircleDocAndAnActivity() = runBlocking {
        repo().setCatechismOfWeek("c1", "cat1", CatechismItem("i", 12, "What is the chief end of man?", "A")).getOrThrow()
        @Suppress("UNCHECKED_CAST") val w = backend.circleUpdates.single()["catechismOfWeek"] as Map<String, Any?>
        assertEquals("u1", w["setBy"]); assertEquals(12, w["n"]); assertEquals("i", w["itemId"])
        val a = backend.activity.single()
        assertEquals("catechismOfWeek", a["type"]); assertEquals("Randall set the question of the week: Q12. What is the chief end of man?", a["summary"])
    }

    @Test fun progressTargetsAndCountsFollowTheSharesAndTheLearnedCopies() = runBlocking {
        val theirs = CircleCatechism("cat9", "Kids", "", listOf(CatechismItem("i1", 1, "Q1?", "A1")), 1, "u2", "Mia", 1, 1)
        repo().learnCatechism("c1", theirs)
        assertEquals(mapOf("c1" to mapOf("cat9" to 0)), repo().memorizedByCircle.first())
    }
}
