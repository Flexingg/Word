package app.word.core.model.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClozeTest {
    private val verse = "For God so loved the world, that he gave his only begotten Son, that whoever believes in him should not perish, but have eternal life."

    private fun words(parts: List<ClozePart>) = parts.filter { it.text.first().isLetterOrDigit() }

    @Test fun stageZeroShowsEverything() {
        val parts = ProgressiveCloze.render(verse, 0, "card")
        assertTrue(parts.none { it.hidden })
        assertEquals(verse, parts.joinToString("") { it.text })
    }

    @Test fun stagesHideTheirShareOfWords() {
        val n = words(ProgressiveCloze.render(verse, 0, "card")).size
        val hidden = (1..3).map { stage -> words(ProgressiveCloze.render(verse, stage, "card")).count { it.hidden } }
        assertEquals(Math.round(n * 0.2).toInt(), hidden[0])
        assertEquals(Math.round(n * 0.5).toInt(), hidden[1])
        assertEquals(Math.round(n * 0.8).toInt(), hidden[2])
        assertEquals(n, words(ProgressiveCloze.render(verse, 4, "card")).count { it.hidden })
    }

    @Test fun punctuationAndSpacesStayVisibleAndTextIsPreserved() {
        for (stage in 0..4) {
            val parts = ProgressiveCloze.render(verse, stage, "card")
            assertEquals(verse, parts.joinToString("") { it.text })
            assertTrue(parts.filter { !it.text.first().isLetterOrDigit() }.none { it.hidden })
        }
    }

    @Test fun theSameCardAndStageAlwaysHidesTheSameWords() {
        assertEquals(ProgressiveCloze.render(verse, 2, "abc"), ProgressiveCloze.render(verse, 2, "abc"))
        assertFalse(ProgressiveCloze.render(verse, 1, "abc") == ProgressiveCloze.render(verse, 1, "xyz"))
    }

    @Test fun aHigherStageHidesEverythingTheLowerOneDid() {
        val w = words(ProgressiveCloze.render(verse, 0, "k")).map { it.text }
        for (stage in 1..3) {
            val low = ProgressiveCloze.hiddenWords(w, stage, "k")
            val high = ProgressiveCloze.hiddenWords(w, stage + 1, "k")
            assertTrue(high.containsAll(low))
        }
    }

    @Test fun contentWordsAreHiddenBeforeLittleWords() {
        val hidden = words(ProgressiveCloze.render(verse, 2, "k")).filter { it.hidden }.map { it.text.lowercase() }
        assertTrue("hid little words too early: $hidden", hidden.none { it in setOf("the", "he", "in", "his", "but", "that", "him", "for") })
    }

    @Test fun reciteStageShowsFirstLettersOnly() {
        val parts = ProgressiveCloze.render("Jesus wept.", 4, "k")
        assertEquals(listOf("J____", " ", "w___", "."), parts.map { it.hint })
        assertEquals("Jesus wept.", parts.joinToString("") { it.text })
    }

    @Test fun apostrophesAndHyphensStayInsideWords() {
        val parts = ProgressiveCloze.render("God's well-known “word”", 4, "k")
        assertEquals(listOf("God's", "well-known", "word"), words(parts).map { it.text })
    }

    @Test fun shortVersesAlwaysHideAtLeastOneWordFromStageOne() {
        assertEquals(1, ProgressiveCloze.render("Jesus wept.", 1, "k").count { it.hidden })
        assertTrue(ProgressiveCloze.render("", 3, "k").isEmpty())
    }

    @Test fun stageAdvancesOnGoodOrEasyWithEnoughStabilityAndDropsOnAgain() {
        val up = ProgressiveCloze::nextStage
        assertEquals(1, up(0, ReviewRating.GOOD, 2.3))
        assertEquals(0, up(0, ReviewRating.GOOD, 1.0))
        assertEquals(1, up(1, ReviewRating.GOOD, 4.9))
        assertEquals(2, up(1, ReviewRating.EASY, 5.0))
        assertEquals(1, up(1, ReviewRating.HARD, 100.0))
        assertEquals(0, up(1, ReviewRating.AGAIN, 100.0))
        assertEquals(0, up(0, ReviewRating.AGAIN, 100.0))
        assertEquals(4, up(4, ReviewRating.EASY, 1000.0))
    }
}
