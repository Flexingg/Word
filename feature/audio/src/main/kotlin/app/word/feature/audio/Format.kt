package app.word.feature.audio

import java.util.Locale

fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** `2 h 31 min`, `45 min`, or an empty string for unknown. */
fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val min = (ms / 60_000).toInt()
    return if (min >= 60) "${min / 60} h ${min % 60} min" else "${maxOf(min, 1)} min"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%d KB", bytes / 1024)
}

fun formatSpeed(speed: Float): String = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.') + "×"
