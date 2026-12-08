package app.word.core.model.catechism

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatechismMarkdownTest {
    private val sample = """
        # Westminster Shorter Catechism
        A short description.

        Second paragraph.

        ## 1. What is the chief end of man?
        Man's chief end is to glorify God (1 Cor 10:31), and to enjoy him forever (Ps 73:25–26).

        ## 2. What rule hath God given to direct us how we may glorify and enjoy him?
        The Word of God, which is contained in the Scriptures of the Old and New Testaments (2 Tim 3:16; Eph 2:20),
        is the only rule to direct us how we may glorify and enjoy him (1 John 1:3–4).
    """.trimIndent()

    @Test fun parsesTitleDescriptionAndItems() {
        val p = CatechismMarkdown.parse(sample)
        assertEquals("Westminster Shorter Catechism", p.title)
        assertEquals("A short description.\n\nSecond paragraph.", p.description)
        assertEquals(listOf(1, 2), p.items.map { it.number })
        assertEquals("What is the chief end of man?", p.items[0].question)
        assertTrue(p.items[1].answer.contains("(2 Tim 3:16; Eph 2:20),\nis the only rule"))
        assertEquals(0, p.unnumbered)
    }

    @Test fun missingNumbersAreNumberedInOrder() {
        val p = CatechismMarkdown.parse("# T\n## Who made you?\nGod.\n## 5. Why?\nBecause.\n## And then?\nThis.")
        assertEquals(listOf(1, 5, 6), p.items.map { it.number })
        assertEquals(2, p.unnumbered)
        assertEquals("Who made you?", p.items[0].question)
    }

    @Test fun numberStyles() {
        val p = CatechismMarkdown.parse("## Q3. A?\na\n## 4) B?\nb\n## 5: C?\nc\n## 10 commandments?\nd")
        assertEquals(listOf(3, 4, 5, 6), p.items.map { it.number })
        assertEquals("10 commandments?", p.items[3].question)
    }

    @Test fun unrecognisedFileImportsWhatItCan() {
        val none = CatechismMarkdown.parse("just some text\nwithout headings")
        assertEquals(0, none.items.size)
        assertEquals("", none.title)
        val some = CatechismMarkdown.parse("junk first\n## 1. Q?\nA.")
        assertEquals(1, some.items.size)
    }

    @Test fun deeperHeadingsAndFencesStayInTheAnswer() {
        val p = CatechismMarkdown.parse("# T\n## 1. Q?\n### Note\n```\n## not an item\n```\ntext")
        assertEquals(1, p.items.size)
        assertEquals("### Note\n```\n## not an item\n```\ntext", p.items[0].answer)
    }

    @Test fun crlfAndBom() {
        val p = CatechismMarkdown.parse("﻿# T\r\n## 1. Q?\r\nA.\r\n")
        assertEquals("T", p.title); assertEquals("A.", p.items.single().answer)
    }

    @Test fun exportThenParseRoundTrips() {
        val a = CatechismMarkdown.parse(sample)
        val md = CatechismMarkdown.export(a.title, a.description, a.items)
        val b = CatechismMarkdown.parse(md)
        assertEquals(a, b)
        assertEquals(md, CatechismMarkdown.export(b.title, b.description, b.items))
    }

    @Test fun exportOrdersByNumberAndKeepsGaps() {
        val md = CatechismMarkdown.export("T", "", listOf(CatechismItemDraft(7, "Seven?", "7"), CatechismItemDraft(2, "Two?", "")))
        assertEquals("# T\n\n## 2. Two?\n\n## 7. Seven?\n7\n", md)
        assertEquals(listOf(2, 7), CatechismMarkdown.parse(md).items.map { it.number })
    }

    @Test fun multilineQuestionIsFlattened() {
        val md = CatechismMarkdown.export("T", "", listOf(CatechismItemDraft(1, "Line one\nline two?", "A")))
        assertEquals("Line one line two?", CatechismMarkdown.parse(md).items.single().question)
    }
}
