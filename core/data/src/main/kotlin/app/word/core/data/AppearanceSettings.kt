package app.word.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.word.core.model.ColorStyle
import app.word.core.model.ThemeColor
import app.word.core.model.ThemeMode
import app.word.core.model.UiSize
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** App-wide look: theme mode, accent source, Material colour style, interface scale, and glass transparency. */
data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val themeColor: ThemeColor = ThemeColor.Device,
    val colorStyle: ColorStyle = ColorStyle.DEFAULT,
    val uiSize: UiSize = UiSize.DEFAULT,
    val reduceTransparency: Boolean = false,
)

@Singleton
class AppearanceSettingsRepository @Inject constructor(@ReaderStore private val store: DataStore<Preferences>) {
    val settings: Flow<AppearanceSettings> = store.data.map { p ->
        val color = when (p[THEME_COLOR_MODE]) {
            COLOR_MODE_DEFAULT -> ThemeColor.Default
            COLOR_MODE_CUSTOM -> ThemeColor.Custom(p[THEME_COLOR_ARGB] ?: ThemeColor.Presets.first())
            else -> ThemeColor.Device
        }
        AppearanceSettings(
            themeMode = ThemeMode.fromName(p[THEME_MODE]),
            themeColor = color,
            colorStyle = ColorStyle.fromName(p[COLOR_STYLE]),
            uiSize = UiSize.fromName(p[UI_SIZE]),
            reduceTransparency = p[REDUCE_TRANSPARENCY] ?: false,
        )
    }

    suspend fun setThemeMode(v: ThemeMode) = store.edit { it[THEME_MODE] = v.name }

    suspend fun setThemeColor(v: ThemeColor) = store.edit { p ->
        when (v) {
            ThemeColor.Device -> p[THEME_COLOR_MODE] = COLOR_MODE_DEVICE
            ThemeColor.Default -> p[THEME_COLOR_MODE] = COLOR_MODE_DEFAULT
            is ThemeColor.Custom -> {
                p[THEME_COLOR_MODE] = COLOR_MODE_CUSTOM
                p[THEME_COLOR_ARGB] = v.argb
            }
        }
    }

    suspend fun setColorStyle(v: ColorStyle) = store.edit { it[COLOR_STYLE] = v.name }

    suspend fun setUiSize(v: UiSize) = store.edit { it[UI_SIZE] = v.name }

    suspend fun setReduceTransparency(v: Boolean) = store.edit { it[REDUCE_TRANSPARENCY] = v }

    private companion object {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_COLOR_MODE = stringPreferencesKey("theme_color_mode")
        val THEME_COLOR_ARGB = intPreferencesKey("theme_color_argb")
        val COLOR_STYLE = stringPreferencesKey("color_style")
        val UI_SIZE = stringPreferencesKey("ui_size")
        val REDUCE_TRANSPARENCY = booleanPreferencesKey("reduce_transparency")

        const val COLOR_MODE_DEVICE = "device"
        const val COLOR_MODE_DEFAULT = "default"
        const val COLOR_MODE_CUSTOM = "custom"
    }
}
