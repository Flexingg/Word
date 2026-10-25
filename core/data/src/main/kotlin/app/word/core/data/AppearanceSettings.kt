package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** App-wide look: [reduceTransparency] makes the floating glass chrome opaque for legibility. */
data class AppearanceSettings(val reduceTransparency: Boolean = false)

@Singleton
class AppearanceSettingsRepository @Inject constructor(@ReaderStore private val store: DataStore<Preferences>) {
    val settings: Flow<AppearanceSettings> = store.data.map { p ->
        AppearanceSettings(reduceTransparency = p[REDUCE_TRANSPARENCY] ?: false)
    }

    suspend fun setReduceTransparency(v: Boolean) = store.edit { it[REDUCE_TRANSPARENCY] = v }

    private companion object {
        val REDUCE_TRANSPARENCY = booleanPreferencesKey("reduce_transparency")
    }
}
