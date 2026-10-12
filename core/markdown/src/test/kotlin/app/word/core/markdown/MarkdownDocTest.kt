package app.word.core.markdown

import app.word.core.model.BibleRef
import app.word.core.model.Book
import app.word.core.model.ReferenceParser
import app.word.core.model.Testament
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownDocTest {
    private fun book(id: Int, name: String, vararg aliases: String) =
        Book(id, name, name, name, Testament.NT, 1, aliases.toList())
    private val parser = ReferenceParser(ReferenceParser.aliasMap(listOf(book(43, "John", "Jn"), book(46, "1 Corinthians", "1 Cor"))))

    @Test fun blocks() {
        val md = """
            # Title
            Some **bold** and *italic* text.

            - one
            - two
              - nested
            1. first
            2) second
            - [ ] todo
            - [x] done
            > quoted
            > more

            ---
            ```
            code here
            ```
        """.trimIndent()
        val b = MarkdownDoc.parse(md)
        assertTrue(b[0] is MdBlock.Heading && (b[0] as MdBlock.Heading).level == 1)
        val p = b[1] as MdBlock.Paragraph
        assertEquals(listOf(MdSpan.Text("Some "), MdSpan.Text("bold", bold = true), MdSpan.Text(" and "), MdSpan.Text("italic", italic = true), MdSpan.Text(" text.")), p.spans)
        assertEquals(MdBlock.Bullet(0, listOf(MdSpan.Text("one"))), b[2])
        assertEquals(1, (b[4] as MdBlock.Bullet).depth)
        assertEquals(1, (b[5] as MdBlock.Numbered).number)
        assertEquals(2, (b[6] as MdBlock.Numbered).number)
        assertEquals(false, (b[7] as MdBlock.Task).checked)
        assertEquals(true, (b[8] as MdBlock.Task).checked)
        assertEquals(9, (b[8] as MdBlock.Task).line)
        assertEquals(MdBlock.Quote(listOf(MdSpan.Text("quoted more"))), b[9])
        assertEquals(MdBlock.Rule, b[10])
        assertEquals(MdBlock.Code("code here"), b[11])
    }

    @Test fun linksWikilinksAndRefs() {
        val spans = MarkdownDoc.spans("See [[John 3#16]], [site](https://x.org), `c` and Jn 3:16-18 or 1 Cor 13.", parser)
        assertTrue(spans.any { it is MdSpan.Wiki && it.ref == BibleRef(43, 3, 16) })
        assertTrue(spans.contains(MdSpan.Link("site", "https://x.org")))
        assertTrue(spans.contains(MdSpan.Code("c")))
        assertTrue(spans.contains(MdSpan.Ref("Jn 3:16-18", BibleRef(43, 3, 16, 18))))
        assertTrue(spans.contains(MdSpan.Ref("1 Cor 13", BibleRef(46, 13))))
    }

    @Test fun nonScriptureWikilinkHasNoRef() {
        val w = MarkdownDoc.spans("[[My note|label]]", parser).single() as MdSpan.Wiki
        assertEquals(null, w.ref)
        assertEquals("label", w.label)
    }

    @Test fun boldItalicNested() {
        val s = MarkdownDoc.spans("**a *b* c**")
        assertEquals(listOf(MdSpan.Text("a ", bold = true), MdSpan.Text("b", bold = true, italic = true), MdSpan.Text(" c", bold = true)), s)
    }

    @Test fun previewAndToggle() {
        val md = "# H\nbody **x**\n- [ ] a\n- [x] b"
        assertEquals("H  body x  ☐ a  ☑ b", MarkdownDoc.preview(md))
        assertEquals("# H\nbody **x**\n- [x] a\n- [x] b", MarkdownDoc.toggleTask(md, 2))
        assertEquals("# H\nbody **x**\n- [ ] a\n- [ ] b", MarkdownDoc.toggleTask(md, 3))
        assertEquals(md, MarkdownDoc.toggleTask(md, 0))
    }
}
