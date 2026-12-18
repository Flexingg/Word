package app.word.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Opens the real prebuilt asset through Room.createFromAsset. Room validates the pre-packaged schema
 * (columns, types, nullability, primary keys, indices, FTS options) against the entities on first open and
 * throws "Pre-packaged database has an invalid schema" otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BibleDatabaseAssetTest {
    private lateinit var db: BibleDatabase

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = BibleDatabase.builder(context, "test-bible.db").allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    @Test fun assetPassesRoomValidationAndIsQueryable() = runBlocking {
        // Forces copy + schema validation.
        val books = db.bookDao().all()
        assertEquals(66, books.size)
        assertEquals("John", books[42].name)
        val john316 = db.verseDao().verse(43003016)!!
        assertTrue(john316.text.startsWith("For God so loved"))
        assertEquals(31102, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM verses").use { it.moveToFirst(); it.getInt(0) })
        assertEquals(1, db.openHelper.readableDatabase.version)
    }

    @Test fun ftsPorterMatchesInflections() = runBlocking {
        val hits = db.verseDao().search("loved", 1, 66, 5000, 0)
        assertTrue(hits.any { it.id == 43003016 })
        assertTrue(hits.first().offsets.isNotBlank())
        val prefix = db.verseDao().search("shepher*", 1, 66, 10, 0)
        assertTrue(prefix.isNotEmpty())
    }

    @Test fun lexiconAndConcordanceAndCrossRefs() = runBlocking {
        assertEquals("ἀγάπη", db.lexiconDao().entry("G26")!!.lemma)
        assertEquals(106, db.lexiconDao().occurrenceCount("G26"))
        val john = db.lexiconDao().occurrences("G26", 200, 0, 43, 43)
        assertTrue(john.isNotEmpty() && john.all { it.book == 43 })
        assertEquals(john.size, db.lexiconDao().occurrenceCount("G26", 43, 43))
        assertEquals(john.drop(1), db.lexiconDao().occurrences("G26", 200, 1, 43, 43))
        assertEquals(10, db.lexiconDao().occurrences("G26", 10, 0).size)
        assertEquals(45005008, db.crossRefDao().forVerse(43003016).first().toStart)
        assertTrue(db.metaDao().all().isNotEmpty())
    }
}
