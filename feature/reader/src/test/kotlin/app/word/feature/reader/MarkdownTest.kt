package app.word.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {
    @Test fun parsesParagraphsBulletsAndLinks() {
        val blocks = Markdown.parse(
            "from [[G25]]; love, i.e., *affection*;\n(feast of) charity.\n\n- brotherly love\n- love feasts",
        )
        assertEquals(3, blocks.size)
        val p = blocks[0] as MdBlock.Paragraph
        assertEquals(
            listOf(
                Inline.Text("from "), Inline.StrongsLink("G25"), Inline.Text("; love, i.e., "),
                Inline.Italic("affection"), Inline.Text("; (feast of) charity."),
            ),
            p.inlines,
        )
        assertEquals(Inline.Text("brotherly love"), (blocks[1] as MdBlock.Bullet).inlines.single())
        assertEquals(MdBlock.Bullet::class, blocks[2]::class)
    }

    @Test fun boldAndUnderscoreItalic() {
        assertEquals(
            listOf(Inline.Bold("hi"), Inline.Text(" "), Inline.Italic("there")),
            Markdown.inline("**hi** _there_"),
        )
    }

    @Test fun snakeCaseAndStarsInWordsAreLiteral() {
        assertEquals(listOf<Inline>(Inline.Text("a_b_c 2*3*4")), Markdown.inline("a_b_c 2*3*4"))
    }
}
