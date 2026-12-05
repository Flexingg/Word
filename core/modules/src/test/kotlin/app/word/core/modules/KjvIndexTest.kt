package app.word.core.modules

import app.word.core.model.VerseId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KjvIndexTest {
    private fun v(book: Int, chapter: Int, verse: Int) = VerseId.of(book, chapter, verse)

    @Test fun canonHas66BooksAnd31102Verses() {
        assertEquals(66, Canon.books.size)
        assertEquals(1189, Canon.books.sumOf { it.chapters })
        assertEquals(31102, Canon.books.sumOf { b -> b.verses.sum() })
        assertEquals(40, Canon.usfm("MAT")!!.id)
        assertEquals(1, Canon.osis("gen")!!.id)
        assertEquals(66, Canon.osis("Rev")!!.id)
    }

    @Test fun firstSlotsOfEachTestament() {
        // 0 module heading, 1 testament heading, 2 Genesis intro, 3 Genesis 1 intro, 4 Genesis 1:1
        assertEquals(2, KjvIndex.slotOf(v(1, 0, 0)))
        assertEquals(3, KjvIndex.slotOf(v(1, 1, 0)))
        assertEquals(4, KjvIndex.slotOf(v(1, 1, 1)))
        assertEquals(34, KjvIndex.slotOf(v(1, 1, 31))) // Genesis 1 has 31 verses: 3 + 31
    }

    @Test fun newTestamentRestartsAtItsOwnFile() {
        assertEquals(2, KjvIndex.slotOf(v(40, 0, 0)))
        assertEquals(4, KjvIndex.slotOf(v(40, 1, 1)))
        // Matthew 1 has 25 verses: chapter 2 intro follows 4 + 24 = 28 -> 29
        assertEquals(29, KjvIndex.slotOf(v(40, 2, 0)))
    }

    @Test fun testamentSizesMatchRealModules() {
        // The record counts of real KJV/MHCC ot.bzv / nt.bzv: 241150 / 10 and 82460 / 10.
        assertEquals(24115, KjvIndex.slots(1))
        assertEquals(8246, KjvIndex.slots(2))
    }

    @Test fun lastVerseIsLastSlot() {
        assertEquals(KjvIndex.slots(1) - 1, KjvIndex.slotOf(v(39, 4, 6)))
        assertEquals(KjvIndex.slots(2) - 1, KjvIndex.slotOf(v(66, 22, 21)))
    }

    @Test fun walkVisitsEverySlotOnceInOrder() {
        for (t in 1..2) {
            var expected = KjvIndex.FIRST_SLOT
            KjvIndex.walk(t) { slot, id ->
                assertEquals("slot at $id", expected, slot)
                assertEquals(slot, KjvIndex.slotOf(id))
                expected++
            }
            assertEquals(KjvIndex.slots(t), expected)
        }
    }

    @Test fun versesOutsideTheVersificationHaveNoSlot() {
        assertEquals(-1, KjvIndex.slotOf(v(1, 51, 1)))
        assertEquals(-1, KjvIndex.slotOf(v(1, 1, 32)))
        assertEquals(-1, KjvIndex.slotOf(v(67, 1, 1)))
        assertTrue(KjvIndex.slotOf(v(19, 119, 176)) > 0)
    }
}
