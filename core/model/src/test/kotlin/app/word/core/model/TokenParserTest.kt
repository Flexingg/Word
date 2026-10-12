package app.word.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenParserTest {

    @Test fun parsesAllElementKinds() {
        val tokens = TokenParser.parse("""["A ",["For","G1063"],[" man",null,1],[" His","G3588",1],[2],["x","H1"],[17]]""")
        assertEquals(
            listOf(
                Token.Text("A "),
                Token.Text("For", "G1063"),
                Token.Text(" man", null, true),
                Token.Text(" His", "G3588", true),
                Token.Break(2),
                Token.Text("x", "H1"),
                Token.Break(17),
            ),
            tokens,
        )
    }

    @Test fun plainTextCountsBreakAsSpace() {
        val t = TokenParser.parse("""[["The LORD","H3068"],[" is my shepherd;","H7462"],[2],["I shall not","H3808"]]""")
        assertEquals("The LORD is my shepherd; I shall not", TokenParser.plainText(t))
    }

    @Test fun emptyAndInvalid() {
        assertEquals(emptyList<Token>(), TokenParser.parse(""))
        assertEquals(emptyList<Token>(), TokenParser.parse("{}"))
        assertEquals(emptyList<Token>(), TokenParser.parse("[]"))
    }

    @Test fun rangesOfTrimsLeadingSpace() {
        val t = TokenParser.parse("""[["For","G1"],[" God","G2"],[" so loved","G25"],[2],["love","G25"]]""")
        val text = TokenParser.plainText(t)
        assertEquals("For God so loved love", text)
        val r = TokenParser.rangesOf(t, "G25")
        assertEquals(listOf("so loved", "love"), r.map { text.substring(it) })
    }

    @Test fun unicodeAndQuotes() {
        val t = TokenParser.parse("""[["“He said,”","G3004"]]""")
        assertEquals(listOf<Token>(Token.Text("“He said,”", "G3004")), t)
    }

}

class ReferenceFormatterTest {
    @Test fun formats() {
        assertEquals("John 3:16", ReferenceFormatter.format("John", 3, 16))
        assertEquals("John 3:16-18", ReferenceFormatter.format("John", 3, 16, 18))
        assertEquals("John 3", ReferenceFormatter.format("John", 3))
    }

    @Test fun collapsesSelection() {
        val ids = listOf(16, 17, 18, 20, 22, 23).map { VerseId.of(43, 3, it) } + VerseId.of(45, 8, 28)
        assertEquals(
            "John 3:16-18, 20, 22-23; Romans 8:28",
            ReferenceFormatter.formatSelection(ids) { if (it == 43) "John" else "Romans" },
        )
    }

    @Test fun strongsCodes() {
        assertEquals("G26", StrongsCode.parse("g26"))
        assertEquals("H2617", StrongsCode.parse(" H2617 "))
        assertEquals("H1a", StrongsCode.parse("h0001a"))
        assertEquals(null, StrongsCode.parse("gold"))
        assertEquals(null, StrongsCode.parse("26"))
    }
}
