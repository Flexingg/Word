package app.word.feature.memory

import app.word.core.model.memory.DAY_MS

/** Short interval labels for the grade buttons, like Anki's: "<1m", "10m", "3h", "3d", "2.5mo", "1.3y". */
object IntervalFormat {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val MONTH_DAYS = 30.4
    private const val YEAR_DAYS = 365.0

    fun format(millis: Long): String {
        val ms = millis.coerceAtLeast(0)
        return when {
            ms < MINUTE -> "<1m"
            ms < HOUR -> "${ms / MINUTE}m"
            ms < DAY_MS -> "${ms / HOUR}h"
            else -> {
                val days = ms / DAY_MS.toDouble()
                when {
                    days < MONTH_DAYS -> "${Math.round(days)}d"
                    days < YEAR_DAYS -> decimal(days / MONTH_DAYS) + "mo"
                    else -> decimal(days / YEAR_DAYS) + "y"
                }
            }
        }
    }

    /** One decimal, dropped when it is zero ("2mo", "2.5mo"). */
    private fun decimal(v: Double): String {
        val tenths = Math.round(v * 10)
        return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
    }
}
