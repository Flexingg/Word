package app.word.core.model.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryCsvTest {
    @Test fun quotesFieldsThatNeedIt() {
        val csv = MemoryCsv.encode(
            listOf(
                MemoryCsvRow("John 11:35", "Jesus wept.", "2026-12-06", 2.0),
                MemoryCsvRow("John 3:16", "For God so loved the world, that he gave \"his\" Son", "2026-12-20", 14.5),
            ),
        )
        assertEquals(
            "reference,text,due,interval_days\r\n" +
                "John 11:35,Jesus wept.,2026-12-06,2\r\n" +
                "John 3:16,\"For God so loved the world, that he gave \"\"his\"\" Son\",2026-12-20,14.5\r\n",
            csv,
        )
    }
}
