package app.word.core.sync

/** Tolerant readers for Firestore field values (numbers arrive as Long or Double, anything can be missing). */
internal fun Map<String, Any?>.str(key: String): String? = this[key] as? String
internal fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.let { n ->
    val d = n.toDouble()
    if (d.isFinite()) n.toLong() else null
}
internal fun Map<String, Any?>.double(key: String): Double? = (this[key] as? Number)?.toDouble()?.takeIf { it.isFinite() }
internal fun Map<String, Any?>.int(key: String): Int? = long(key)?.toInt()
internal fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.map(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

internal fun Map<String, Any?>.list(key: String): List<Any?>? = this[key] as? List<Any?>

/** Canonical form for comparing documents: numbers as Long when whole, null entries dropped, recursively. */
internal fun normalize(v: Any?): Any? = when (v) {
    is Map<*, *> -> v.entries.filter { it.value != null }.associate { (k, x) -> k.toString() to normalize(x) }
    is List<*> -> v.map { normalize(it) }
    is Int -> v.toLong()
    is Short -> v.toLong()
    is Double -> if (v == Math.rint(v) && !v.isInfinite() && Math.abs(v) < 9.0e15) v.toLong() else v
    is Float -> normalize(v.toDouble())
    else -> v
}

internal fun sameFields(a: Map<String, Any?>, b: Map<String, Any?>): Boolean = normalize(a) == normalize(b)
