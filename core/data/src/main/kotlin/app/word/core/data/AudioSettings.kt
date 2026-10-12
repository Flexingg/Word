package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.word.core.model.ChapterRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class AudioSettings(
    /** Keep playing into the next chapter / book. */
    val continuousPlay: Boolean = true,
    val downloadWifiOnly: Boolean = true,
    val speed: Float = 1f,
    /** Advanced: empty means "use the BuildConfig default". */
    val baseUrlOverride: String = "",
    val extensionOverride: String = "",
) {
    companion object {
        val SPEED_RANGE = 0.5f..2.5f
    }
}

@Singleton
class AudioSettingsRepository @Inject constructor(@AudioStore private val store: DataStore<Preferences>) {
    val settings: Flow<AudioSettings> = store.data.map { p ->
        AudioSettings(
            continuousPlay = p[CONTINUOUS] ?: true,
            downloadWifiOnly = p[WIFI_ONLY] ?: true,
            speed = (p[SPEED] ?: 1f).coerceIn(AudioSettings.SPEED_RANGE),
            baseUrlOverride = p[BASE_URL] ?: "",
            extensionOverride = p[EXT] ?: "",
        )
    }

    suspend fun current(): AudioSettings = settings.first()
    suspend fun setContinuousPlay(v: Boolean) = store.edit { it[CONTINUOUS] = v }
    suspend fun setDownloadWifiOnly(v: Boolean) = store.edit { it[WIFI_ONLY] = v }
    suspend fun setSpeed(v: Float) = store.edit { it[SPEED] = v.coerceIn(AudioSettings.SPEED_RANGE) }
    suspend fun setBaseUrlOverride(v: String) = store.edit { it[BASE_URL] = v.trim() }
    suspend fun setExtensionOverride(v: String) = store.edit { it[EXT] = v.trim().trimStart('.').lowercase() }

    private companion object {
        val CONTINUOUS = booleanPreferencesKey("continuous_play")
        val WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        val SPEED = floatPreferencesKey("speed")
        val BASE_URL = stringPreferencesKey("base_url_override")
        val EXT = stringPreferencesKey("ext_override")
    }
}

/** Where the user left off listening. */
data class ListeningProgress(val chapter: ChapterRef, val positionMs: Long, val updatedAt: Long)

@Singleton
class ListeningProgressRepository @Inject constructor(@AudioStore private val store: DataStore<Preferences>) {
    val last: Flow<ListeningProgress?> = store.data.map { p ->
        val b = p[BOOK] ?: return@map null
        val c = p[CHAPTER] ?: return@map null
        ListeningProgress(ChapterRef(b, c), p[POSITION] ?: 0L, p[UPDATED] ?: 0L)
    }

    suspend fun lastOrNull(): ListeningProgress? = last.first()

    suspend fun save(chapter: ChapterRef, positionMs: Long) {
        store.edit {
            it[BOOK] = chapter.book
            it[CHAPTER] = chapter.chapter
            it[POSITION] = positionMs.coerceAtLeast(0)
            it[UPDATED] = System.currentTimeMillis()
        }
    }

    /** Chapters listened to at least 90%. */
    val listened: Flow<Set<ChapterRef>> = store.data.map { p ->
        p[LISTENED].orEmpty().mapNotNull { s ->
            val parts = s.split(':')
            val b = parts.getOrNull(0)?.toIntOrNull(); val c = parts.getOrNull(1)?.toIntOrNull()
            if (b != null && c != null) ChapterRef(b, c) else null
        }.toSet()
    }

    suspend fun markListened(chapter: ChapterRef) {
        store.edit { it[LISTENED] = it[LISTENED].orEmpty() + "${chapter.book}:${chapter.chapter}" }
    }

    private companion object {
        val BOOK = intPreferencesKey("last_book")
        val CHAPTER = intPreferencesKey("last_chapter")
        val POSITION = longPreferencesKey("last_position_ms")
        val UPDATED = longPreferencesKey("last_updated")
        val LISTENED = stringSetPreferencesKey("listened")
    }
}

/**
 * Receives listening events from the playback service. [HabitListeningEventSink] records the resume position
 * (through [ProgressListeningEventSink]) and the `sessions` / `chapter_progress` rows behind stats and streaks.
 */
interface ListeningEventSink {
    suspend fun onChapterStart(chapter: ChapterRef, positionMs: Long)
    suspend fun onChapterStop(chapter: ChapterRef, positionMs: Long, durationMs: Long)
    /** Called periodically (about every 5 s) while playing. */
    suspend fun onPosition(chapter: ChapterRef, positionMs: Long, durationMs: Long)
    /** Called once per play-through when playback passes [LISTENED_FRACTION] of the chapter. */
    suspend fun onChapterListened(chapter: ChapterRef)
    /** Called when audio starts or stops actually playing (pauses, buffering, end of queue). */
    suspend fun onPlayingChanged(chapter: ChapterRef, isPlaying: Boolean, positionMs: Long, durationMs: Long) {}

    companion object {
        const val LISTENED_FRACTION = 0.9
        fun isListened(positionMs: Long, durationMs: Long) =
            durationMs > 0 && positionMs >= durationMs * LISTENED_FRACTION
    }
}

/** DataStore-backed sink: persists resume position and the listened set. */
@Singleton
class ProgressListeningEventSink @Inject constructor(
    private val progress: ListeningProgressRepository,
) : ListeningEventSink {
    override suspend fun onChapterStart(chapter: ChapterRef, positionMs: Long) = progress.save(chapter, positionMs)
    override suspend fun onChapterStop(chapter: ChapterRef, positionMs: Long, durationMs: Long) {
        // Finished chapters resume from the start next time.
        val done = durationMs > 0 && positionMs >= durationMs - 1_000
        progress.save(chapter, if (done) 0 else positionMs)
    }
    override suspend fun onPosition(chapter: ChapterRef, positionMs: Long, durationMs: Long) =
        progress.save(chapter, positionMs)
    override suspend fun onChapterListened(chapter: ChapterRef) = progress.markListened(chapter)
}
