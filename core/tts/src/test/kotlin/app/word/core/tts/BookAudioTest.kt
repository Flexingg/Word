package app.word.core.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookAudioTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun textChunkerSplitsLongParagraphsOnSentenceBoundaries() {
        val text = "First sentence here. Second sentence is a bit longer! Third sentence? Fourth sentence ends it."
        val chunks = TextChunker.splitSentences(text, maxChars = 48)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 48 })
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test fun chapterAudioEntryMapsTimestampsToParagraphs() {
        val entry = ChapterAudioEntry(
            sectionIdx = 0,
            title = "Chapter 1",
            fileName = "sec_0000.m4a",
            durationMs = 10_000L,
            paragraphs = listOf(
                ParagraphTiming(1, 0L, 3_000L),
                ParagraphTiming(2, 3_350L, 7_000L),
                ParagraphTiming(3, 7_350L, 10_000L),
            ),
        )
        assertEquals(1, entry.blockAt(0L))
        assertEquals(1, entry.blockAt(2_999L))
        assertEquals(2, entry.blockAt(3_500L))
        assertEquals(3, entry.blockAt(9_999L))
        assertEquals(3, entry.blockAt(15_000L))
        assertEquals(3_350L, entry.startMsForBlock(2))
        assertEquals(0L, entry.startMsForBlock(99))
    }

    @Test fun wavWriterProducesValidRiffHeader() {
        val out = File(tmp.root, "sample.wav")
        val samples = FloatArray(100) { i -> if (i % 2 == 0) 0.5f else -0.5f }
        AudioEncoder.writeWav(samples, 24_000, out)
        val bytes = out.readBytes()
        assertEquals(44 + 200, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
    }

    @Test fun mp3ConcatStripsIntermediateId3v2Headers() {
        val p1 = File(tmp.root, "p1.mp3")
        val p2 = File(tmp.root, "p2.mp3")
        val out = File(tmp.root, "all.mp3")
        // Valid 10-byte ID3v2 header claiming 4 bytes of tag body, followed by 3 bytes of audio
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 4, 1, 2, 3, 4)
        p1.writeBytes(id3 + byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x10))
        p2.writeBytes(id3 + byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x20))
        AudioEncoder.concatMp3Files(listOf(p1, p2), out)
        val merged = out.readBytes()
        // p1 keeps its ID3 + 3 bytes (17), p2 strips its 14-byte ID3 and keeps 3 bytes -> 20 bytes
        assertEquals(20, merged.size)
        assertEquals(0x20.toByte(), merged.last())
    }

    @Test fun suggestedFileNameSanitizesTitle() {
        assertEquals("mere-christianity.wordaudio.zip", BookAudioPackager.suggestedFileName("Mere Christianity!"))
    }
}
