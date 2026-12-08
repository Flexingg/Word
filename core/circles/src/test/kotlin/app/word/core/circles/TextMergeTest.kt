package app.word.core.circles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMergeTest {
    private val base = "Romans 1\n\nPaul greets the church in Rome.\n\nQuestions:\n1. Who wrote it?\n"

    @Test fun concurrentEditsInDifferentPlacesKeepBothPeoplesWords() {
        val mine = base.replace("Paul greets", "Paul warmly greets")
        val theirs = base + "2. Why did he write?\n"
        val merged = TextMerge.merge3(base, mine, theirs)
        assertTrue(merged, merged.contains("Paul warmly greets"))
        assertTrue(merged, merged.contains("2. Why did he write?"))
    }

    @Test fun unchangedLocalTakesTheRemote() {
        assertEquals("remote", TextMerge.merge3("a", "a", "remote"))
    }

    @Test fun unchangedRemoteOrSameEditKeepsLocal() {
        assertEquals("mine", TextMerge.merge3("a", "mine", "a"))
        assertEquals("same", TextMerge.merge3("a", "same", "same"))
    }

    @Test fun anInsertThatCannotBePlacedIsAppendedNotDropped() {
        val merged = TextMerge.merge3("alpha beta gamma", "alpha beta MYWORDS gamma", "completely different text here")
        assertTrue(merged, merged.contains("MYWORDS"))
    }

    @Test fun matchingRevWritesLocalAndBumpsRev() {
        assertEquals(TextMerge.Resolved("mine", 5), TextMerge.resolveSave(4, "old", "mine", 4, "old"))
    }

    @Test fun staleRevMergesAndBumpsFromTheServerRev() {
        val r = TextMerge.resolveSave(4, "one two", "one TWO", 6, "ONE two")
        assertEquals(7, r.rev)
        assertEquals("ONE TWO", r.body)
    }

    @Test fun cursorFollowsAnInsertBeforeIt() {
        // Cursor after "hello" (offset 5) while someone inserts ">> " at the start.
        assertEquals(8, TextMerge.mapCursor("hello world", ">> hello world", 5))
    }

    @Test fun cursorStaysPutWhenTheEditIsAfterIt() {
        assertEquals(5, TextMerge.mapCursor("hello world", "hello world!!", 5))
    }

    @Test fun cursorIsClamped() {
        assertEquals(0, TextMerge.mapCursor("abc", "", 3))
        assertEquals(2, TextMerge.mapCursor("same", "same", 2))
    }

    @Test fun remoteSnapshotMergesIntoUnsavedTypingAndKeepsTheCursor() {
        val s = TextMerge.EditorState(base = "line one\nline two\n", baseRev = 3, text = "line one\nline two edited\n", selStart = 24, selEnd = 24)
        // Someone else added a header above; my typing at the end must survive and the cursor shifts with it.
        val n = TextMerge.applyRemote(s, 4, "# Title\nline one\nline two\n")!!
        assertEquals(4, n.baseRev)
        assertEquals("# Title\nline one\nline two\n", n.base)
        assertEquals("# Title\nline one\nline two edited\n", n.text)
        assertEquals(n.text.length - 1, n.selStart)
    }

    @Test fun olderOrEqualSnapshotsAreIgnored() {
        val s = TextMerge.EditorState("a", 3, "a", 0, 0)
        assertNull(TextMerge.applyRemote(s, 3, "b"))
        assertNull(TextMerge.applyRemote(s, 2, "b"))
    }

    @Test fun presenceIgnoresStaleMeAndNotEditing() {
        val now = 1_000_000L
        val rows = listOf(
            Presence("me", "Randall", true, now), Presence("a", "Sarah", true, now - 10_000), Presence("b", "Old", true, now - 61_000),
            Presence("c", "Idle", false, now), Presence("d", "Pending", true, null),
        )
        assertEquals(listOf("Sarah", "Pending"), PresenceRules.editingNow(rows, "me", now))
        assertEquals("", PresenceRules.label(emptyList()))
        assertEquals("Sarah is editing", PresenceRules.label(listOf("Sarah")))
        assertEquals("Sarah and Mom are editing", PresenceRules.label(listOf("Sarah", "Mom")))
        assertEquals("Sarah and 2 others are editing", PresenceRules.label(listOf("Sarah", "Mom", "Dad")))
    }
}
