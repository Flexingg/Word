package app.word.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.word.core.model.ColorStyle
import app.word.core.model.ThemeColor
import app.word.core.model.ThemeMode
import app.word.core.model.UiSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppearanceSettingsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newRepo() = AppearanceSettingsRepository(
        PreferenceDataStoreFactory.create(produceFile = { tmp.newFile("appearance.preferences_pb") }),
    )

    @Test
    fun defaultsMatchExpected() = runTest {
        val s = newRepo().settings.first()
        assertEquals(ThemeMode.SYSTEM, s.themeMode)
        assertEquals(ThemeColor.Device, s.themeColor)
        assertEquals(ColorStyle.EXPRESSIVE, s.colorStyle)
        assertEquals(UiSize.COMFORTABLE, s.uiSize)
        assertEquals(false, s.reduceTransparency)
    }

    @Test
    fun roundTripsAllAppearanceFields() = runTest {
        val repo = newRepo()

        repo.setThemeMode(ThemeMode.AMOLED)
        repo.setColorStyle(ColorStyle.FRUIT_SALAD)
        repo.setUiSize(UiSize.COMPACT)
        repo.setReduceTransparency(true)
        repo.setThemeColor(ThemeColor.Default)

        var s = repo.settings.first()
        assertEquals(ThemeMode.AMOLED, s.themeMode)
        assertEquals(ColorStyle.FRUIT_SALAD, s.colorStyle)
        assertEquals(UiSize.COMPACT, s.uiSize)
        assertEquals(true, s.reduceTransparency)
        assertEquals(ThemeColor.Default, s.themeColor)

        val custom = ThemeColor.Custom(0xFF8E24AA.toInt())
        repo.setThemeColor(custom)
        s = repo.settings.first()
        assertEquals(custom, s.themeColor)

        repo.setThemeColor(ThemeColor.Device)
        s = repo.settings.first()
        assertEquals(ThemeColor.Device, s.themeColor)
    }
}
