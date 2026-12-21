package app.word.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.color.ColorProviders
import androidx.glance.material3.ColorProviders as Material3ColorProviders
import app.word.core.data.AppearanceSettings
import app.word.core.data.AppearanceSettingsRepository
import app.word.core.data.BibleRepository
import app.word.core.data.ContinueRepository
import app.word.core.data.HabitRepository
import app.word.core.data.VerseOfDayRepository
import app.word.core.designsystem.wordColorSchemeFor
import app.word.core.model.ThemeMode
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun habit(): HabitRepository
    fun verseOfDay(): VerseOfDayRepository
    fun continues(): ContinueRepository
    fun bible(): BibleRepository
    fun appearance(): AppearanceSettingsRepository
}

internal fun entryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

/** Builds Glance [ColorProviders] from the user's chosen Word appearance settings. */
internal suspend fun widgetColorProviders(context: Context): ColorProviders {
    val look = try {
        entryPoint(context).appearance().settings.first()
    } catch (_: Exception) {
        AppearanceSettings()
    }
    val amoled = look.themeMode == ThemeMode.AMOLED
    val light = wordColorSchemeFor(
        context = context,
        darkTheme = false,
        amoled = false,
        themeColor = look.themeColor,
        colorStyle = look.colorStyle,
        solid = true,
    )
    val dark = wordColorSchemeFor(
        context = context,
        darkTheme = true,
        amoled = amoled,
        themeColor = look.themeColor,
        colorStyle = look.colorStyle,
        solid = true,
    )
    return when (look.themeMode) {
        ThemeMode.LIGHT -> Material3ColorProviders(light = light, dark = light)
        ThemeMode.DARK, ThemeMode.AMOLED -> Material3ColorProviders(light = dark, dark = dark)
        ThemeMode.SYSTEM -> Material3ColorProviders(light = light, dark = dark)
    }
}

/** A VIEW intent for one of the app's word:// deep links. */
internal fun deepLink(context: Context, uri: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(context.packageName)
