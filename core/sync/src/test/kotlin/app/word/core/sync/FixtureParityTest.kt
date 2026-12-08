package app.word.core.sync

import app.word.core.database.user.SyncCollections
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Parity with the web: the fixtures in src/test/resources/fixtures are produced by web/scripts/gen-sync-fixtures.ts
 * with the real web codec. Every document is decoded into Room rows and re-encoded; the result must be identical.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FixtureParityTest {
    private val db = newDb()
    private val store = DocStore(db)

    @Before fun open() { db.openHelper.writableDatabase }
    @After fun close() = db.close()

    @Test fun everyCollectionRoundTripsIdentically() {
        var checked = 0
        for (c in SyncCollections.ALL) {
            val docs = loadFixture(c)
            assertTrue("no fixtures for $c", docs.isNotEmpty())
            // Decode everything first (parents before children, SyncCollections.ALL order), then re-encode.
            for (d in docs) {
                if (d.deleted && c !in SOFT_DELETED) continue
                val ok = store.applying { store.apply(c, d.id, d.data, d.created, d.updated, d.deleted) }
                assertTrue("$c/${d.id} could not be stored", ok)
            }
            for (d in docs) {
                if (d.deleted && c !in SOFT_DELETED) {
                    assertEquals("tombstone $c/${d.id} must not create a row", null, store.build(c, d.id))
                    continue
                }
                val built = checkNotNull(store.build(c, d.id)) { "$c/${d.id} missing after apply" }
                assertEquals("$c/${d.id}", normalize(d.data), normalize(built.fields))
                assertEquals("$c/${d.id} deleted", d.deleted, built.deleted)
                if (c in SOFT_DELETED) assertEquals("$c/${d.id} created", d.created, built.created)
                checked++
            }
        }
        assertTrue(checked > 30)
    }

    /** Collections whose tombstones stay as a soft-deleted local row. */
    private val SOFT_DELETED = setOf(SyncCollections.NOTES, SyncCollections.MEMORY_CARDS, SyncCollections.CATECHISMS)

    @Test fun applyingFromTheCloudDoesNotFillTheOutbox() {
        for (c in SyncCollections.ALL) for (d in loadFixture(c)) {
            if (!d.deleted) store.applying { store.apply(c, d.id, d.data, d.created, d.updated) }
        }
        assertEquals(0, store.outboxCount())
    }

    @Test fun settingsFixturesParseLikeTheWebForTheSyncedKeys() {
        val cases = (kotlinx.serialization.json.Json.parseToJsonElement(fixtureText("settings.json")) as kotlinx.serialization.json.JsonObject)["cases"] as kotlinx.serialization.json.JsonArray
        assertTrue(cases.size >= 3)
        for (case in cases) {
            val o = case as kotlinx.serialization.json.JsonObject
            @Suppress("UNCHECKED_CAST") val raw = o["raw"]!!.toKotlin() as Map<String, Any?>
            @Suppress("UNCHECKED_CAST") val parsed = o["parsed"]!!.toKotlin() as Map<String, Any?>
            val ours = SettingsMapper.fromDocument(raw)
            for ((key, v) in ours) {
                if (key == SettingsMapper.POSITION) { assertEquals(normalize(parsed[key]), normalize(v)); continue }
                val webValue = if (key.contains('.')) {
                    val (g, n) = key.split('.', limit = 2)
                    @Suppress("UNCHECKED_CAST") (parsed[g] as Map<String, Any?>)[n]
                } else parsed[key]
                val a = (v as? Number)?.toDouble(); val b = (webValue as? Number)?.toDouble()
                if (a != null && b != null) assertEquals("${o["name"]} $key", b, a, 0.006) else assertEquals("${o["name"]} $key", webValue, v)
            }
        }
    }
}
