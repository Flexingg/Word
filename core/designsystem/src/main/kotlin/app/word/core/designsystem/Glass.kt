package app.word.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Luminous effect: restrained frosted glass for floating chrome only (nav island, mini-player, toolbars, top bars),
 * calm near-opaque surfaces for content. There is no backdrop blur here, so glass leans opaque to keep text legible
 * over whatever scrolls underneath; depth comes from the contour glow and a soft shadow instead.
 */

enum class GlassLevel { Thin, Regular, Thick }

@Immutable
class GlassColors(val fill: Color, val edgeTop: Color, val edgeBottom: Color, val shadow: Color)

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
    return if (style.dark) {
        GlassColors(base.copy(alpha = alpha), Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.45f))
    } else {
        GlassColors(base.copy(alpha = alpha), Color.White.copy(alpha = 0.9f), Color.Black.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.12f))
    }
}

/** Glass fill, 1dp contour glow (bright top edge fading down) and an optional soft floating shadow. */
fun Modifier.glass(shape: Shape, colors: GlassColors, elevation: Dp = 0.dp): Modifier {
    val lifted = if (elevation > 0.dp) shadow(elevation, shape, clip = false, ambientColor = colors.shadow, spotColor = colors.shadow) else this
    return lifted
        .clip(shape)
        .background(colors.fill)
        .border(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, colors.edgeBottom)), shape)
}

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
    val colors = glassColors(level)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier.glass(shape, colors, elevation), contentAlignment = contentAlignment, content = content)
    }
}

/**
 * Progressive fade where content meets floating chrome: transparent at the content side, nearly the page colour at
 * the chrome side, so text dissolves under a bar instead of being cut by a hard band.
 */
@Composable
fun FluidEdgeScrim(modifier: Modifier = Modifier, towardsBottom: Boolean = true) {
    val bg = MaterialTheme.colorScheme.background
    val stops = listOf(bg.copy(alpha = 0f), bg.copy(alpha = 0.72f), bg.copy(alpha = 0.94f))
    Box(modifier.background(Brush.verticalGradient(if (towardsBottom) stops else stops.reversed())))
}

/** Top bars sit on the page at rest and turn to glass once content scrolls beneath them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun fluidTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = glassColors(GlassLevel.Thick).fill.compositeOverBackground(),
)

/** Glass over the page colour, for places that need an opaque colour that still reads as glass. */
@Composable
@ReadOnlyComposable
private fun Color.compositeOverBackground(): Color {
    val bg = MaterialTheme.colorScheme.background
    val a = alpha
    return Color(
        red = red * a + bg.red * (1 - a),
        green = green * a + bg.green * (1 - a),
        blue = blue * a + bg.blue * (1 - a),
        alpha = 1f,
    )
}

// ----- staggered entrance -----------------------------------------------------------------------------------------

/** Remembers which list items have already played their entrance, so scrolling back never replays it. */
@Stable
class AppearState internal constructor() {
    internal val seen = HashSet<Any>()
}

@Composable
fun rememberAppearState(): AppearState = remember { AppearState() }

/** Delay between consecutive items; only the first few stagger, the rest simply appear. */
private const val STAGGER_MS = 30L
private const val STAGGERED_ITEMS = 6

/**
 * Fluid entrance for screen content: the first time [key] is shown it rises 24dp, scales from 96% and fades in on
 * the morph spring, staggered by [index]. Drawn in a graphics layer, so layout never moves.
 */
fun Modifier.fluidAppear(state: AppearState, key: Any, index: Int): Modifier = this then AppearElement(state, key, index)

private data class AppearElement(val state: AppearState, val key: Any, val index: Int) : ModifierNodeElement<AppearNode>() {
    override fun create() = AppearNode(state, key, index)
    override fun update(node: AppearNode) = Unit
}

private class AppearNode(private val state: AppearState, private val key: Any, private val index: Int) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var progress = Animatable(1f)

    override fun onAttach() {
        if (!state.seen.add(key) || currentValueOf(LocalFluidStyle).reduceMotion) return
        // Start hidden before the first frame is drawn, not after the coroutine is dispatched.
        progress = Animatable(0f)
        coroutineScope.launch {
            if (index in 1 until STAGGERED_ITEMS) delay(index * STAGGER_MS)
            progress.animateTo(1f, FluidSpring.morph())
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        val rise = 24.dp.toPx()
        return layout(p.width, p.height) {
            p.placeWithLayer(0, 0) {
                val t = progress.value
                alpha = t.coerceIn(0f, 1f)
                translationY = rise * (1f - t)
                val s = 0.96f + 0.04f * t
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
