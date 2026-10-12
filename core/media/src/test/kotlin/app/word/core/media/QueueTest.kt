package app.word.core.media

import app.word.core.model.ChapterRef
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueTest {
    // Tiny canon: book 1 has 3 chapters, book 2 has 2, book 3 has 4 (chapters 1-2 have no audio).
    private val counts = listOf(3, 2, 4)
    private val missing = setOf(ChapterRef(3, 1), ChapterRef(3, 2))
    private val q = ChapterQueue(counts) { it !in missing }
    private fun c(b: Int, ch: Int) = ChapterRef(b, ch)

    @Test fun followingCrossesBooks() {
        assertEquals(listOf(c(1, 3), c(2, 1), c(2, 2)), q.following(c(1, 2), 3).map { it.chapter })
    }

    @Test fun followingSkipsChaptersWithoutAudioAndReportsThem() {
        val next = q.following(c(2, 2), 2)
        assertEquals(listOf(c(3, 3), c(3, 4)), next.map { it.chapter })
        assertEquals(listOf(c(3, 1), c(3, 2)), next[0].skippedBefore)
        assertEquals(emptyList<ChapterRef>(), next[1].skippedBefore)
    }

    @Test fun followingStopsAtEndOfCanon() {
        assertEquals(listOf(c(3, 4)), q.following(c(3, 3), 5).map { it.chapter })
        assertEquals(emptyList<QueueEntry>(), q.following(c(3, 4), 5))
    }

    @Test fun precedingIsInPlaybackOrderAndSkipsMissing() {
        assertEquals(listOf(c(2, 1), c(2, 2)), q.preceding(c(3, 3), 2).map { it.chapter })
        assertEquals(listOf(c(1, 1)), q.preceding(c(1, 2), 5).map { it.chapter })
    }

    @Test fun windowHasStartIndexOfCurrent() {
        val w = q.window(c(1, 2), before = 1, after = 2)
        assertEquals(listOf(c(1, 1), c(1, 2), c(1, 3), c(2, 1)), w.entries.map { it.chapter })
        assertEquals(1, w.startIndex)
        assertEquals(0, q.window(c(1, 1)).startIndex)
    }

    @Test fun describeGroupsConsecutiveChapters() {
        val names = mapOf(1 to "Galatians", 2 to "Ephesians")
        val s = ChapterQueue.describe((1..6).map { c(1, it) }) { names.getValue(it) }
        assertEquals("Galatians 1–6", s)
        assertEquals("Galatians 2, Ephesians 1", ChapterQueue.describe(listOf(c(1, 2), c(2, 1))) { names.getValue(it) })
    }

    @Test fun explicitQueueDropsMissingAndKeepsStart() {
        val list = listOf(c(1, 1), c(3, 1), c(1, 2), c(3, 2), c(1, 3))
        val r = QueueBuilder.build(list, 2) { it !in missing }
        assertEquals(listOf(c(1, 1), c(1, 2), c(1, 3)), r.chapters)
        assertEquals(1, r.startIndex)
        // Requested start has no audio: moves to the next playable one.
        assertEquals(2, QueueBuilder.build(list, 1) { it !in missing }.startIndex.let { it + 1 })
        assertEquals(emptyList<ChapterRef>(), QueueBuilder.build(listOf(c(3, 1)), 0) { it !in missing }.chapters)
    }

    @Test fun approximateVerseOffsetIsProportional() {
        val verses = listOf("aaaa", "bbbb", "cccc", "dddd") // equal lengths
        assertEquals(0L, ApproxVerseOffset.offsetMs(verses, 0, 100_000))
        assertEquals(50_000L, ApproxVerseOffset.offsetMs(verses, 2, 100_000))
        assertEquals(0L, ApproxVerseOffset.offsetMs(verses, 2, 0))
    }

    @Test fun mediaIdRoundTrip() {
        assertEquals("word://audio/43/11", c(43, 11).mediaId)
        assertEquals(c(43, 11), ChapterRef.fromMediaId("word://audio/43/11"))
        assertEquals(null, ChapterRef.fromMediaId("folder/books"))
    }
}
