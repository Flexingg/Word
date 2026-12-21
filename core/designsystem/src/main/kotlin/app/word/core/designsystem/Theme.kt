package app.word.core.designsystem

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import app.word.core.model.ColorStyle
import app.word.core.model.ThemeColor
import app.word.core.model.UiSize

val LocalScriptureTypography = staticCompositionLocalOf { ScriptureTypography() }

/** Access scripture text styles: `WordTheme.scripture.verse`; fluid switches: `WordTheme.fluid`. */
object WordTheme {
    val scripture: ScriptureTypography
        @Composable get() = LocalScriptureTypography.current

    val fluid: FluidStyle
        @Composable get() = LocalFluidStyle.current
}

/** Surface tones follow the active accent while keeping card text on a clean, high-contrast base. */
fun fluidize(scheme: ColorScheme, dark: Boolean, solid: Boolean = false): ColorScheme {
    val base = if (dark) Color(0xFF0E0E10) else Color.White
    val card = if (dark) Color(0xFF1C1C1F) else Color.White
    fun tone(amount: Float) = lerp(card, scheme.primary, amount)
    val page = lerp(base, scheme.primary, if (dark) 0.045f else 0.06f)
    return scheme.copy(
        background = page,
        surface = page,
        surfaceContainerLowest = if (dark) Color(0xFF0A0A0C) else base,
        surfaceContainerLow = tone(0.04f),
        surfaceContainer = card,
        surfaceContainerHigh = tone(0.105f),
        surfaceContainerHighest = tone(0.175f),
        surfaceVariant = tone(0.15f),
        outlineVariant = tone(if (solid) 0.44f else 0.30f),
        surfaceBright = if (dark) tone(0.24f) else base,
        surfaceDim = if (dark) base else tone(0.18f),
    )
}

/** Resolves a complete [ColorScheme] outside composition (e.g., for Glance widgets and tests). */
fun wordColorSchemeFor(
    context: Context,
    darkTheme: Boolean,
    amoled: Boolean = false,
    themeColor: ThemeColor = ThemeColor.Device,
    colorStyle: ColorStyle = ColorStyle.DEFAULT,
    solid: Boolean = true,
): ColorScheme {
    val base = when {
        colorStyle.isMaterial -> {
            val seed = when (themeColor) {
                is ThemeColor.Custom -> Color(themeColor.argb)
                ThemeColor.Device -> if (supportsDeviceColors) {
                    Color(context.getColor(android.R.color.system_accent1_500))
                } else BrandTeal
                ThemeColor.Default -> BrandTeal
            }
            materialPalette(colorStyle, seed, darkTheme)
        }
        else -> {
            val device = if (themeColor == ThemeColor.Device && supportsDeviceColors) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else null
            val customColor = (themeColor as? ThemeColor.Custom)?.let { Color(it.argb) }
            if (colorStyle != ColorStyle.BALANCED) {
                val seed = customColor ?: device?.primary ?: BrandTeal
                val palette = SeedScheme.scheme(seed, darkTheme, colorStyle)
                val scheme = fluidize(palette, darkTheme, solid)
                if (colorStyle == ColorStyle.VIVID) scheme.copy(
                    surfaceContainer = lerp(scheme.surfaceContainer, palette.primaryContainer, 0.24f),
                    surfaceContainerHigh = lerp(scheme.surfaceContainerHigh, palette.secondaryContainer, 0.44f),
                    surfaceContainerHighest = lerp(scheme.surfaceContainerHighest, palette.primaryContainer, 0.54f),
                ) else scheme
            } else {
                when {
                    customColor != null -> fluidize(SeedScheme.scheme(customColor, darkTheme), darkTheme, solid)
                    device != null -> fluidize(device, darkTheme, solid)
                    darkTheme -> fluidize(DarkColors, dark = true, solid = solid)
                    else -> fluidize(LightColors, dark = false, solid = solid)
                }
            }
        }
    }
    return if (darkTheme && amoled) base.toAmoled() else base
}

/** Remembered [ColorScheme] for Compose UIs and live style previews. */
@Composable
fun wordColorScheme(
    darkTheme: Boolean,
    amoled: Boolean = false,
    themeColor: ThemeColor = ThemeColor.Device,
    colorStyle: ColorStyle = ColorStyle.DEFAULT,
    solid: Boolean = false,
): ColorScheme {
    val context = LocalContext.current
    return remember(context, darkTheme, amoled, themeColor, colorStyle, solid) {
        wordColorSchemeFor(context, darkTheme, amoled, themeColor, colorStyle, solid)
    }
}

/**
 * Material 3 Expressive themed in the Living Flow style: generous rounded corners, bouncy spring motion for every
 * component, ten Material dynamic color schemes plus Monotone/Balanced/Vivid, and squish-and-glow press feedback.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    dynamicColor: Boolean = true,
    themeColor: ThemeColor = if (dynamicColor) ThemeColor.Device else ThemeColor.Default,
    colorStyle: ColorStyle = ColorStyle.DEFAULT,
    uiSize: UiSize = UiSize.DEFAULT,
    reduceTransparency: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = wordColorScheme(
        darkTheme = darkTheme,
        amoled = amoled,
        themeColor = themeColor,
        colorStyle = colorStyle,
        solid = reduceTransparency,
    )
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val fluid = FluidStyle(
        dark = darkTheme,
        reduceTransparency = reduceTransparency,
        reduceMotion = rememberSystemReduceMotion(),
    )

    UiScale(uiSize) {
        CompositionLocalProvider(
            LocalScriptureTypography provides ScriptureTypography(),
            LocalFluidStyle provides fluid,
        ) {
            MaterialExpressiveTheme(
                colorScheme = colorScheme,
                motionScheme = if (fluid.reduceMotion) CalmMotionScheme else FluidMotionScheme,
                shapes = FluidShapes,
                typography = WordTypography,
            ) {
                // MaterialTheme provides the ripple; plain clickables get the fluid glow instead.
                CompositionLocalProvider(LocalIndication provides FluidIndication, content = content)
            }
        }
    }
}

/** Draws [content] at [size]: text, spacing, buttons and cards scale together on top of the device settings. */
@Composable
fun UiScale(size: UiSize, content: @Composable () -> Unit) {
    if (size == UiSize.COMFORTABLE) {
        content()
        return
    }
    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * size.scale, base.fontScale),
        content = content,
    )
}
