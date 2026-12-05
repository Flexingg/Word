package app.word.core.model.memory

/** One row of the plain-text export of the memory deck. */
data class MemoryCsvRow(val reference: String, val text: String, val due: String, val intervalDays: Double)

/** CSV (RFC 4180) export of the deck, so memory verses are never locked in the app. */
object MemoryCsv {
    const val HEADER = "reference,text,due,interval_days"

    fun encode(rows: List<MemoryCsvRow>): String = buildString {
        append(HEADER).append("\r\n")
        for (r in rows) {
            append(field(r.reference)).append(',').append(field(r.text)).append(',')
                .append(field(r.due)).append(',').append(formatDays(r.intervalDays)).append("\r\n")
        }
    }

    /** Quotes a field when it holds a comma, quote or line break. */
    internal fun field(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

    private fun formatDays(days: Double): String =
        if (days == Math.floor(days)) days.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, days)
}
