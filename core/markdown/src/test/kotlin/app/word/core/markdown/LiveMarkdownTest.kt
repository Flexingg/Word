package app.word.core.markdown

import app.word.core.markdown.LiveMarkdown.Run
import app.word.core.markdown.LiveMarkdown.Style
import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMarkdownTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, Testament.NT, 1, aliases.toList())
    private val parser = ReferenceParser(ReferenceParser.aliasMap(listOf(book(43, "John", "Jn"))))

    /** Text with every marker applied (no line being edited). */
    private fun rendered(md: String): LiveMarkdown.Projection {
        val a = LiveMarkdown.analyze(md, parser)
        return LiveMarkdown.Projection(md, a.edits)
    }

    /** The substring of the rendered text a style covers, e.g. for "a **b** c" and Bold: "b". */
    private fun covered(md: String, style: Style): List<String> {
        val a = LiveMarkdown.analyze(md, parser)
        val p = LiveMarkdown.Projection(md, a.edits)
        return a.runs.filter { it.style == style }
            .map { p.text.substring(p.toTransformed(it.start), p.toTransformed(it.end)) }
            .filter { it.isNotEmpty() }
    }

    @Test fun boldItalicCodeHideTheirMarkers() {
        assertEquals("a b c", rendered("a **b** c").text)
        assertEquals("a b c", rendered("a *b* c").text)
        assertEquals("a b c", rendered("a __b__ c").text)
        assertEquals("a b c", rendered("a `b` c").text)
        assertEquals(listOf("b"), covered("a **b** c", Style.Bold))
        assertEquals(listOf("b"), covered("a *b* c", Style.Italic))
        assertEquals(listOf("b"), covered("a `b` c", Style.Code))
    }

    @Test fun nestedStylesOverlap() {
        assertEquals("x y z", rendered("**x *y* z**").text)
        assertEquals(listOf("x y z"), covered("**x *y* z**", Style.Bold))
        assertEquals(listOf("y"), covered("**x *y* z**", Style.Italic))
    }

    @Test fun unclosedMarkersStayRaw() {
        assertEquals("a **b c", rendered("a **b c").text)
        assertEquals("2 * 3 * 4", rendered("2 * 3 * 4").text)
    }

    @Test fun headingsHideTheirHashes() {
        assertEquals("Title", rendered("## Title").text)
        assertEquals(listOf("Title"), covered("## Title", Style.Heading2))
        assertEquals(listOf("T"), covered("# T", Style.Heading1))
        assertEquals("#nospace", rendered("#nospace").text)
    }

    @Test fun listsGetTheirGlyphs() {
        assertEquals("• one\n  • two", rendered("- one\n  - two").text)
        assertEquals("☐ todo\n☑ done", rendered("- [ ] todo\n- [x] done").text)
        assertEquals(listOf("done"), covered("- [x] done", Style.TaskDone))
        assertEquals("1. first", rendered("1. first").text)
    }

    @Test fun quotesGetABar() {
        assertEquals("▎ quoted *kept*".replace("*kept*", "kept"), rendered("> quoted *kept*").text)
        assertEquals(listOf("quoted kept"), covered("> quoted *kept*", Style.Quote))
    }

    @Test fun rulesBecomeLines() {
        assertEquals("───", rendered("---").text)
    }

    @Test fun linksAndWikilinks() {
        assertEquals("see site now", rendered("see [site](https://x.org) now").text)
        assertEquals(listOf("site"), covered("see [site](https://x.org) now", Style.Link))
        assertEquals("John 3:16", rendered("[[John 3#16]]").text)
        assertEquals(listOf("John 3:16"), covered("[[John 3#16]]", Style.Link))
        assertEquals("the verse", rendered("[[John 3#16|the verse]]").text)
        assertEquals("Some Page", rendered("[[Some Page]]").text)
    }

    @Test fun plainReferencesAreStyled() {
        assertEquals(listOf("John 3:16", "Jn 1:1-3"), covered("see John 3:16 and Jn 1:1-3 now", Style.Ref))
        assertEquals("see John 3:16 now", rendered("see John 3:16 now").text)
    }

    @Test fun fencedCodeIsLeftAlone() {
        val md = "```\n**x** # y\n```\nafter **b**"
        assertEquals("```\n**x** # y\n```\nafter b", rendered(md).text)
        assertEquals(listOf("**x** # y"), covered(md, Style.CodeBlock))
    }

    @Test fun editsAreSortedWithinOneLineAndNeverOverlap() {
        val md = "# **Big** [[John 3#16]]\n- [x] *a* `b` [c](d)\n> q **r** Jn 3:16\n---\n1. n"
        val edits = LiveMarkdown.analyze(md, parser).edits
        assertTrue(edits.isNotEmpty())
        edits.zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.end <= b.start) }
        edits.forEach { e -> assertEquals(md.substring(0, e.start).count { it == '\n' }, e.line) }
        edits.forEach { e -> assertTrue(!md.substring(e.start, e.end).contains('\n')) }
    }

    @Test fun cursorMappingIsMonotonicAndInBounds() {
        val md = "# **Big** [[John 3#16]]\n- [x] *a* `b` [c](d)\n> q **r** Jn 3:16\n---\n1. n"
        val p = rendered(md)
        var prev = -1
        for (o in 0..md.length) {
            val t = p.toTransformed(o)
            assertTrue("o=$o t=$t", t in 0..p.text.length && t >= prev)
            prev = t
        }
        prev = -1
        for (t in 0..p.text.length) {
            val o = p.toOriginal(t)
            assertTrue("t=$t o=$o", o in 0..md.length && o >= prev)
            prev = o
        }
    }

    @Test fun visibleCharactersMapBackToThemselves() {
        val md = "a **bold** and *it* `c`"
        val p = rendered(md)
        p.text.forEachIndexed { t, ch ->
            assertEquals(ch, md[p.toOriginal(t)])
            assertEquals(t, p.toTransformed(p.toOriginal(t)))
        }
    }

    @Test fun editingLineKeepsItsMarkers() {
        val md = "one **two**\nthree **four**"
        val a = LiveMarkdown.analyze(md, parser)
        val p = LiveMarkdown.Projection(md, a.edits.filter { it.line != 1 })
        assertEquals("one two\nthree **four**", p.text)
        // The cursor at the end of line 2 sits at the end of the text either way.
        assertEquals(p.text.length, p.toTransformed(md.length))
        assertEquals(md.length, p.toOriginal(p.text.length))
    }

    @Test fun emptyAndBlankTexts() {
        assertEquals("", rendered("").text)
        assertEquals("\n\n", rendered("\n\n").text)
        assertEquals(emptyList<Run>(), LiveMarkdown.analyze("", parser).runs)
    }
}
