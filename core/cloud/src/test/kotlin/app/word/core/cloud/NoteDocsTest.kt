package app.word.core.cloud

import app.word.core.data.cloud.SyncNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteDocsTest {
    private val full = SyncNote(
        "n1", "plan", "Day 5", "Read **John** 3", 43003016, 43004002, listOf("grief", "two words"),
        created = 10, updated = 20, deleted = false, day = "2026-11-09", planId = "bible-in-a-year", planDay = 5,
    )

    @Test fun roundTrips() {
        assertEquals(full, NoteDocs.fromMap(NoteDocs.toMap(full), "n1"))
        val plain = SyncNote("n2", "free", "", "", null, null, emptyList(), 1, 2, true)
        assertEquals(plain, NoteDocs.fromMap(NoteDocs.toMap(plain), "n2"))
    }

    @Test fun numbersFromFirestoreMayComeBackAsAnyNumberType() {
        // Firestore hands integers back as Long; an Int or Double must not be a problem either.
        val m = NoteDocs.toMap(full).toMutableMap().apply {
            put(NoteDocs.ANCHOR_START, 43003016L)
            put(NoteDocs.PLAN_DAY, 5.0)
            put(NoteDocs.UPDATED, 20)
        }
        val n = NoteDocs.fromMap(m, "n1")!!
        assertEquals(43003016, n.anchorStart)
        assertEquals(5, n.planDay)
        assertEquals(20L, n.updated)
    }

    @Test fun missingOptionalFieldsAreFine() {
        val minimal = mapOf<String, Any?>(NoteDocs.KIND to "free", NoteDocs.CREATED to 1L, NoteDocs.UPDATED to 2L)
        val n = NoteDocs.fromMap(minimal, "n3")!!
        assertEquals("n3", n.id)
        assertEquals("", n.title)
        assertEquals(emptyList<String>(), n.tags)
        assertEquals(false, n.deleted)
    }

    @Test fun malformedDocumentsAreRejectedWhole() {
        val ok = NoteDocs.toMap(full)
        assertNull(NoteDocs.fromMap(null, "n1"))
        assertNull("no update time", NoteDocs.fromMap(ok - NoteDocs.UPDATED, "n1"))
        assertNull("no created time", NoteDocs.fromMap(ok - NoteDocs.CREATED, "n1"))
        assertNull("no kind", NoteDocs.fromMap(ok - NoteDocs.KIND, "n1"))
        assertNull("updated is text", NoteDocs.fromMap(ok + (NoteDocs.UPDATED to "yesterday"), "n1"))
        assertNull("tags is not a list", NoteDocs.fromMap(ok + (NoteDocs.TAGS to "grief"), "n1"))
        assertNull("a non-text tag", NoteDocs.fromMap(ok + (NoteDocs.TAGS to listOf("a", 7)), "n1"))
    }

    @Test fun aDocumentThatNamesAnotherNoteIsIgnored() {
        assertNull(NoteDocs.fromMap(NoteDocs.toMap(full), "someone-elses-id"))
        assertNull(NoteDocs.fromMap(NoteDocs.toMap(full.copy(id = "")), ""))
    }
}
