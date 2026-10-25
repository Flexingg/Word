package app.word.core.designsystem

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/*
 * Living Flow design tokens: one corner family, one glass scale, one spring system.
 * There are no published numbers for the language, so these are tuned approximations kept as named tokens
 * so they can be adjusted in one place.
 */

/** The single continuous corner family. Nested radii: inner = outer - padding. */
object FluidRadius {
    val xs = 8.dp   // tags, small inputs
    val sm = 12.dp  // chips, thumbnails
    val md = 16.dp  // list items, small cards, text fields
    val lg = 24.dp  // cards, grouped lists
    val xl = 32.dp  // dialogs, sheets, large panels
}

internal val FluidShapes = Shapes(
    extraSmall = RoundedCornerShape(FluidRadius.xs),
    small = RoundedCornerShape(FluidRadius.sm),
    medium = RoundedCornerShape(FluidRadius.md),
    large = RoundedCornerShape(FluidRadius.lg),
    extraLarge = RoundedCornerShape(FluidRadius.xl),
)

/** Spring-first motion. Every gesture-driven animation should use one of these, never a fixed tween. */
object FluidSpring {
    /** Compress on press: quick, barely any overshoot. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 800f)

    /** Rebound on release: one visible overshoot, settles in about 400 ms. */
    fun <T> release(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 450f)

    /** Container transforms, menus, sheets, indicators and page transitions. */
    fun <T> morph(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.82f, stiffness = 380f)

    /** Fades, colour and glow: no overshoot. */
    fun <T> gentle(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 200f)

    /** Reduced-motion stand-in: fast and critically damped, no bounce or stretch. */
    fun <T> calm(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
}

/** Material components (switch thumbs, sliders, button shape morphs, sheets) animate with the same springs. */
internal object FluidMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.72f, stiffness = 520f)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 900f)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = FluidSpring.morph()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 900f)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = FluidSpring.gentle()
}

/** Reduced motion: no overshoot anywhere. */
internal object CalmMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = FluidSpring.calm()
}

/**
 * Accessibility and mode switches for the fluid layer. [reduceTransparency] turns every glass surface opaque;
 * [reduceMotion] (system "Remove animations") drops squish, stretch and overshoot.
 */
@Immutable
data class FluidStyle(
    val dark: Boolean = false,
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
)

val LocalFluidStyle = staticCompositionLocalOf { FluidStyle() }

/** True when the system animator duration scale is 0 ("Remove animations"). */
@Composable
internal fun rememberSystemReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}
