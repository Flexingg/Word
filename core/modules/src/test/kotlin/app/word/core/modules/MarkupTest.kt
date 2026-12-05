package app.word.core.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MarkupTest {
    private fun osis(s: String) = MarkupConverter(MarkupConverter.Format.OSIS).convert(s)
    private fun plain(s: String) = StyledText.plain(s)

    @Test fun builderCollapsesWhitespaceAndDropsEmptyBlocks() {
        val b = MarkupBuilder()
        b.block(); b.block()
        b.text("  In the \n beginning  ")
        b.block()
        b.text("  second ")
        assertEquals("In the beginning\nsecond", b.build())
    }

    @Test fun builderStripsMarkersFromSources() {
        val b = MarkupBuilder()
        b.text("a${Mk.BOLD}b")
        assertEquals("ab", b.build())
    }

    @Test fun stylesCoverOnlyTheirText() {
        val b = MarkupBuilder()
        b.text("Thus ")
        b.style(Mk.ITALIC) { b.text("said") }
        b.text(" he")
        b.style(Mk.BOLD) { }
        val blocks = StyledText.blocks(b.build())
        assertEquals(1, blocks.size)
        assertEquals("Thus said he", blocks[0].text)
        assertEquals(listOf(StyleSpan(5, 9, Style.ITALIC)), blocks[0].spans)
    }

    @Test fun headingsAndPoetryKeepTheirKind() {
        val b = MarkupBuilder()
        b.block(BlockKind.HEADING); b.text("The Creation")
        b.block(); b.text("In the beginning")
        b.block(BlockKind.POETRY); b.text("line one")
        val kinds = StyledText.blocks(b.build()).map { it.kind }
        assertEquals(listOf(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.POETRY), kinds)
    }

    @Test fun osisNotesAreSkippedAndStylesKept() {
        val out = osis("""In the <w lemma="strong:H7225">beginning</w> <transChange type="added">God</transChange> created<note type="study">a note <hi type="bold">inside</hi></note> it.""")
        assertEquals("In the beginning God created it.", plain(out))
        assertEquals(listOf(Style.ITALIC), StyledText.blocks(out)[0].spans.map { it.style })
    }

    @Test fun osisParagraphsAndTitles() {
        val out = osis("<title>Heading</title><p>First para.</p><p>Second &amp; last.</p>")
        val blocks = StyledText.blocks(out)
        assertEquals(listOf("Heading", "First para.", "Second & last."), blocks.map { it.text })
        assertEquals(BlockKind.HEADING, blocks[0].kind)
    }

    @Test fun osisMilestoneDivsDoNotBreak() {
        val out = osis("""<div type="x-milestone" subType="x-preverse" sID="pv1"/>Hello <div type="x-p" sID="p1"/>world""")
        assertEquals(listOf("Hello", "world"), StyledText.blocks(out).map { it.text })
    }

    @Test fun osisPoetryLines() {
        val blocks = StyledText.blocks(osis("<lg><l>The LORD is my shepherd;</l><l>I shall not want.</l></lg>"))
        assertEquals(listOf(BlockKind.POETRY, BlockKind.POETRY), blocks.map { it.kind })
    }

    @Test fun thmlAndEntities() {
        val out = MarkupConverter(MarkupConverter.Format.THML).convert("<p>Faith&mdash;<i>sola</i> <scripRef passage=\"Rom 3:28\">Rom 3:28</scripRef>.<note>skip</note></p>")
        assertEquals("Faith—sola Rom 3:28.", plain(out))
    }

    @Test fun gbfTagsAndFootnotes() {
        val out = MarkupConverter(MarkupConverter.Format.GBF).convert("<TS>Title<Ts>In <FI>the<Fi> beginning<RF>a footnote<Rf> God<WH7225>.<CM>New para")
        val blocks = StyledText.blocks(out)
        assertEquals(listOf("Title", "In the beginning God.", "New para"), blocks.map { it.text })
        assertEquals(BlockKind.HEADING, blocks[0].kind)
    }

    @Test fun stripsUnknownTagsAndKeepsStrayAngleBrackets() {
        assertEquals("a < b and c", plain(osis("a &lt; b <foo bar=\"x>y\">and</foo> c")))
        assertFalse(osis("2 < 3").contains("<foo"))
    }
}
