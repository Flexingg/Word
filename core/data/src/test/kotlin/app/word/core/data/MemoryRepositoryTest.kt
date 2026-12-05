package app.word.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.word.core.database.BibleDatabase
import app.word.core.database.user.UserDatabase
import app.word.core.model.memory.CardState
import app.word.core.model.memory.DAY_MS
import app.word.core.model.memory.ReviewRating
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemoryRepositoryTest {
    private lateinit var user: UserDatabase
    private lateinit var bibleDb: BibleDatabase
    private lateinit var repo: MemoryRepository
    private val t0 = 1_767_258_000_000L
    private val john1135 = 43011035

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        user = UserDatabase.builder(context, null).allowMainThreadQueries().build()
        // A two-book slice of the Bible in an in-memory database (the real asset is not available to this module's tests).
        bibleDb = androidx.room.Room.inMemoryDatabaseBuilder(context, BibleDatabase::class.java).allowMainThreadQueries().build()
        val sql = bibleDb.openHelper.writableDatabase
        sql.execSQL("INSERT INTO books (id, osis, name, abbrev, testament, chapter_count, aliases) VALUES (43, 'John', 'John', 'Jn', 'NT', 21, '')")
        for ((id, text) in listOf(
            43003016 to "For God so loved the world, that he gave his one and only Son.",
            43003017 to "For God did not send his Son into the world to condemn the world.",
            43011035 to "Jesus wept.",
        )) {
            sql.execSQL("INSERT INTO verses (id, book, chapter, verse, text, tokens, para) VALUES ($id, 43, ${id / 1000 % 1000}, ${id % 1000}, '$text', '', 0)")
        }
        val bible = BibleRepository(bibleDb.bookDao(), bibleDb.verseDao(), bibleDb.lexiconDao(), bibleDb.crossRefDao(), bibleDb.metaDao())
        repo = MemoryRepository(user.memoryDao(), bible)
    }

    @After fun tearDown() { user.close(); bibleDb.close() }

    @Test fun addingTheSameVerseTwiceKeepsOneCardAndDeletingAllowsItBack() = runBlocking {
        val first = repo.add(john1135, john1135, t0) as AddMemoryResult.Added
        assertTrue(repo.add(john1135, john1135, t0 + 1) is AddMemoryResult.AlreadyThere)
        assertEquals(1, user.memoryDao().active().size)
        repo.delete(first.cardId, t0 + 2)
        assertEquals(0, user.memoryDao().active().size)
        val again = repo.add(john1135, john1135, t0 + 3) as AddMemoryResult.Added
        assertEquals("a deleted card is revived, not duplicated", first.cardId, again.cardId)
        assertEquals(CardState.NEW, user.memoryDao().card(again.cardId)!!.state.let(CardState::of))
    }

    @Test fun reviewingSchedulesLogsAndAdvancesTheClozeStage() = runBlocking {
        val id = (repo.add(john1135, john1135, t0) as AddMemoryResult.Added).cardId
        var card = repo.queue(t0).single()
        card = repo.review(card, ReviewRating.GOOD, t0)
        assertEquals(CardState.LEARNING, card.schedule.state)
        assertEquals(1, card.clozeStage) // first Good gives stability 2.3 days, enough to leave "read"
        card = repo.review(card, ReviewRating.GOOD, t0 + 10 * 60_000)
        assertEquals(CardState.REVIEW, card.schedule.state)
        val log = user.memoryDao().reviewsOf(id)
        assertEquals(listOf(0, 1), log.map { it.state })
        assertEquals(2.0, log[1].scheduledDays, 1e-9)
        assertEquals(card.schedule.due, user.memoryDao().card(id)!!.due)

        card = repo.review(card, ReviewRating.AGAIN, card.schedule.due)
        assertEquals(CardState.RELEARNING, card.schedule.state)
        assertEquals(0, card.clozeStage)
        assertEquals(1, card.schedule.lapses)
    }

    @Test fun theQueueHoldsDueCardsThenOnlyTodaysAllowanceOfNewOnes() = runBlocking {
        for (i in 1..8) repo.add(43001000 + i, 43001000 + i, t0 + i)
        assertEquals(MemoryRepository.NEW_CARDS_PER_DAY, repo.queue(t0 + 100).size)
        // Starting one uses up a slot, but the card now waits for its learning step instead.
        repo.review(repo.queue(t0 + 100).first(), ReviewRating.GOOD, t0 + 100)
        val queue = repo.queue(t0 + 100)
        assertEquals(MemoryRepository.NEW_CARDS_PER_DAY - 1, queue.size)
        assertTrue(queue.all { it.isNew })
        // Ten minutes later it is due again, ahead of the new cards.
        val later = repo.queue(t0 + 100 + 11 * 60_000)
        assertEquals(false, later.first().isNew)
        // Tomorrow the allowance is back.
        assertEquals(1 + MemoryRepository.NEW_CARDS_PER_DAY, repo.queue(t0 + 2 * DAY_MS).size)
    }

    @Test fun resetMakesTheCardNewAgain() = runBlocking {
        val id = (repo.add(john1135, john1135, t0) as AddMemoryResult.Added).cardId
        repo.review(repo.queue(t0).single(), ReviewRating.EASY, t0)
        repo.resetProgress(id, t0 + 5)
        val card = user.memoryDao().card(id)!!
        assertEquals(0, card.state); assertEquals(0, card.reps); assertEquals(0, card.clozeStage); assertEquals(0.0, card.stability, 0.0)
        assertEquals(1, user.memoryDao().reviewsOf(id).size) // the history stays
    }

    @Test fun versesComeFromTheBundledBible() = runBlocking {
        repo.add(john1135, john1135, t0)
        val verse = repo.verse(repo.queue(t0).single())
        assertEquals("John 11:35", verse.reference)
        assertTrue(verse.text, verse.text.startsWith("Jesus wept"))
        repo.add(43003016, 43003017, t0)
        assertEquals("John 3:16-17", repo.verse(repo.queue(t0).first { it.verseStart == 43003016 }).reference)
    }

    @Test fun exportsTheDeckAsCsv() = runBlocking {
        repo.add(john1135, john1135, t0)
        val csv = repo.exportCsv(java.time.ZoneOffset.UTC)
        val lines = csv.trimEnd().split("\r\n")
        assertEquals("reference,text,due,interval_days", lines[0])
        assertTrue(lines[1], lines[1].startsWith("John 11:35,Jesus wept"))
        assertTrue(lines[1], lines[1].endsWith(",2026-01-01,0"))
    }
}
