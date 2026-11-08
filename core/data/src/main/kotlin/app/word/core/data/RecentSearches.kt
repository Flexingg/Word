package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Persists recent search queries in the reader preferences DataStore. */
@Singleton
class RecentSearchesRepository @Inject constructor(
    @ReaderStore private val store: DataStore<Preferences>,
) {
    val recent: Flow<List<String>> = store.data.map { prefs ->
        val raw = prefs[RECENT_SEARCHES_KEY].orEmpty()
        if (raw.isBlank()) emptyList()
        else raw.split('\n').filter { it.isNotBlank() }
    }

    /** Records a search query; blank queries are ignored, duplicates moved to top, capped at [MAX_RECENT]. */
    suspend fun record(q: String) {
        val trimmed = q.trim()
        if (trimmed.isBlank()) return
        store.edit { prefs ->
            val current = prefs[RECENT_SEARCHES_KEY].orEmpty()
                .split('\n')
                .filter { it.isNotBlank() }
            val updated = pushRecent(current, trimmed)
            prefs[RECENT_SEARCHES_KEY] = updated.joinToString("\n")
        }
    }

    /** Clears all recent searches. */
    suspend fun clear() {
        store.edit { prefs ->
            prefs.remove(RECENT_SEARCHES_KEY)
        }
    }

    companion object {
        const val MAX_RECENT = 8
        private val RECENT_SEARCHES_KEY = stringPreferencesKey("recent_searches")

        /** Pushes [q] to the front of [list], trimming, ignoring blank, case-insensitively deduplicating, capped at [max]. */
        fun pushRecent(list: List<String>, q: String, max: Int = MAX_RECENT): List<String> {
            val trimmed = q.trim()
            if (trimmed.isBlank()) return list
            val withoutExisting = list.filterNot { it.equals(trimmed, ignoreCase = true) }
            return (listOf(trimmed) + withoutExisting).take(max)
        }
    }
}

/** Pure list manipulation function for recent searches. */
fun pushRecent(list: List<String>, q: String, max: Int = RecentSearchesRepository.MAX_RECENT): List<String> =
    RecentSearchesRepository.pushRecent(list, q, max)
