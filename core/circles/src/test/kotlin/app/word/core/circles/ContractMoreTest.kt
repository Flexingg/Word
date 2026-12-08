package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractMoreTest {
    @Test fun newNoteStartsAtRevZero() {
        val m = ContractMore.newNote("T", NoteKinds.JOURNAL, "u", day = "2026-12-08")
        assertEquals(0, m["rev"]); assertEquals("journal", m["kind"]); assertEquals("2026-12-08", m["day"]); assertEquals("u", m["updatedBy"])
        assertEquals(ServerTime, m["created"]); assertEquals(ServerTime, m["updated"])
        assertFalse(m.containsKey("studyId")); assertFalse(m.containsKey("passage"))
        assertEquals(mapOf("start" to 1, "end" to 2), ContractMore.newNote("T", "note", "u", passage = VerseRange(1, 2))["passage"])
    }

    @Test fun noteSaveWritesOnlyWhatTheRulesAllow() {
        val m = ContractMore.noteSave("body", 5, "u", null)
        assertEquals(setOf("body", "rev", "updatedBy", "updated"), m.keys)
        assertTrue(ContractMore.noteSave("b", 1, "u", "New title").containsKey("title"))
    }

    @Test fun noteRoundTrips() {
        val n = ContractMore.noteFromMap("n", mapOf("title" to "T", "body" to "B", "rev" to 3L, "updatedBy" to "u", "kind" to "meeting", "studyId" to "s", "passage" to mapOf("start" to 5L, "end" to 6L), "day" to "d", "created" to 1L, "updated" to 2L))
        assertEquals(3, n.rev); assertEquals(VerseRange(5, 6), n.passage); assertEquals("meeting", n.kind)
        assertNull(ContractMore.noteFromMap("n", emptyMap()).passage)
    }

    @Test fun studyMapping() {
        val items = listOf(StudyItem(VerseRange(45001001, 45001999), "Romans 1", 1), StudyItem(VerseRange(45002001, 45002999), "Romans 2", null))
        val m = ContractMore.newStudy("Romans", "d", items, "u")
        assertEquals(0, m["current"])
        val back = ContractMore.studyFromMap("s", m + mapOf("created" to 1L, "updated" to 2L))
        assertEquals(items, back.schedule)
        assertEquals(2, ContractMore.studyEdit("T", "d", items, 9)["current"].let { (it as Int) + 1 })
        assertEquals(0, ContractMore.studyEdit("T", "d", emptyList(), 3)["current"])
    }

    @Test fun followWriteMatchesTheRules() {
        val m = ContractMore.followWrite("u", "Randall", VerseRange(1, 2), 1)
        @Suppress("UNCHECKED_CAST") val f = m["follow"] as Map<String, Any?>
        assertEquals(setOf("uid", "name", "start", "end", "verse", "at"), f.keys)
        assertEquals(ServerTime, f["at"]); assertEquals(ServerTime, m["updated"])
        assertFalse((ContractMore.followWrite("u", "R", VerseRange(1, 2), null)["follow"] as Map<*, *>).containsKey("verse"))
        assertNull(ContractMore.followClear()["follow"])
    }

    @Test fun studyReadsFollow() {
        val s = ContractMore.studyFromMap("s", mapOf("title" to "x", "follow" to mapOf("uid" to "u", "name" to "R", "start" to 10L, "end" to 20L, "verse" to 12L, "at" to 7L)))
        assertEquals(FollowState("u", "R", VerseRange(10, 20), 12, 7L), s.follow)
        assertNull(ContractMore.studyFromMap("s", mapOf("follow" to null)).follow)
    }

    @Test fun planProgressIsMyOwnKeyOnly() {
        val m = ContractMore.planProgress("me", 4)
        assertEquals(setOf("progress.me", "updated"), m.keys)
        assertEquals(mapOf("day" to 4, "updated" to ServerTime), m["progress.me"])
    }

    @Test fun planRoundTrips() {
        val p = ContractMore.planFromMap("p", mapOf("planRef" to "bible-1", "name" to "N", "days" to listOf("a", "b"), "startDate" to "2026-12-01", "progress" to mapOf("u" to mapOf("day" to 3L), "v" to "junk"), "createdBy" to "u"))
        assertEquals(mapOf("u" to 3), p.progress); assertEquals(listOf("a", "b"), p.days)
        assertEquals(emptyMap<String, Any?>(), ContractMore.newPlan("r", "n", emptyList(), "2026-12-01", "u")["progress"])
    }

    @Test fun reflectionAndAnswerAndQuestion() {
        assertEquals(setOf("day", "text", "author", "authorName", "created"), ContractMore.newReflection(2, "t", "u", "N").keys)
        assertEquals(setOf("text", "authorName"), ContractMore.reflectionEdit("t", "N").keys)
        assertEquals(setOf("text", "authorName", "updated"), ContractMore.answerEdit("t", "N").keys)
        assertEquals(setOf("text", "index", "author", "authorName", "order", "created"), ContractMore.newQuestion("q", 1, "u", "N", 1.0).keys)
        assertEquals(4000, (ContractMore.newAnswer("x".repeat(5000), "u", "N")["text"] as String).length)
    }

    @Test fun layerMapsBothWays() {
        val m = ContractMore.layerToMap(mapOf("1-2" to "red"), mapOf("5" to "note"))
        assertEquals(setOf("items", "margin", "updated"), m.keys)
        val l = ContractMore.layerFromMap("u", mapOf("items" to mapOf("1-2" to "red", "x" to 3), "margin" to mapOf("5" to "n")))
        assertEquals(mapOf("1-2" to "red"), l.items); assertEquals(mapOf("5" to "n"), l.margin)
    }

    @Test fun verseActivityCarriesTheRangeAndComment() {
        val m = ContractMore.verseActivity("u", "R", VerseRange(43003016, 43003016), " Love this ", "R shared John 3:16")
        assertEquals("verse", m["type"])
        assertEquals(mapOf("start" to 43003016, "end" to 43003016, "comment" to "Love this"), m["verse"])
        val back = Contract.activityFromMap("c", "a", mapOf("type" to "verse", "verse" to mapOf("start" to 1L, "end" to 2L, "comment" to "hi")))
        assertEquals(SharedVerse(VerseRange(1, 2), "hi"), back.verse)
    }

    @Test fun verseOfWeekWriteAndRead() {
        val m = ContractMore.verseOfWeekWrite("u", VerseRange(1, 2))
        assertEquals(setOf("verseOfWeek", "updated"), m.keys)
        assertEquals(mapOf("start" to 1, "end" to 2, "setBy" to "u", "at" to ServerTime), m["verseOfWeek"])
        val c = Contract.circleFromMap("c", mapOf("name" to "x", "verseOfWeek" to mapOf("start" to 1L, "end" to 2L, "setBy" to "u", "at" to 9L)))
        assertEquals(VerseOfWeek(VerseRange(1, 2), "u", 9L), c.verseOfWeek)
        assertNull(Contract.circleFromMap("c", mapOf("name" to "x")).verseOfWeek)
    }
}
