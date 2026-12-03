package app.word.core.sync

/**
 * Pure mapping between Word's DataStore settings and the web `WordSettings` document (users/{uid}/apps/word), as
 * flat dotted keys ("habit.goalType"). Only the keys listed in [KEYS] are ever written; other fields of the document
 * (appearance.theme, reader.fontFamily, unknown future fields...) are never touched. Value ranges follow
 * web/src/data/settingsModel.ts (parse + clamp).
 */
object SettingsMapper {
    const val POSITION = "readerPosition"
    const val LAST_MODE = "lastMode"

    val KEYS = listOf(
        "habit.goalType", "habit.goalValue", "habit.streakRule", "habit.remindersEnabled", "habit.reminderMode",
        "habit.fixedReminderMinute", "habit.weeklySummary",
        "reader.fontSize", "reader.lineHeight", "reader.showVerseNumbers", "reader.showHeadings", "reader.strongsTap",
        "reader.followAlong", "audio.continuous", "audio.speed", "appearance.reduceTransparency", LAST_MODE,
    )

    private val ENUMS = mapOf(
        "habit.goalType" to setOf("minutes", "chapters", "plan"),
        "habit.streakRule" to setOf("any_activity", "goal_met"),
        "habit.reminderMode" to setOf("auto", "fixed"),
        LAST_MODE to setOf("read", "listen"),
    )
    private val NUMBERS = mapOf(
        "habit.goalValue" to (1.0 to 600.0), "habit.fixedReminderMinute" to (0.0 to 1439.0),
        "reader.fontSize" to (12.0 to 40.0), "reader.lineHeight" to (1.1 to 2.4), "audio.speed" to (0.5 to 2.5),
    )
    private val ROUND = setOf("habit.goalValue", "habit.fixedReminderMinute")

    /** The owned values found in raw document data, validated and clamped; absent or invalid keys are omitted. */
    fun fromDocument(raw: Map<String, Any?>?): Map<String, Any?> {
        if (raw == null) return emptyMap()
        val out = LinkedHashMap<String, Any?>()
        for (key in KEYS) {
            val v = raw.dotted(key) ?: continue
            clean(key, v)?.let { out[key] = it }
        }
        position(raw[POSITION])?.let { out[POSITION] = it }
        return out
    }

    /** Validates one value for [key] (clamped numbers, known enum members, booleans); null if unusable. */
    fun clean(key: String, v: Any?): Any? {
        ENUMS[key]?.let { return (v as? String)?.takeIf { it in ENUMS.getValue(key) } }
        NUMBERS[key]?.let { (lo, hi) ->
            val n = (v as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: return null
            val c = n.coerceIn(lo, hi)
            return if (key in ROUND) Math.round(c).toLong() else Math.round(c * 100) / 100.0
        }
        return v as? Boolean
    }

    fun position(v: Any?): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST") val m = v as? Map<String, Any?> ?: return null
        val book = m.long("book") ?: return null
        val chapter = m.long("chapter") ?: return null
        return mapOf(
            "book" to book.coerceIn(1, 66), "chapter" to maxOf(1L, chapter),
            "verse" to (m.long("verse") ?: 1L).coerceIn(0, 999), "scrollOffset" to (m.long("scrollOffset") ?: 0L).coerceIn(0, 10_000_000),
            "updatedAt" to (m.long("updatedAt") ?: 0L),
        )
    }

    /** Nested map for a merge write of the flat [values] (dotted keys become nested maps). */
    fun toDocument(values: Map<String, Any?>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, v) in values) {
            if (!k.contains('.')) { out[k] = v; continue }
            val (group, name) = k.split('.', limit = 2)
            @Suppress("UNCHECKED_CAST")
            (out.getOrPut(group) { LinkedHashMap<String, Any?>() } as MutableMap<String, Any?>)[name] = v
        }
        return out
    }

    private fun Map<String, Any?>.dotted(key: String): Any? {
        if (!key.contains('.')) return this[key]
        val (group, name) = key.split('.', limit = 2)
        @Suppress("UNCHECKED_CAST")
        return (this[group] as? Map<String, Any?>)?.get(name)
    }

    /** Float settings are kept at two decimals so 1.6f and the web's 1.6 compare equal. */
    fun round2(x: Float): Double = Math.round(x.toDouble() * 100) / 100.0
}
