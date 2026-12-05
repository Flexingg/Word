package app.word.core.markdown

import app.word.core.markdown.WikiIndex.SuggestionKind
import app.word.core.markdown.WikiIndex.Target
import app.word.core.markdown.WikiTest.note
import app.word.core.markdown.WikiTest.parser
import app.word.core.model.BibleRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WikiIndexTest {
    private fun index(vararg notes: WikiNote) = WikiIndex.build(notes.toList(), parser)

    private val grace = note("g", "Grace", "Unmerited favour. See [[Faith]] and [[John 3:16]]. #theme/grace", updated = 1)
    private val faith = note("f", "Faith", "Needs [[grace]] and [[Hope]].\n- also [[Hope|hoping]]", tags = listOf("virtue"), updated = 2)
    private val diary = note("d", "", "Today I read [[Grace#Definition|grace]]. #virtue #Prayer", updated = 3)

    @Test fun noteLinksResolveByTitleCaseInsensitively() {
        val i = index(grace, faith, diary)
        assertEquals("g", i.resolve("GRACE")!!.id)
        assertEquals("g", i.resolve("  grace ")!!.id)
        assertNull(i.resolve("Hope"))
        val out = i.outgoing("f")
        assertEquals(Target.Note("g"), out[0].target)
        assertEquals(Target.Topic("hope"), out[1].target)
    }

    @Test fun backlinksListEverySourceWithSnippets() {
        val i = index(grace, faith, diary)
        val back = i.backlinks("g")
        assertEquals(setOf("f", "d"), back.map { it.noteId }.toSet())
        val fromFaith = back.first { it.noteId == "f" }
        assertEquals("Needs grace and Hope.", fromFaith.snippet)
        assertEquals("Today I read grace. #virtue #Prayer", back.first { it.noteId == "d" }.snippet)
        assertEquals(listOf("g"), i.backlinks("f").map { it.noteId })
    }

    @Test fun headingAndAliasStillResolve() {
        val i = index(grace, diary)
        assertEquals(Target.Note("g"), i.outgoing("d").single().target)
    }

    @Test fun unresolvedTargetsBecomeTopicsWithMentions() {
        val i = index(grace, faith, diary)
        val t = i.topics.single()
        assertEquals("hope", t.key); assertEquals("Hope", t.name)
        assertEquals(2, t.mentions.size)
        assertEquals(1, t.noteCount)
        assertEquals(t, i.topic("HOPE"))
    }

    @Test fun creatingTheNoteTurnsTheTopicIntoALink() {
        val i = index(grace, faith, note("h", "Hope", "x"))
        assertTrue(i.topics.isEmpty())
        assertEquals(1, i.backlinks("h").map { it.noteId }.distinct().size)
    }

    @Test fun topicsSortByNumberOfNotesThenName() {
        val i = index(
            note("1", "A", "[[zeta]] [[beta]]"), note("2", "B", "[[zeta]]"), note("3", "C", "[[alpha]]"),
        )
        assertEquals(listOf("zeta", "alpha", "beta"), i.topics.map { it.key })
    }

    @Test fun selfLinksAreIgnored() {
        val i = index(note("a", "Loop", "[[Loop]] again"))
        assertTrue(i.backlinks("a").isEmpty()); assertTrue(i.outgoing("a").isEmpty()); assertTrue(i.topics.isEmpty())
    }

    @Test fun duplicateTitlesResolveToTheMostRecent() {
        val i = index(note("old", "Same", "a", updated = 1), note("new", "Same", "b", updated = 5), note("x", "X", "[[same]]"))
        assertEquals("new", i.resolve("same")!!.id)
        assertEquals(listOf("x"), i.backlinks("new").map { it.noteId })
        assertTrue(i.backlinks("old").isEmpty())
    }

    @Test fun blankTitlesAreNeverTargets() {
        val i = index(note("a", "  ", "x"), note("b", "B", "[[ ]] [[x]]"))
        assertNull(i.resolve(""))
        assertEquals(listOf("x"), i.topics.map { it.key })
    }

    @Test fun tagsMergeStoredAndInlineCaseInsensitively() {
        val i = index(grace, faith, diary)
        assertEquals(listOf("virtue", "theme/grace", "Prayer"), i.tags.map { it.name }.sortedBy { listOf("virtue", "theme/grace", "Prayer").indexOf(it) })
        val virtue = i.tags.first { it.key == "virtue" }
        assertEquals(setOf("f", "d"), virtue.noteIds.toSet()); assertEquals(2, virtue.count)
        assertEquals(listOf("virtue", "Prayer"), i.tagsOf("d").let { l -> l })
        assertEquals("virtue", i.tags.first().key) // most used first
    }

    @Test fun storedAndInlineDuplicatesCountOnce() {
        val i = index(note("a", "A", "#Faith here", tags = listOf("faith")))
        assertEquals(1, i.tags.single().count)
        assertEquals(listOf("faith"), i.tagsOf("a"))
    }

    @Test fun nestedTagsAreFoundUnderTheirParent() {
        val i = index(grace, note("x", "X", "#theme/hope"), note("y", "Y", "#themes"))
        assertEquals(setOf("g", "x"), i.notesWithTag("theme").map { it.id }.toSet())
        assertEquals(listOf("g"), i.notesWithTag("#theme/grace").map { it.id })
        assertEquals(listOf("y"), i.notesWithTag("themes").map { it.id })
    }

    @Test fun verseLinksAreIndexedByVerse() {
        val i = index(grace, note("r", "Rom", "[[John 3:16]] and [[John 3:17]] and [[Romans 8:28-30]] and [[John 3#16]]"))
        assertEquals(setOf("g", "r"), i.notesForVerse(BibleRef(43, 3, 16)).map { it.id }.toSet())
        assertEquals(listOf("r"), i.notesForVerse(BibleRef(43, 3, 17)).map { it.id })
        assertEquals(listOf("r"), i.notesForVerse(BibleRef(45, 8, 28)).map { it.id })
        assertEquals(setOf("g", "r"), i.notesForBook(43).map { it.id }.toSet())
        assertEquals(listOf(43, 45), i.booksOf("r"))
        assertTrue(i.notesForVerse(BibleRef(1, 1, 1)).isEmpty())
    }

    @Test fun verseLinksAreNeitherTopicsNorBacklinks() {
        val i = index(grace)
        assertEquals(listOf("faith"), i.topics.map { it.key }) // [[John 3:16]] is not among them
        assertTrue(i.backlinks("g").isEmpty())
    }

    @Test fun linksInCodeAndFencesAreNotIndexed() {
        val i = index(note("a", "A", "`[[x]]`\n```\n[[y]] #z\n```"))
        assertTrue(i.topics.isEmpty()); assertTrue(i.tags.isEmpty())
    }

    @Test fun suggestionsListTitlesAndTopicsPrefixFirst() {
        val i = index(grace, faith, diary, note("p", "Gracious hosts", "x"))
        val s = i.suggest("gra")
        assertEquals(listOf("Grace", "Gracious hosts"), s.map { it.text })
        assertTrue(s.all { it.kind == SuggestionKind.NOTE })
        assertEquals(SuggestionKind.TOPIC, i.suggest("hop").single().kind)
        assertEquals(listOf("Gracious hosts"), i.suggest("hosts").map { it.text })
        assertTrue(i.suggest("").size <= 8)
        assertTrue(i.suggest("zzz").isEmpty())
    }

    @Test fun tagSuggestionsMostUsedFirst() {
        val i = index(grace, faith, diary)
        assertEquals("virtue", i.suggestTags("").first())
        assertEquals(listOf("theme/grace"), i.suggestTags("grace"))
        assertEquals(listOf("Prayer"), i.suggestTags("#pra"))
    }

    @Test fun unlinkedMentionsFindPlainTitlesOnly() {
        val i = index(
            grace,
            note("m", "Mention", "We spoke about grace at length.", updated = 4),
            note("l", "Linked", "[[Grace]] is here and grace again.", updated = 5),
            note("c", "Code", "`grace` only", updated = 6),
        )
        val found = i.unlinkedMentions("g")
        assertEquals(listOf("m"), found.map { it.first.id })
        val (n, m) = found.single()
        assertEquals("grace", n.body.substring(m.start, m.end))
    }

    @Test fun shortTitlesHaveNoUnlinkedMentions() {
        assertTrue(index(note("a", "Go", "x"), note("b", "B", "go go")).unlinkedMentions("a").isEmpty())
    }

    @Test fun notesLinkingToATitleForRename() {
        val i = index(grace, faith, diary)
        assertEquals(setOf("f", "d"), i.notesLinkingTo("grace", exceptId = "g").map { it.id }.toSet())
        assertEquals(listOf("f"), i.notesLinkingTo("Hope").map { it.id })
        assertTrue(i.notesLinkingTo("").isEmpty())
    }

    @Test fun recentlyLinkedNeedsNoteOrTopicLinks() {
        val i = index(grace, faith, diary, note("v", "V", "[[John 3:16]]", updated = 9), note("z", "Z", "plain", updated = 10))
        assertEquals(listOf("d", "f", "g"), i.recentlyLinked().map { it.id })
    }

    @Test fun emptyIndex() {
        assertTrue(WikiIndex.EMPTY.notes.isEmpty()); assertTrue(WikiIndex.EMPTY.topics.isEmpty())
        assertTrue(WikiIndex.EMPTY.suggest("a").isEmpty())
    }

    @Test fun buildsHundredsOfNotesQuickly() {
        val notes = (0 until 600).map { note("n$it", "Note $it", "links [[Note ${(it + 1) % 600}]] [[topic ${it % 40}]] #tag${it % 15} and [[John 3:16]]", updated = it.toLong()) }
        val t = System.nanoTime()
        val i = WikiIndex.build(notes, parser)
        assertEquals(40, i.topics.size); assertEquals(15, i.tags.size)
        assertTrue("took ${(System.nanoTime() - t) / 1_000_000} ms", (System.nanoTime() - t) < 5_000_000_000L)
    }
}
