package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReaderPositionRepository @Inject constructor(@ReaderStore private val store: DataStore<Preferences>) {
    val position: Flow<ReaderPosition> = store.data.map { p ->
        ReaderPosition(
            book = p[BOOK] ?: 1,
            chapter = p[CHAPTER] ?: 1,
            verse = p[VERSE] ?: 1,
            scrollOffset = p[OFFSET] ?: 0,
        )
    }

    /** When the position was last saved (epoch ms; 0 = never), to compare with the last listening time. */
    val updatedAt: Flow<Long> = store.data.map { it[UPDATED] ?: 0L }

    suspend fun current(): ReaderPosition = position.first()

    suspend fun save(position: ReaderPosition) {
        store.edit {
            it[BOOK] = position.book
            it[CHAPTER] = position.chapter
            it[VERSE] = position.verse
            it[OFFSET] = position.scrollOffset
            it[UPDATED] = System.currentTimeMillis()
        }
    }

    /** Stores a position that came from another device, keeping that device's time so the newest one wins. */
    suspend fun saveFromSync(position: ReaderPosition, updatedAt: Long) {
        store.edit {
            it[BOOK] = position.book
            it[CHAPTER] = position.chapter
            it[VERSE] = position.verse
            it[OFFSET] = position.scrollOffset
            it[UPDATED] = updatedAt
        }
    }

    private companion object {
        val BOOK = intPreferencesKey("pos_book")
        val CHAPTER = intPreferencesKey("pos_chapter")
        val VERSE = intPreferencesKey("pos_verse")
        val OFFSET = intPreferencesKey("pos_offset")
        val UPDATED = androidx.datastore.preferences.core.longPreferencesKey("pos_updated")
    }
}

@Singleton
class ReaderSettingsRepository @Inject constructor(@ReaderStore private val store: DataStore<Preferences>) {
    val settings: Flow<ReaderSettings> = store.data.map { p ->
        ReaderSettings(
            fontSizeSp = (p[FONT_SIZE] ?: ReaderSettings.DEFAULT_FONT_SIZE),
            lineHeightMultiplier = (p[LINE_HEIGHT] ?: ReaderSettings.DEFAULT_LINE_HEIGHT),
            showVerseNumbers = p[VERSE_NUMBERS] ?: true,
            showHeadings = p[HEADINGS] ?: true,
            strongsTapEnabled = p[STRONGS_TAP] ?: true,
            followAlong = p[FOLLOW_ALONG] ?: true,
            marginNotes = p[MARGIN_NOTES] ?: false,
        )
    }

    suspend fun setFontSize(sp: Float) = store.edit { it[FONT_SIZE] = sp.coerceIn(ReaderSettings.FONT_SIZE_RANGE) }
    suspend fun setLineHeight(multiplier: Float) =
        store.edit { it[LINE_HEIGHT] = multiplier.coerceIn(ReaderSettings.LINE_HEIGHT_RANGE) }
    suspend fun setShowVerseNumbers(v: Boolean) = store.edit { it[VERSE_NUMBERS] = v }
    suspend fun setShowHeadings(v: Boolean) = store.edit { it[HEADINGS] = v }
    suspend fun setStrongsTap(v: Boolean) = store.edit { it[STRONGS_TAP] = v }
    suspend fun setFollowAlong(v: Boolean) = store.edit { it[FOLLOW_ALONG] = v }
    suspend fun setMarginNotes(v: Boolean) = store.edit { it[MARGIN_NOTES] = v }
    suspend fun reset() = store.edit {
        it.remove(FONT_SIZE); it.remove(LINE_HEIGHT); it.remove(VERSE_NUMBERS); it.remove(HEADINGS); it.remove(STRONGS_TAP); it.remove(FOLLOW_ALONG)
        it.remove(MARGIN_NOTES)
    }

    private companion object {
        val FONT_SIZE = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val VERSE_NUMBERS = booleanPreferencesKey("show_verse_numbers")
        val HEADINGS = booleanPreferencesKey("show_headings")
        val STRONGS_TAP = booleanPreferencesKey("strongs_tap")
        val FOLLOW_ALONG = booleanPreferencesKey("follow_along")
        val MARGIN_NOTES = booleanPreferencesKey("margin_notes")
    }
}
