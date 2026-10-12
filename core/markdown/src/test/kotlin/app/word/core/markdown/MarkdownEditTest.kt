package app.word.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownEditTest {
    private fun s(t: String, a: Int, b: Int = a) = EditState(t, a, b)

    @Test fun boldWrapsSelectionAndUnwraps() {
        val w = MarkdownEdit.bold(s("hello world", 6, 11))
        assertEquals(EditState("hello **world**", 8, 13), w)
        assertEquals(EditState("hello world", 6, 11), MarkdownEdit.bold(w))
    }

    @Test fun boldWithEmptySelectionPlacesCursorBetween() {
        assertEquals(EditState("a ****", 4, 4), MarkdownEdit.bold(s("a ", 2)))
    }

    @Test fun italicOnBoldTextStacksMarkers() {
        val r = MarkdownEdit.italic(s("**x**", 2, 3))
        assertEquals("***x***", r.text)
    }

    @Test fun headingCycles() {
        val h1 = MarkdownEdit.heading(s("Title", 2))
        assertEquals("## Title", h1.text)
        val h2 = MarkdownEdit.heading(h1)
        assertEquals("### Title", h2.text)
        assertEquals("Title", MarkdownEdit.heading(h2).text)
    }

    @Test fun bulletAcrossLinesTogglesOffAgain() {
        val on = MarkdownEdit.bullet(s("a\nb\nc", 0, 5))
        assertEquals("- a\n- b\n- c", on.text)
        assertEquals("a\nb\nc", MarkdownEdit.bullet(on).text)
    }

    @Test fun numberedAndChecklistAndQuote() {
        assertEquals("1. a\n2. b", MarkdownEdit.numbered(s("a\nb", 0, 3)).text)
        assertEquals("- [ ] a", MarkdownEdit.checklist(s("a", 1)).text)
        assertEquals("> a", MarkdownEdit.quote(s("a", 0)).text)
        // switching list type replaces the old prefix
        assertEquals("1. a", MarkdownEdit.numbered(s("- a", 3)).text)
        assertEquals("- a", MarkdownEdit.bullet(s("- [ ] a", 7)).text)
    }

    @Test fun onlyTouchedLineChanges() {
        val r = MarkdownEdit.bullet(s("one\ntwo\nthree", 5))
        assertEquals("one\n- two\nthree", r.text)
    }

    @Test fun insertReplacesSelection() {
        assertEquals(EditState("see [[John 3#16]] now", 17, 17), MarkdownEdit.insert(s("see XX now", 4, 6), "[[John 3#16]]"))
    }
}
