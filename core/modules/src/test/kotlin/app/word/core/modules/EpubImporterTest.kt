package app.word.core.modules

import app.word.core.modules.epub.EpubImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun buildEpub(name: String, entries: Map<String, String>): File {
        val file = tmp.newFile(name)
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, body) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `imports EPUB 3 nav TOC with fragment splitting and metadata`() {
        val epub = buildEpub(
            "confessions.epub",
            mapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to """
                    <?xml version="1.0"?>
                    <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                    </container>
                """.trimIndent(),
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Confessions</dc:title>
                        <dc:creator>Augustine</dc:creator>
                        <dc:language>en</dc:language>
                        <dc:description>&lt;p&gt;An autobiographical classic.&lt;/p&gt;</dc:description>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="ch" href="text/part1.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine><itemref idref="ch"/></spine>
                    </package>
                """.trimIndent(),
                "OEBPS/nav.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                    <body><nav epub:type="toc"><ol>
                      <li><a href="text/part1.xhtml#c1">Book I</a></li>
                      <li><a href="text/part1.xhtml#c2">Book II</a></li>
                    </ol></nav></body></html>
                """.trimIndent(),
                "OEBPS/text/part1.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml">
                    <head><title>Ignored</title><script>bad()</script></head>
                    <body>
                      <section id="c1">
                        <h1>Book I</h1>
                        <p>Great art Thou, O Lord&mdash;see John 3:16 and <b>bold</b> words.</p>
                      </section>
                      <section id="c2">
                        <h2>Book II</h2>
                        <blockquote>My heart is restless &ldquo;until&rdquo; Psalm 23.</blockquote>
                      </section>
                    </body></html>
                """.trimIndent(),
            ),
        )

        val sink = CollectingSink()
        EpubImporter().import(ImportSource(epub, "confessions.epub"), sink, Progress.NONE)
        val meta = sink.meta!!
        assertEquals("Confessions", meta.name)
        assertEquals("Augustine", meta.author)
        assertEquals("en", meta.language)
        assertEquals("epub", meta.format)
        assertEquals("An autobiographical classic.", meta.about)
        assertTrue(meta.contentHash.length == 64)
        assertEquals(listOf("Book I", "Book II"), sink.sections.map { it.title })
        assertTrue(StyledText.plain(sink.sections[0].text).contains("Great art Thou, O Lord—see John 3:16 and bold words."))
        assertTrue(StyledText.blocks(sink.sections[1].text).any { it.kind == BlockKind.POETRY })
    }

    @Test
    fun `imports EPUB 2 NCX TOC and rejects DRM`() {
        val epub2 = buildEpub(
            "ncx_book.epub",
            mapOf(
                "META-INF/container.xml" to """<container version="1.0"><rootfiles><rootfile full-path="package.opf"/></rootfiles></container>""",
                "package.opf" to """
                    <package version="2.0">
                      <metadata><dc:title>NCX Sample</dc:title></metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="s1" href="ch1.html" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx"><itemref idref="s1"/></spine>
                    </package>
                """.trimIndent(),
                "toc.ncx" to """
                    <ncx><navMap><navPoint id="n1"><navLabel><text>First Chapter</text></navLabel><content src="ch1.html"/></navPoint></navMap></ncx>
                """.trimIndent(),
                "ch1.html" to """<html><body><p>Faith comes by hearing Rom. 10:17.</p></body></html>""",
            ),
        )
        val sink = CollectingSink()
        EpubImporter().import(ImportSource(epub2, "ncx_book.epub"), sink, Progress.NONE)
        assertEquals(1, sink.sections.size)
        assertEquals("First Chapter", sink.sections[0].title)
        assertEquals("Faith comes by hearing Rom. 10:17.", StyledText.plain(sink.sections[0].text))

        val drm = buildEpub(
            "drm.epub",
            mapOf(
                "META-INF/encryption.xml" to """
                    <encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                      <EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></EncryptedData>
                    </encryption>
                """.trimIndent(),
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""",
            ),
        )
        try {
            EpubImporter().import(ImportSource(drm, "drm.epub"), CollectingSink(), Progress.NONE)
            fail("Expected DRM ImportException")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("DRM"))
        }
    }
}
