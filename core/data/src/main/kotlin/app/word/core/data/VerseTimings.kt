package app.word.core.data

import android.content.Context
import app.word.core.model.ChapterRef
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Verse start times (ms) per chapter, from `tools/audio/timings.json`: `"{Book_with_underscores}_{chapter}"` to an
 * array where index 0 is verse 1. Chapters absent from the map (e.g. Galatians) have no timings.
 */
class VerseTimings(private val byKey: Map<String, IntArray>) {
    val size: Int get() = byKey.size
    val isEmpty: Boolean get() = byKey.isEmpty()

    fun startsFor(bookName: String, chapter: Int): IntArray? = byKey["${bookName.trim().replace(' ', '_')}_$chapter"]

    companion object {
        val EMPTY = VerseTimings(emptyMap())

        /** Lenient: malformed input yields [EMPTY]; malformed chapters are skipped. */
        fun parse(text: String): VerseTimings = try {
            val obj = Json.parseToJsonElement(text) as? JsonObject ?: return EMPTY
            val map = HashMap<String, IntArray>(obj.size * 2)
            for ((k, v) in obj) {
                val arr = v as? JsonArray ?: continue
                val ints = IntArray(arr.size)
                var ok = true
                for (i in ints.indices) {
                    val n = (arr[i] as? JsonPrimitive)?.content?.toDoubleOrNull()
                    if (n == null) { ok = false; break }
                    ints[i] = n.toInt()
                }
                if (ok && ints.isNotEmpty()) map[k] = ints
            }
            VerseTimings(map)
        } catch (_: Exception) {
            EMPTY
        }

        /**
         * The 1-based verse being spoken at [positionMs] (binary search), or null if the position is before the
         * first verse starts or [starts] is empty.
         */
        fun verseAt(starts: IntArray, positionMs: Long): Int? {
            if (starts.isEmpty() || positionMs < starts[0]) return null
            var lo = 0
            var hi = starts.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (starts[mid] <= positionMs) lo = mid else hi = mid - 1
            }
            return lo + 1
        }

        /** Start of 1-based [verse] in ms, or null if out of range. */
        fun startOf(starts: IntArray, verse: Int): Long? = starts.getOrNull(verse - 1)?.toLong()
    }
}

/** Loads the bundled timings lazily (on first use, off the main thread). */
@Singleton
class VerseTimingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bible: BibleRepository,
) {
    @Volatile private var timings: VerseTimings? = null
    private val lock = Mutex()

    private suspend fun load(): VerseTimings {
        timings?.let { return it }
        return lock.withLock {
            timings ?: withContext(Dispatchers.IO) {
                try {
                    VerseTimings.parse(context.assets.open("audio_timings.json").bufferedReader().use { it.readText() })
                } catch (_: Exception) {
                    VerseTimings.EMPTY
                }
            }.also { timings = it }
        }
    }

    /** Verse start times for [chapter] (index 0 = verse 1), or null if there are none. */
    suspend fun startsFor(chapter: ChapterRef): IntArray? {
        val t = load()
        val name = bible.books().firstOrNull { it.id == chapter.book }?.name ?: return null
        return t.startsFor(name, chapter.chapter)
    }

    /** The 1-based verse spoken at [positionMs], or null. */
    suspend fun verseAt(chapter: ChapterRef, positionMs: Long): Int? =
        startsFor(chapter)?.let { VerseTimings.verseAt(it, positionMs) }
}
