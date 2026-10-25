package app.word.core.designsystem

import android.os.Build
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalScriptureTypography = staticCompositionLocalOf { ScriptureTypography() }

/** Access scripture text styles: `WordTheme.scripture.verse`; fluid switches: `WordTheme.fluid`. */
object WordTheme {
    val scripture: ScriptureTypography
        @Composable get() = LocalScriptureTypography.current

    val fluid: FluidStyle
        @Composable get() = LocalFluidStyle.current
}

/**
 * Material 3 Expressive themed in the Living Flow style: one rounded corner family, spring-driven motion for every
 * component, and squish-and-glow press feedback on plain clickables. [reduceTransparency] makes floating glass opaque.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    dynamicColor: Boolean = true,
    reduceTransparency: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val base = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val colorScheme = if (darkTheme && amoled) base.toAmoled() else base
    val fluid = FluidStyle(
        dark = darkTheme,
        reduceTransparency = reduceTransparency,
        reduceMotion = rememberSystemReduceMotion(),
    )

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
