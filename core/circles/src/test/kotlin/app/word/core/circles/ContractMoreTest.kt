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

    @Test fun circleBookAndChapterRoundTripAndRulesCaps() {
        val metaMap = ContractMore.newCircleBook(
            title = "Mere Christianity",
            author = "C. S. Lewis",
            language = "en",
            about = "Summary",
            format = "",
            contentHash = "h1",
            sectionCount = 0,
            toc = listOf(CircleBookTocEntry(0, 0, "Preface"), CircleBookTocEntry(1, 2, "Right & Wrong")),
            uid = "u1",
            authorName = "Alice",
        )
        assertEquals(setOf("title", "author", "language", "about", "format", "contentHash", "sectionCount", "toc", "addedBy", "addedByName", "created", "updated"), metaMap.keys)
        assertEquals(1, metaMap["sectionCount"])
        assertEquals("book", metaMap["format"])
        @Suppress("UNCHECKED_CAST")
        val tocList = metaMap["toc"] as List<Map<String, Any?>>
        assertEquals(1, tocList[0]["level"])
        val parsedMeta = ContractMore.circleBookFromMap("mere", metaMap + mapOf("created" to 1L, "updated" to 2L))
        assertEquals("Mere Christianity", parsedMeta.title)
        assertEquals(1, parsedMeta.toc[0].level)

        val chMap = ContractMore.circleBookChapterToMap(CircleBookChapter(0, 0, "Preface", "Body"))
        assertEquals(setOf("idx", "level", "title", "text", "updated"), chMap.keys)
        assertEquals(1, chMap["level"])
        val parsedCh = ContractMore.circleBookChapterFromMap(chMap)!!
        assertEquals(1, parsedCh.level)
        assertEquals("Body", parsedCh.text)
    }

    @Test fun crossRefAndBookNoteAndBookQuoteMatchRules() {
        val xrefMap = ContractMore.newCrossRef(
            sourceKind = "book",
            sourceBookId = "mere",
            sourceSection = 0,
            sourceStart = 1,
            sourceEnd = 2,
            targetKind = "bible",
            targetBookId = null,
            targetSection = null,
            targetStart = 43003016,
            targetEnd = 43003016,
            sourceLabel = "Mere 1:1",
            targetLabel = "John 3:16",
            note = "Parallel",
            uid = "u1",
            authorName = "Alice",
        )
        assertEquals(17, xrefMap.size)
        assertNull(xrefMap["targetBookId"])
        assertNull(xrefMap["targetSection"])
        val parsedXref = ContractMore.crossRefFromMap("x1", xrefMap)!!
        assertEquals("mere", parsedXref.sourceBookId)
        assertEquals(43003016, parsedXref.targetStart)

        val br = BookRef("mere", "Mere", 1, "Ch 1", 2, 3, "Snippet")
        val noteMap = ContractMore.newNote("On Pride", NoteKinds.NOTE, "u1", bookRef = br)
        val parsedNote = ContractMore.noteFromMap("n1", noteMap)
        assertEquals(br, parsedNote.bookRef)

        val actMap = ContractMore.bookQuoteActivity("u1", "Alice", SharedBookQuote("mere", "Mere", 0, "Pref", 1, 1, "Hi", "Nice"), "Alice shared")
        assertEquals("book", actMap["type"])
        val parsedAct = Contract.activityFromMap("c1", "a1", actMap)
        assertEquals("Hi", parsedAct.bookQuote?.quote)

        val followMap = ContractMore.bookFollowWrite("u1", "Alice", "mere", 2, 5)
        val st = ContractMore.studyFromMap("s1", mapOf("title" to "Book Study", "bookId" to "mere", "bookTitle" to "Mere") + followMap)
        assertEquals("mere", st.bookId)
        assertEquals("mere", st.follow?.bookId)
        assertEquals(2, st.follow?.section)
        assertEquals(5, st.follow?.block)
    }
}
