package app.word.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.word.core.database.BibleDatabase
import app.word.core.database.user.UserDatabase
import app.word.core.model.memory.CardState
import app.word.core.model.memory.ReviewRating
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
class CatechismRepositoryTest {
    private lateinit var user: UserDatabase
    private lateinit var bibleDb: BibleDatabase
    private lateinit var memory: MemoryRepository
    private lateinit var repo: CatechismRepository
    private val t0 = 1_767_258_000_000L

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        user = UserDatabase.builder(context, null).allowMainThreadQueries().build()
        bibleDb = androidx.room.Room.inMemoryDatabaseBuilder(context, BibleDatabase::class.java).allowMainThreadQueries().build()
        val bible = BibleRepository(bibleDb.bookDao(), bibleDb.verseDao(), bibleDb.lexiconDao(), bibleDb.crossRefDao(), bibleDb.metaDao())
        memory = MemoryRepository(user.memoryDao(), bible)
        repo = CatechismRepository(user.catechismDao(), user.memoryDao(), memory)
    }

    @After fun tearDown() { user.close(); bibleDb.close() }

    private val file = "# WSC\nDesc.\n\n## 1. Who made you?\nGod (Gen 1:1).\n\n## 2. Why?\nTo glorify him (1 Cor 10:31).\n\n## 3. How?\nBy grace."

    private suspend fun imported(): Catechism {
        val r = repo.importMarkdown(file, now = t0)
        return repo.get(r.catechismId!!)!!
    }

    @Test fun importCreatesACatechismAndReportsTheCount() = runBlocking {
        val r = repo.importMarkdown(file, now = t0)
        assertEquals(3, r.found); assertEquals(3, r.added); assertTrue(r.created)
        val c = repo.get(r.catechismId!!)!!
        assertEquals("WSC", c.title); assertEquals("Desc.", c.description)
        assertEquals(listOf(1, 2, 3), c.items.map { it.number })
        assertEquals("To glorify him (1 Cor 10:31).", c.items[1].answerMd)
        val junk = repo.importMarkdown("not a catechism")
        assertEquals(0, junk.found); assertNull(junk.catechismId); assertEquals(1, repo.catechisms.first().size)
    }

    @Test fun reimportMatchesByNumberKeepsCardsAndHistory() = runBlocking {
        val c = imported()
        repo.memorizeAll(c.id, t0)
        val card1 = repo.cardsOf(c.id).first().getValue(c.items[0].id)
        memory.review(card1, ReviewRating.GOOD, t0)
        val changed = "# WSC\n\n## 1. Who made you?\nGod made me (Gen 1:1).\n\n## 3. How?\nBy grace.\n\n## 4. New?\nYes."
        val r = repo.importMarkdown(changed, into = c.id, now = t0 + 1000)
        assertEquals(CatechismImportResult(c.id, 3, added = 1, updated = 1, created = false), r)
        assertEquals(1, r.unchanged)
        val after = repo.get(c.id)!!
        assertEquals(listOf(1, 2, 3, 4), after.items.map { it.number })
        assertEquals("the item keeps its id", c.items[0].id, after.items[0].id)
        assertEquals("God made me (Gen 1:1).", after.items[0].answerMd)
        assertEquals("To glorify him (1 Cor 10:31).", after.items[1].answerMd) // not in the file: left alone
        assertEquals("WSC", after.title); assertEquals("Desc.", after.description)
        // The card and its review log survive the update.
        val still = repo.cardsOf(c.id).first().getValue(c.items[0].id)
        assertEquals(card1.id, still.id)
        assertEquals(1, user.memoryDao().reviewsOf(card1.id).size)
        // Importing the same file again changes nothing.
        assertEquals(0, repo.importMarkdown(changed, into = c.id, now = t0 + 2000).let { it.added + it.updated })
        assertEquals(t0 + 1000, repo.get(c.id)!!.updated)
    }

    @Test fun exportThenImportRoundTrips() = runBlocking {
        val c = imported()
        val md = repo.exportMarkdown(c.id)!!
        val copy = repo.get(repo.importMarkdown(md, now = t0 + 5).catechismId!!)!!
        assertEquals(c.title, copy.title); assertEquals(c.description, copy.description)
        assertEquals(c.items.map { Triple(it.number, it.question, it.answerMd) }, copy.items.map { Triple(it.number, it.question, it.answerMd) })
    }

    @Test fun itemsAreOrderedByNumberAndEditsKeepTheId() = runBlocking {
        val id = repo.create("Kids", now = t0)
        assertEquals(1, repo.nextNumber(id))
        val b = repo.saveItem(id, null, 5, "Five?", "five", t0)!!
        val a = repo.saveItem(id, null, 2, "Two?", "two", t0)!!
        assertEquals(listOf(a, b), repo.get(id)!!.items.map { it.id })
        assertEquals(6, repo.nextNumber(id))
        repo.saveItem(id, a, 7, "Seven?", "seven", t0 + 1)
        assertEquals(listOf(b, a), repo.get(id)!!.items.map { it.id })
        assertEquals("Seven?", repo.get(id)!!.item(a)!!.question)
    }

    @Test fun memorizeAllMakesOneCardPerItemOnceAndDeletingRemovesTheCards() = runBlocking {
        val c = imported()
        assertEquals(3, repo.memorizeAll(c.id, t0))
        assertEquals(0, repo.memorizeAll(c.id, t0 + 1))
        val cards = user.memoryDao().active()
        assertEquals(3, cards.size)
        assertTrue(cards.all { it.kind == "catechism" && it.catechismId == c.id && it.verseStart == 0 && it.verseEnd == 0 })
        assertEquals(c.items.map { it.id }.toSet(), cards.map { it.itemId }.toSet())
        // Verse cards are unaffected and the deck can tell them apart.
        memory.add(43011035, 43011035, t0)
        assertEquals(1, memory.verseCards.first().size); assertEquals(4, memory.cards.first().size)
        // Removing one item removes its card; removing the catechism removes the rest.
        repo.deleteItem(c.id, c.items[0].id, t0 + 2)
        assertEquals(2, repo.cardsOf(c.id).first().size)
        repo.delete(c.id, t0 + 3)
        assertEquals(1, memory.cards.first().size)
        assertNull(repo.get(c.id)); assertEquals(0, repo.catechisms.first().size)
        assertEquals("the row stays as a tombstone for sync", 1, user.catechismDao().allIncludingDeleted().size)
    }

    @Test fun aSingleItemCanBeMemorizedAndForgottenAndComesBackWithItsHistory() = runBlocking {
        val c = imported()
        val first = (repo.memorizeItem(c.id, c.items[0].id, t0) as AddMemoryResult.Added).cardId
        assertTrue(repo.memorizeItem(c.id, c.items[0].id, t0 + 1) is AddMemoryResult.AlreadyThere)
        assertNull(repo.memorizeItem(c.id, "nope", t0))
        memory.review(repo.cardsOf(c.id).first().getValue(c.items[0].id), ReviewRating.GOOD, t0)
        repo.forgetItem(c.id, c.items[0].id, t0 + 2)
        assertEquals(0, repo.cardsOf(c.id).first().size)
        val again = (repo.memorizeItem(c.id, c.items[0].id, t0 + 3) as AddMemoryResult.Added).cardId
        assertEquals(first, again)
        assertEquals(CardState.NEW, CardState.of(user.memoryDao().card(again)!!.state))
        assertEquals(1, user.memoryDao().reviewsOf(again).size)
    }

    @Test fun catechismCardsAreInTheReviewQueueAndTheQueueCanBeNarrowedToOneCatechism() = runBlocking {
        val a = imported()
        val b = repo.get(repo.importMarkdown("# Other\n## 1. X?\nx", now = t0 + 1).catechismId!!)!!
        repo.memorizeAll(a.id, t0); repo.memorizeAll(b.id, t0)
        memory.add(43011035, 43011035, t0)
        assertEquals(MemoryRepository.NEW_CARDS_PER_DAY, memory.queue(t0 + 10).size) // 5 new cards a day across verses and catechisms
        val onlyB = memory.queue(t0 + 10, catechismId = b.id)
        assertEquals(1, onlyB.size); assertEquals(b.id, onlyB.single().catechismId)
        assertEquals(3, memory.queue(t0 + 10, catechismId = a.id).size)
        assertEquals(1, memory.observeQueueSize(b.id).first())
    }

    @Test fun aWrongReciteAnswerIsAHardReviewOfThatItemsCardAndARightOneChangesNothing() = runBlocking {
        val c = imported()
        repo.memorizeItem(c.id, c.items[0].id, t0)
        val card = repo.cardsOf(c.id).first().getValue(c.items[0].id)
        assertFalse(repo.rateRecite(c.id, c.items[0].id, right = true, now = t0))
        assertEquals(0, user.memoryDao().reviewsOf(card.id).size)
        assertTrue(repo.rateRecite(c.id, c.items[0].id, right = false, now = t0 + 10))
        val log = user.memoryDao().reviewsOf(card.id)
        assertEquals(listOf(ReviewRating.HARD.value), log.map { it.rating })
        assertEquals(1, user.memoryDao().card(card.id)!!.reps)
        // An item without a card just records nothing.
        assertFalse(repo.rateRecite(c.id, c.items[1].id, right = false, now = t0 + 20))
        assertEquals(1, user.memoryDao().reviews().size)
    }

    @Test fun learningACircleCatechismCopiesItMakesCardsAndRemembersTheSource() = runBlocking {
        val content = CatechismContent("Circle WSC", "d", listOf(CatechismItem("i1", 1, "Q1?", "A1"), CatechismItem("i2", 2, "Q2?", "A2 (Rom 3:23)")))
        val id = repo.learnFromCircle("circ", "cat1", 2, content, t0)
        val c = repo.get(id)!!
        assertEquals(Triple("circ", "cat1", 2), Triple(c.sourceCircle, c.sourceId, c.sourceRev))
        assertEquals(listOf("i1", "i2"), c.items.map { it.id })
        assertEquals(2, repo.cardsOf(id).first().size)
        assertEquals("learning twice returns the same copy", id, repo.learnFromCircle("circ", "cat1", 2, content, t0 + 1))
        assertEquals(1, repo.catechisms.first().size)
        assertEquals(id, repo.bySource("circ", "cat1")!!.id)
    }

    @Test fun applyingACircleUpdateKeepsMatchingCardsAddsNewItemsAndDropsRemovedOnes() = runBlocking {
        val v1 = CatechismContent("T", "d", listOf(CatechismItem("i1", 1, "Q1?", "A1"), CatechismItem("i2", 2, "Q2?", "A2")))
        val id = repo.learnFromCircle("circ", "cat1", 1, v1, t0)
        val i1Card = repo.cardsOf(id).first().getValue("i1")
        memory.review(i1Card, ReviewRating.GOOD, t0)
        val v2 = CatechismContent("T2", "d2", listOf(CatechismItem("i1", 1, "Q1?", "A1 changed"), CatechismItem("i3", 3, "Q3?", "A3")))
        repo.applyCircleUpdate(id, 2, v2, t0 + 100)
        val c = repo.get(id)!!
        assertEquals("T2", c.title); assertEquals(2, c.sourceRev)
        assertEquals(listOf("i1", "i3"), c.items.map { it.id }); assertEquals("A1 changed", c.items[0].answerMd)
        val cards = repo.cardsOf(id).first()
        assertEquals(setOf("i1", "i3"), cards.keys)
        assertEquals(i1Card.id, cards.getValue("i1").id)
        assertEquals(1, user.memoryDao().reviewsOf(i1Card.id).size)
    }

    @Test fun memorizedCountsAreReportedPerCircleCatechism() = runBlocking {
        val content = CatechismContent("T", "", listOf(CatechismItem("i1", 1, "Q?", "A"), CatechismItem("i2", 2, "Q?", "A")))
        val id = repo.learnFromCircle("circ", "cat1", 1, content, t0)
        imported() // an unshared catechism is not reported
        assertEquals(mapOf(("circ" to "cat1") to 0), repo.memorizedBySource().first())
        // A card in the review state with stability >= 21 days is memorized.
        val card = user.memoryDao().catechismCard(id, "i1")!!
        user.memoryDao().update(card.copy(state = 2, stability = 25.0, reps = 5, lastReview = t0))
        assertEquals(mapOf(("circ" to "cat1") to 1), repo.memorizedBySource().first())
        repo.setSource(id, null, null, null, t0 + 5)
        assertEquals(emptyMap<Pair<String, String>, Int>(), repo.memorizedBySource().first())
        assertNotNull(repo.get(id))
    }
}
