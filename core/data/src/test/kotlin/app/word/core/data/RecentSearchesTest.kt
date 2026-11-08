package app.word.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchesTest {
    @Test fun pushToEmptyList() {
        val result = RecentSearchesRepository.pushRecent(emptyList(), "grace")
        assertEquals(listOf("grace"), result)
    }

    @Test fun trimsWhitespace() {
        val result = RecentSearchesRepository.pushRecent(listOf("faith"), "  grace  ")
        assertEquals(listOf("grace", "faith"), result)
    }

    @Test fun ignoresBlankQuery() {
        val initial = listOf("faith", "hope")
        assertEquals(initial, RecentSearchesRepository.pushRecent(initial, ""))
        assertEquals(initial, RecentSearchesRepository.pushRecent(initial, "   "))
    }

    @Test fun caseInsensitiveDeduplicationMovesToFront() {
        val initial = listOf("love", "grace", "faith")
        val result = RecentSearchesRepository.pushRecent(initial, "Grace")
        assertEquals(listOf("Grace", "love", "faith"), result)
    }

    @Test fun capsAtDefaultMaxEight() {
        var list = emptyList<String>()
        for (i in 1..10) {
            list = RecentSearchesRepository.pushRecent(list, "query $i")
        }
        assertEquals(8, list.size)
        assertEquals("query 10", list.first())
        assertEquals("query 3", list.last())
    }

    @Test fun respectsCustomMax() {
        val initial = listOf("a", "b", "c")
        val result = RecentSearchesRepository.pushRecent(initial, "d", max = 2)
        assertEquals(listOf("d", "a"), result)
    }

    @Test fun topLevelPushRecentFunctionMatches() {
        val result = pushRecent(listOf("one"), "two")
        assertEquals(listOf("two", "one"), result)
    }
}
