package app.word.core.modules

import app.word.core.modules.markdown.MarkdownImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MarkdownTest {
    @get:Rule val tmp = TemporaryFolder()

    private val creed = """
# The Apostles' Creed

Lead-in text with **bold** and *italic* words and a [link](http://example.com).

## Article 1

I believe in God, the Father almighty,
creator of heaven and earth.

- first point
- second point

## Article 2

> I believe in Jesus Christ

```
# not a heading
```
""".trimStart()

    private fun import(name: String, text: String): CollectingSink {
        val f = tmp.newFile(name).also { it.writeText(text) }
        val sink = CollectingSink()
        val source = ImportSource(f, name)
        assertTrue(MarkdownImporter().accepts(source))
        MarkdownImporter().import(source, sink, Progress.NONE)
        return sink
    }

    @Test fun headingsMakeTheTableOfContents() {
        val sink = import("apostles_creed.md", creed)
        assertEquals(ModuleType.BOOK, sink.meta!!.type)
        assertEquals("The Apostles' Creed", sink.meta!!.name)
        assertEquals(listOf(1 to "The Apostles' Creed", 2 to "Article 1", 2 to "Article 2"), sink.sections.map { it.level to it.title })
    }

    @Test fun bodyKeepsParagraphsListsAndInlineStyles() {
        val sink = import("apostles_creed.md", creed)
        val lead = StyledText.blocks(sink.sections[0].text)
        assertEquals("Lead-in text with bold and italic words and a link.", lead[0].text)
        assertEquals(setOf(Style.BOLD, Style.ITALIC), lead[0].spans.map { it.style }.toSet())
        val a1 = StyledText.blocks(sink.sections[1].text).map { it.text }
        assertEquals(listOf("I believe in God, the Father almighty, creator of heaven and earth.", "• first point", "• second point"), a1)
        val a2 = sink.sections[2].text
        assertTrue(StyledText.plain(a2).contains("# not a heading"))
    }

    @Test fun plainTextWithoutHeadingsIsOneSection() {
        val sink = import("Nicene.txt", "We believe in one God.\n\nMaker of heaven and earth.")
        assertEquals(1, sink.sections.size)
        assertEquals("Nicene", sink.sections[0].title)
        assertEquals(2, StyledText.blocks(sink.sections[0].text).size)
    }

    @Test fun plainTextChapterHeadingsSplitIntoSectionsWithHash() {
        val txt = """
CHAPTER I: On Prayer

Prayer lifts the heart (Psalm 23).

Chapter 2: Humility

See John 3:16 and Rom. 8:28.

III

Third part text.
""".trimStart()
        val sink = import("Treatise.txt", txt)
        assertEquals(listOf("CHAPTER I: On Prayer", "Chapter 2: Humility", "III"), sink.sections.map { it.title })
        assertEquals("txt", sink.meta!!.format)
        assertEquals(64, sink.meta!!.contentHash.length)
    }
}
