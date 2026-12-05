package app.word.core.markdown

import app.word.core.markdown.WikiTest.parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WikiSyntaxTest {
    private fun links(s: String) = WikiSyntax.links(s, parser)
    private fun tags(s: String) = WikiSyntax.tags(s).map { it.name }

    // ----- links -------------------------------------------------------------------------------------------

    @Test fun plainNoteLink() {
        val l = links("See [[Grace]] today").single()
        assertEquals("Grace", l.page)
        assertNull(l.heading); assertNull(l.alias); assertNull(l.ref)
        assertEquals(4, l.start); assertEquals(13, l.end)
        assertFalse(l.isVerse)
    }

    @Test fun aliasAndHeading() {
        val a = links("[[Grace|amazing]]").single()
        assertEquals("Grace", a.page); assertEquals("amazing", a.alias); assertEquals("amazing", a.label)
        val h = links("[[Grace#Definition]]").single()
        assertEquals("Grace", h.page); assertEquals("Definition", h.heading); assertEquals("Grace#Definition", h.target)
        val both = links("[[Grace#Definition|what it is]]").single()
        assertEquals("Grace", both.page); assertEquals("Definition", both.heading); assertEquals("what it is", both.alias)
    }

    @Test fun whitespaceIsTrimmed() {
        assertEquals("Grace", links("[[  Grace  ]]").single().page)
    }

    @Test fun verseLinksInEveryWrittenForm() {
        for (t in listOf("John 3:16", "Romans 8:28-30", "John 11#35", "John 3", "Jn 3:16", "Psalm 23", "John 3:16|the gospel in a verse")) {
            val l = links("[[$t]]").single()
            assertTrue("$t should be a verse link", l.isVerse)
        }
        val r = links("[[Romans 8:28-30]]").single().ref!!
        assertEquals(45, r.book); assertEquals(8, r.chapter); assertEquals(28, r.verseStart); assertEquals(30, r.verseEnd)
        assertEquals(35, links("[[John 11#35]]").single().ref!!.verseStart)
    }

    @Test fun whatRefTextWritesIsAVerseLink() {
        val written = RefText.wikilink(43011035, 43011037) { WikiTest.bookNames[it] ?: "?" }
        val found = links(written)
        assertEquals(2, found.size)
        assertTrue(found.all { it.isVerse })
        assertEquals(35, found[0].ref!!.verseStart)
        assertEquals(37, found[1].ref!!.verseStart)
        assertTrue(links(RefText.single(app.word.core.model.VerseId(43011000)) { "John" }).single().isVerse)
    }

    @Test fun aValueThatMerelyStartsLikeABookIsATopic() {
        assertFalse(links("[[John]]").single().isVerse) // no chapter: not a verse
        assertFalse(links("[[Grace 3]]").single().isVerse)
        assertFalse(links("[[John 3:16 commentary]]").single().isVerse)
        assertFalse(links("[[Week 12]]").single().isVerse)
    }

    @Test fun withoutAParserEverythingIsANoteLink() {
        assertFalse(WikiSyntax.links("[[John 3:16]]", null).single().isVerse)
    }

    @Test fun linksInsideCodeAreIgnored() {
        assertTrue(links("use `[[Not a link]]` here").isEmpty())
        assertTrue(links("```\n[[Not a link]]\n```").isEmpty())
        assertEquals("Real", links("`code` and [[Real]]").single().page)
    }

    @Test fun linksInHeadingsAndListsCount() {
        assertEquals("Topic", links("## About [[Topic]]").single().page)
        assertEquals("Topic", links("- [ ] do [[Topic]]").single().page)
    }

    @Test fun selfHeadingLinkIsNotAPage() {
        assertTrue(links("[[#Intro]]").isEmpty())
    }

    @Test fun offsetsAreAbsoluteAcrossLines() {
        val text = "one\ntwo [[B]]\n```\n[[x]]\n```\n[[C]]"
        val ls = links(text)
        assertEquals(listOf("B", "C"), ls.map { it.page })
        for (l in ls) assertEquals("[[${l.page}]]", text.substring(l.start, l.end))
    }

    // ----- tags --------------------------------------------------------------------------------------------

    @Test fun simpleAndNestedTags() {
        assertEquals(listOf("grace"), tags("Thinking about #grace today"))
        assertEquals(listOf("theme/grace"), tags("#theme/grace at start"))
        assertEquals(listOf("a", "b_c", "d-e"), tags("#a #b_c #d-e"))
    }

    @Test fun tagOffsetsCoverTheHash() {
        val t = WikiSyntax.tags("x #grace.").single()
        assertEquals("#grace", "x #grace.".substring(t.start, t.end))
    }

    @Test fun trailingPunctuationIsNotPartOfTheTag() {
        assertEquals(listOf("grace", "faith"), tags("#grace, then #faith."))
        assertEquals(listOf("grace"), tags("(#grace)"))
        assertEquals(listOf("grace"), tags("#grace-"))
    }

    @Test fun headingsAreNotTags() {
        assertTrue(tags("# Title").isEmpty())
        assertTrue(tags("## Title with #word").isEmpty())
        assertTrue(tags("###### Deep").isEmpty())
    }

    @Test fun hashWithoutSpaceAtLineStartIsATag() {
        assertEquals(listOf("grace"), tags("#grace"))
    }

    @Test fun notInsideCode() {
        assertTrue(tags("run `echo #nope` now").isEmpty())
        assertTrue(tags("```\n#nope\n```").isEmpty())
        assertEquals(listOf("yes"), tags("`x` #yes"))
    }

    @Test fun notInsideUrlsOrWords() {
        assertTrue(tags("see https://example.com/page#section ok").isEmpty())
        assertTrue(tags("[link](https://example.com/#frag)").isEmpty())
        assertTrue(tags("www.example.com/#frag").isEmpty())
        assertTrue(tags("a#b").isEmpty())
        assertTrue(tags("John 3#16").isEmpty())
        assertTrue(tags("&#39;").isEmpty())
    }

    @Test fun notInsideWikilinks() {
        assertTrue(tags("[[Note#Heading]]").isEmpty())
        assertEquals(listOf("t"), tags("[[Note#Heading]] #t"))
    }

    @Test fun numbersAloneAreNotTags() {
        assertTrue(tags("issue #123 and #2024").isEmpty())
        assertEquals(listOf("1st"), tags("#1st"))
    }

    @Test fun degenerateNestedTagsAreRejected() {
        assertTrue(tags("#/a").isEmpty())
        assertTrue(tags("#a//b").isEmpty())
        assertTrue(tags("# ").isEmpty())
        assertTrue(tags("#").isEmpty())
    }

    @Test fun unicodeTags() {
        assertEquals(listOf("gracia", "éthique"), tags("#gracia #éthique"))
    }

    @Test fun tagNamesDeduplicateCaseInsensitively() {
        assertEquals(listOf("Grace"), WikiSyntax.tagNames("#Grace #grace #GRACE"))
    }

    @Test fun tagRangesInARenderedRun() {
        assertEquals(listOf("grace"), WikiSyntax.tagRanges("pray #grace now").map { it.name })
        assertTrue(WikiSyntax.tagRanges("see https://a.b/#c").isEmpty())
    }

    // ----- editor helpers ----------------------------------------------------------------------------------

    @Test fun openLink() {
        val text = "see [[Gra"
        val o = WikiSyntax.openLinkAt(text, text.length)!!
        assertEquals(4, o.start); assertEquals("Gra", o.query); assertEquals(text.length, o.end)
        assertEquals("", WikiSyntax.openLinkAt("[[", 2)!!.query)
    }

    @Test fun openLinkSwallowsClosingBrackets() {
        val text = "a [[Gra]] b"
        val o = WikiSyntax.openLinkAt(text, 7)!!
        assertEquals("Gra", o.query)
        assertEquals(9, o.end)
        val r = WikiSyntax.replace(text, o.start, o.end, "[[Grace]]")
        assertEquals("a [[Grace]] b", r.text); assertEquals(11, r.end)
    }

    @Test fun openLinkNotWhenClosedAliasedOrOnAnotherLine() {
        assertNull(WikiSyntax.openLinkAt("[[Done]] after", 14))
        assertNull(WikiSyntax.openLinkAt("[[Grace|al", 10))
        assertNull(WikiSyntax.openLinkAt("[[Grace\nnext", 12))
        assertNull(WikiSyntax.openLinkAt("no brackets", 5))
    }

    @Test fun openTag() {
        val text = "word #gr"
        val o = WikiSyntax.openTagAt(text, text.length)!!
        assertEquals(5, o.start); assertEquals("gr", o.query)
        assertEquals("", WikiSyntax.openTagAt("word #", 6)!!.query)
        assertEquals("a", WikiSyntax.openTagAt("#a", 2)!!.query)
    }

    @Test fun openTagNotInHeadingsCodeUrlsOrWords() {
        assertNull(WikiSyntax.openTagAt("# ", 2))
        assertNull(WikiSyntax.openTagAt("#", 1))
        assertNull(WikiSyntax.openTagAt("## Head #ta", 11))
        assertNull(WikiSyntax.openTagAt("`code #ta", 9))
        assertNull(WikiSyntax.openTagAt("a#b", 3))
        assertNull(WikiSyntax.openTagAt("[[Note#Hea", 10))
        assertNull(WikiSyntax.openTagAt("#done and", 9))
    }

    // ----- snippets, rewriting, plain mentions ---------------------------------------------------------------

    @Test fun snippetStripsBracketsAndMarkers() {
        val text = "intro\n- met with [[Grace|her]] at church\nend"
        val l = links(text).single()
        assertEquals("met with her at church", WikiSyntax.snippet(text, l.start, l.end))
    }

    @Test fun snippetIsCutAroundLongLines() {
        val text = "a".repeat(200) + " [[Grace]] " + "b".repeat(200)
        val l = links(text).single()
        val s = WikiSyntax.snippet(text, l.start, l.end)
        assertTrue(s.startsWith("…")); assertTrue(s.endsWith("…")); assertTrue(s.contains("Grace")); assertFalse(s.contains("["))
        assertTrue(s.length < 200)
    }

    @Test fun renameKeepsAliasesAndHeadings() {
        val text = "[[Old]] and [[old|shown]] and [[Old#Part]] and [[Other]] and [[Old#Part|x]] and `[[Old]]`"
        val r = WikiSyntax.renameLinks(text, "Old", "New Title", parser)
        assertEquals(4, r.count)
        assertEquals("[[New Title]] and [[New Title|shown]] and [[New Title#Part]] and [[Other]] and [[New Title#Part|x]] and `[[Old]]`", r.text)
    }

    @Test fun renameLeavesVerseLinksAndNoMatchesAlone() {
        assertEquals(0, WikiSyntax.renameLinks("[[John 3:16]]", "John 3:16", "x", parser).count)
        val none = WikiSyntax.renameLinks("[[Other]]", "Old", "New", parser)
        assertEquals(0, none.count); assertEquals("[[Other]]", none.text)
    }

    @Test fun plainMentionIsWholeWordCaseInsensitive() {
        val text = "We talked about grace yesterday."
        val m = WikiSyntax.findPlainMention(text, "Grace", parser)!!
        assertEquals("grace", text.substring(m.start, m.end))
        assertEquals("We talked about [[Grace|grace]] yesterday.", WikiSyntax.linkMention(text, m, "Grace"))
    }

    @Test fun exactCaseMentionLinksWithoutAlias() {
        val text = "About Grace."
        val m = WikiSyntax.findPlainMention(text, "Grace")!!
        assertEquals("About [[Grace]].", WikiSyntax.linkMention(text, m, "Grace"))
    }

    @Test fun plainMentionIgnoresWordPartsLinksCodeUrlsAndTags() {
        for (t in listOf("graceful", "disgrace", "[[Grace]]", "`Grace`", "https://x.com/Grace", "#Grace", "[x](http://a/Grace)", "[[Grace|Grace]]")) {
            assertNull("$t should not count", WikiSyntax.findPlainMention(t, "Grace"))
        }
        assertNull(WikiSyntax.findPlainMention("```\nGrace\n```", "Grace"))
        assertNull(WikiSyntax.findPlainMention("an of it", "of"))
        assertNotNull(WikiSyntax.findPlainMention("[[Other]] and Grace", "Grace"))
    }

    // ----- live markdown styling -------------------------------------------------------------------------------

    private fun styled(md: String, style: LiveMarkdown.Style, exists: (String) -> Boolean): List<String> {
        val a = LiveMarkdown.analyze(md, parser, exists)
        val p = LiveMarkdown.Projection(md, a.edits)
        return a.runs.filter { it.style == style }.map { p.text.substring(p.toTransformed(it.start), p.toTransformed(it.end)) }.filter { it.isNotEmpty() }
    }

    @Test fun liveMarkdownStylesTopicsAndTags() {
        val exists = { p: String -> p == "Grace" }
        assertEquals(listOf("Faith"), styled("[[Grace]] and [[Faith]]", LiveMarkdown.Style.Topic, exists))
        assertEquals(listOf("shown"), styled("[[Faith|shown]]", LiveMarkdown.Style.Topic, exists))
        assertTrue(styled("[[John 3:16]]", LiveMarkdown.Style.Topic, exists).isEmpty())
        assertEquals(listOf("#grace"), styled("x #grace y", LiveMarkdown.Style.Tag, exists))
        assertTrue(styled("# Heading #grace", LiveMarkdown.Style.Tag, exists).isEmpty())
        assertTrue(styled("`#grace`", LiveMarkdown.Style.Tag, exists).isEmpty())
    }

    @Test fun liveMarkdownIsUnchangedWithoutTheWikiHook() {
        assertTrue(styled("#grace [[Faith]]", LiveMarkdown.Style.Tag, { true }).isNotEmpty())
        val a = LiveMarkdown.analyze("#grace [[Faith]]", parser)
        assertTrue(a.runs.none { it.style == LiveMarkdown.Style.Tag || it.style == LiveMarkdown.Style.Topic })
    }
}
