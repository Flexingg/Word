package app.word.core.designsystem

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Word's signature deep teal seed colour. */
val BrandTeal = Color(0xFF0F5C62)

/** True when the device can supply dynamic wallpaper colours (Android 12+). */
val supportsDeviceColors: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Static fallback palette (used below Android 12 or when dynamic color is off).
 * Seeds: deep teal 0F5257 (primary) and warm gold B8860B-ish (tertiary), on a parchment neutral.
 */
internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF0F5C62),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB5EBF0),
    onPrimaryContainer = Color(0xFF002023),
    secondary = Color(0xFF4A6366),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE7EA),
    onSecondaryContainer = Color(0xFF051F22),
    tertiary = Color(0xFF7A5900),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDF9E),
    onTertiaryContainer = Color(0xFF261A00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8F1),
    onBackground = Color(0xFF1C1B17),
    surface = Color(0xFFFBF8F1),
    onSurface = Color(0xFF1C1B17),
    surfaceVariant = Color(0xFFDDE4E4),
    onSurfaceVariant = Color(0xFF3F4948),
    outline = Color(0xFF6F7978),
    outlineVariant = Color(0xFFBEC8C8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2EA),
    surfaceContainer = Color(0xFFF0EDE4),
    surfaceContainerHigh = Color(0xFFEAE7DE),
    surfaceContainerHighest = Color(0xFFE4E2D9),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF99CFD4),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF004F54),
    onPrimaryContainer = Color(0xFFB5EBF0),
    secondary = Color(0xFFB1CBCE),
    onSecondary = Color(0xFF1C3437),
    secondaryContainer = Color(0xFF334B4E),
    onSecondaryContainer = Color(0xFFCDE7EA),
    tertiary = Color(0xFFF1BF48),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4200),
    onTertiaryContainer = Color(0xFFFFDF9E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF141311),
    onBackground = Color(0xFFE6E2DA),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFE6E2DA),
    surfaceVariant = Color(0xFF3F4948),
    onSurfaceVariant = Color(0xFFBEC8C8),
    outline = Color(0xFF889392),
    outlineVariant = Color(0xFF3F4948),
    surfaceContainerLowest = Color(0xFF0F0E0C),
    surfaceContainerLow = Color(0xFF1C1B18),
    surfaceContainer = Color(0xFF201F1C),
    surfaceContainerHigh = Color(0xFF2B2A26),
    surfaceContainerHighest = Color(0xFF363530),
)

/** Pure-black surfaces for OLED panels; keeps the rest of the scheme intact. */
internal fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF202020),
    surfaceDim = Color.Black,
)
