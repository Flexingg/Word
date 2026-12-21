package app.word.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.word.core.model.ColorStyle
import dynamiccolor.DynamicScheme
import hct.Hct
import scheme.SchemeCmf
import scheme.SchemeContent
import scheme.SchemeExpressive
import scheme.SchemeFidelity
import scheme.SchemeFruitSalad
import scheme.SchemeMonochrome
import scheme.SchemeNeutral
import scheme.SchemeRainbow
import scheme.SchemeTonalSpot
import scheme.SchemeVibrant

/** Preserve Google's accent, neutral and contrast roles, including the full surface container hierarchy. */
internal fun materialPalette(style: ColorStyle, seed: Color, dark: Boolean): ColorScheme {
    val source = Hct.fromInt(seed.toArgb())
    val palette: DynamicScheme = when (style) {
        ColorStyle.NEUTRAL -> SchemeNeutral(source, dark, 0.0)
        ColorStyle.MONOCHROME -> SchemeMonochrome(source, dark, 0.0)
        ColorStyle.TONAL_SPOT -> SchemeTonalSpot(source, dark, 0.0)
        ColorStyle.VIBRANT -> SchemeVibrant(source, dark, 0.0)
        ColorStyle.RAINBOW -> SchemeRainbow(source, dark, 0.0)
        ColorStyle.EXPRESSIVE -> SchemeExpressive(source, dark, 0.0)
        ColorStyle.FIDELITY -> SchemeFidelity(source, dark, 0.0)
        ColorStyle.CONTENT -> SchemeContent(source, dark, 0.0)
        ColorStyle.FRUIT_SALAD -> SchemeFruitSalad(source, dark, 0.0)
        ColorStyle.CMF -> SchemeCmf(source, dark, 0.0)
        else -> error("Expected a Material style, got $style")
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = Color(palette.primary),
        onPrimary = Color(palette.onPrimary),
        primaryContainer = Color(palette.primaryContainer),
        onPrimaryContainer = Color(palette.onPrimaryContainer),
        inversePrimary = Color(palette.inversePrimary),
        secondary = Color(palette.secondary),
        onSecondary = Color(palette.onSecondary),
        secondaryContainer = Color(palette.secondaryContainer),
        onSecondaryContainer = Color(palette.onSecondaryContainer),
        tertiary = Color(palette.tertiary),
        onTertiary = Color(palette.onTertiary),
        tertiaryContainer = Color(palette.tertiaryContainer),
        onTertiaryContainer = Color(palette.onTertiaryContainer),
        error = Color(palette.error),
        onError = Color(palette.onError),
        errorContainer = Color(palette.errorContainer),
        onErrorContainer = Color(palette.onErrorContainer),
        background = Color(palette.background),
        onBackground = Color(palette.onBackground),
        surface = Color(palette.surface),
        onSurface = Color(palette.onSurface),
        surfaceVariant = Color(palette.surfaceVariant),
        onSurfaceVariant = Color(palette.onSurfaceVariant),
        outline = Color(palette.outline),
        outlineVariant = Color(palette.outlineVariant),
        inverseSurface = Color(palette.inverseSurface),
        inverseOnSurface = Color(palette.inverseOnSurface),
        surfaceTint = Color(palette.surfaceTint),
        surfaceBright = Color(palette.surfaceBright),
        surfaceDim = Color(palette.surfaceDim),
        surfaceContainerLowest = Color(palette.surfaceContainerLowest),
        surfaceContainerLow = Color(palette.surfaceContainerLow),
        surfaceContainer = Color(palette.surfaceContainer),
        surfaceContainerHigh = Color(palette.surfaceContainerHigh),
        surfaceContainerHighest = Color(palette.surfaceContainerHighest),
        scrim = Color(palette.scrim),
    )
}
