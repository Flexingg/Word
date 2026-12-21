package app.word.core.designsystem

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Luminous effect: frosted glass for floating chrome (nav island, mini-player, top bars, toolbars, sheets), calm
 * near-opaque surfaces for content. Where a [LocalHazeState] source is available the glass really blurs what scrolls
 * beneath it (Android 12+); elsewhere, and with "Reduce transparency", it falls back to an opaque-leaning fill.
 * Depth always comes from the contour glow and a soft shadow, never refraction.
 */

enum class GlassLevel(internal val blur: Dp) { Thin(24.dp), Regular(32.dp), Thick(44.dp) }

/**
 * [fill] is the stand-alone glass colour (no blur behind it); [tint] is the lighter wash laid over real blur.
 */
@Immutable
class GlassColors(val fill: Color, val edgeTop: Color, val edgeBottom: Color, val shadow: Color, val tint: Color = fill)

/** The blur source floating glass samples: the page content beneath it. Null where nothing is captured. */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Glass for the current theme; opaque when the user asked for reduced transparency. */
@Composable
@ReadOnlyComposable
fun glassColors(level: GlassLevel = GlassLevel.Regular): GlassColors {
    val scheme = MaterialTheme.colorScheme
    val style = LocalFluidStyle.current
    val base = if (style.dark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest
    if (style.reduceTransparency) {
        return GlassColors(base, scheme.outlineVariant, scheme.outlineVariant, Color.Black.copy(alpha = if (style.dark) 0.4f else 0.1f))
    }
    val alpha = when (level) {
        GlassLevel.Thin -> 0.78f
        GlassLevel.Regular -> 0.86f
        GlassLevel.Thick -> 0.93f
    }
    // Over real blur the wash can be much lighter and still keep text legible.
    val tint = when (level) {
        GlassLevel.Thin -> if (style.dark) 0.50f else 0.55f
        GlassLevel.Regular -> if (style.dark) 0.62f else 0.68f
        GlassLevel.Thick -> if (style.dark) 0.76f else 0.80f
    }
    return if (style.dark) {
        GlassColors(base.copy(alpha = alpha), Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.45f), base.copy(alpha = tint))
    } else {
        GlassColors(base.copy(alpha = alpha), Color.White.copy(alpha = 0.9f), Color.Black.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.12f), base.copy(alpha = tint))
    }
}

/** Glass fill, 1dp contour glow (bright top edge fading down) and an optional soft floating shadow. No blur. */
fun Modifier.glass(shape: Shape, colors: GlassColors, elevation: Dp = 0.dp): Modifier {
    val lifted = if (elevation > 0.dp) shadow(elevation, shape, clip = false, ambientColor = colors.shadow, spotColor = colors.shadow) else this
    return lifted
        .clip(shape)
        .background(colors.fill)
        .border(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, colors.edgeBottom)), shape)
}

/** Saturation boost under glass, so colours behind it glow through rather than going grey. */
private val GlassSaturation = HazeColorEffect.colorFilter(ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.6f) }))

/**
 * Frosted glass that blurs the [LocalHazeState] source beneath it, with the contour glow and shadow of [glass].
 * [progressive] ramps the blur (for bars whose edge should dissolve into the page) and [mask] fades the whole effect.
 */
@Composable
fun Modifier.fluidGlass(
    shape: Shape,
    level: GlassLevel = GlassLevel.Regular,
    elevation: Dp = 0.dp,
    progressive: HazeProgressive? = null,
    mask: Brush? = null,
    contour: Boolean = true,
): Modifier {
    val colors = glassColors(level)
    val state = LocalHazeState.current
    if (state == null || LocalFluidStyle.current.reduceTransparency) {
        // Solid fallback; still honours the contour choice and the feather mask, so bars keep their soft edge.
        // The mask must wrap the fill, so it goes first in the chain.
        val masked = if (mask == null) this else this
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent { drawContent(); drawRect(mask, blendMode = BlendMode.DstIn) }
        return if (contour) masked.glass(shape, colors, elevation) else {
            val lifted = if (elevation > 0.dp) masked.shadow(elevation, shape, clip = false, ambientColor = colors.shadow, spotColor = colors.shadow) else masked
            lifted.clip(shape).background(colors.fill)
        }
    }
    val page = MaterialTheme.colorScheme.background
    val blur = remember(colors, level, page, progressive, mask) {
        HazeBlurStyle {
            blurRadius(level.blur)
            backgroundColor(page)
            noiseFactor(0.06f)
            colorEffects(listOf(GlassSaturation, HazeColorEffect.tint(colors.tint)))
            fallbackColorEffect(HazeColorEffect.tint(colors.fill))
            progressive(progressive)
            mask(mask)
        }
    }
    val lifted = if (elevation > 0.dp) shadow(elevation, shape, clip = false, ambientColor = colors.shadow, spotColor = colors.shadow) else this
    val frosted = lifted.clip(shape).hazeBlur(HazeInput.Sources(state), blur)
    return if (contour) frosted.border(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, colors.edgeBottom)), shape) else frosted
}

