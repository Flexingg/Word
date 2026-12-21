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
 * Living Flow + Material 3 Expressive design tokens: generous rounded corners, one glass scale,
 * and lively spring physics matched to Salt 1.75.0.
 */

/** The single continuous corner family. Nested radii: inner = outer - padding. */
object FluidRadius {
    val xs = 12.dp  // tags, small inputs
    val sm = 16.dp  // chips, thumbnails
    val md = 20.dp  // list items, small cards, text fields
    val lg = 26.dp  // cards, grouped lists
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
    /** Compress on press: quick and snappy. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.62f, stiffness = 1150f)

    /** Rebound on release: lively overshoot tuned to Salt 1.75.0. */
    fun <T> release(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.29f, stiffness = 435f)

    /** Container transforms, menus, sheets, indicators and page transitions. */
    fun <T> morph(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.58f, stiffness = 380f)

    /** Bouncy pop-in for cards, badges, and staggered rows. */
    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.34f, stiffness = 390f)

    /** Fades, colour and glow: no overshoot. */
    fun <T> gentle(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 200f)

    /** Reduced-motion stand-in: fast and critically damped, no bounce or stretch. */
    fun <T> calm(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
}

/** Material components (switch thumbs, sliders, button shape morphs, sheets) animate with the same lively springs. */
internal object FluidMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 420f)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.38f, stiffness = 600f)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.58f, stiffness = 320f)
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