/** Marks this layout as the blur source for floating glass drawn over it (see [LocalHazeState]). */
fun Modifier.glassSource(state: HazeState): Modifier = hazeSource(state)

/** Selected / active state: an accent contour with a soft outer glow. */
fun Modifier.contourGlow(shape: Shape, accent: Color, strength: Float = 1f): Modifier =
    if (strength <= 0f) this else this
        .shadow(12.dp * strength, shape, clip = false, ambientColor = accent.copy(alpha = 0.25f * strength), spotColor = accent.copy(alpha = 0.35f * strength))
        .border(1.dp, accent.copy(alpha = 0.6f * strength), shape)

/** A floating glass container; content takes the theme's on-surface colour. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    level: GlassLevel = GlassLevel.Regular,
    elevation: Dp = 12.dp,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier.fluidGlass(shape, level, elevation), contentAlignment = contentAlignment, content = content)
    }
}

// ----- staggered entrance -----------------------------------------------------------------------------------------

/** Remembers which list items have already played their entrance, so scrolling back never replays it. */
@Stable
class AppearState internal constructor() {
    internal val seen = HashSet<Any>()
    private var burstStart = 0L
    private var burstCount = 0

    /** Order within the current burst of first appearances (items laid out together, e.g. a screen opening). */
    internal fun nextInBurst(): Int {
        val now = System.nanoTime() / 1_000_000
        if (now - burstStart > BURST_MS) { burstStart = now; burstCount = 0 }
        return burstCount++
    }
}

/** Items first shown within this window of each other stagger as one group. */
private const val BURST_MS = 120L

@Composable
fun rememberAppearState(): AppearState = remember { AppearState() }

/** Delay between consecutive items; only the first few stagger, the rest simply appear. */
private const val STAGGER_MS = 45L
private const val STAGGERED_ITEMS = 6

/**
 * Fluid entrance for screen content: the first time [key] is shown it rises 28dp, scales from 88% and fades in on
 * the bouncy spring, staggered by [index]. Drawn in a graphics layer, so layout never moves.
 */
fun Modifier.fluidAppear(state: AppearState, key: Any, index: Int): Modifier = this then AppearElement(state, key, index)

/** [fluidAppear] staggered automatically by the order items first appear together. */
fun Modifier.fluidAppear(state: AppearState, key: Any): Modifier = this then AppearElement(state, key, -1)

private data class AppearElement(val state: AppearState, val key: Any, val index: Int) : ModifierNodeElement<AppearNode>() {
    override fun create() = AppearNode(state, key, index)
    override fun update(node: AppearNode) = Unit
}

private class AppearNode(private val state: AppearState, private val key: Any, private val index: Int) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var progress = Animatable(1f)

    override fun onAttach() {
        if (!state.seen.add(key) || currentValueOf(LocalFluidStyle).reduceMotion) return
        val order = if (index >= 0) index else state.nextInBurst()
        // Start hidden before the first frame is drawn, not after the coroutine is dispatched.
        progress = Animatable(0f)
        coroutineScope.launch {
            if (order in 1 until STAGGERED_ITEMS) delay(order * STAGGER_MS)
            progress.animateTo(1f, FluidSpring.bouncy())
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        val rise = 28.dp.toPx()
        return layout(p.width, p.height) {
            p.placeWithLayer(0, 0) {
                val t = progress.value
                alpha = t.coerceIn(0f, 1f)
                translationY = rise * (1f - t)
                val s = 0.88f + 0.12f * t
                scaleX = s
                scaleY = s
            }
        }
    }
}

/** Wraps [content] in [fluidAppear]. */
@Composable
fun FluidAppear(state: AppearState, key: Any, index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fluidAppear(state, key, index)) { content() }
}

/** A lazy-list item that plays the fluid entrance; [index] is its order on screen, counted where items are declared. */
fun LazyListScope.fluidItem(state: AppearState, key: String, index: Int, content: @Composable LazyItemScope.() -> Unit) {
    item(key = key) { FluidAppear(state, key, index) { content() } }
}

/** A lazy-list item with the fluid entrance, staggered automatically, that also glides when the list changes. */
fun LazyListScope.fluidItem(state: AppearState, key: String, content: @Composable LazyItemScope.() -> Unit) {
    item(key = key) {
        FluidAppear(state, key, -1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) { content() }
    }
}
