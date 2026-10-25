package app.word.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/*
 * Flexible feedback: everything that can be pressed compresses under the finger, then rebounds with one small
 * overshoot when released. Big surfaces move less than small controls so a card never lurches.
 */

/** How far (in dp) the longer side of an element travels when pressed; turned into a scale per element. */
private val PressTravel = 6.dp
private const val MIN_DEPTH = 0.025f
private const val MAX_DEPTH = 0.08f

/** A tap shorter than this still shows the full squish before rebounding. */
private const val MIN_PRESS_MS = 90L

/** Scale and touch-glow state driven by press interactions. */
private class PressAnimator(private val scope: CoroutineScope) {
    val scale = Animatable(1f)
    val glow = Animatable(0f)
    var origin = Offset.Unspecified
        private set
    private val presses = mutableListOf<PressInteraction.Press>()
    private var pressedAt = 0L
    private var releaseJob: Job? = null

    /** Returns true when this is the first finger down (the moment to tick haptics). */
    fun onInteraction(i: Interaction, depth: () -> Float, calm: Boolean): Boolean = when (i) {
        is PressInteraction.Press -> {
            presses += i
            releaseJob?.cancel()
            pressedAt = System.nanoTime() / 1_000_000
            origin = i.pressPosition
            if (!calm) scope.launch { scale.animateTo(1f - depth(), FluidSpring.press()) }
            scope.launch { glow.animateTo(1f, tween(90)) }
            presses.size == 1
        }
        is PressInteraction.Release -> { presses -= i.press; if (presses.isEmpty()) release(calm); false }
        is PressInteraction.Cancel -> { presses -= i.press; if (presses.isEmpty()) release(calm); false }
        else -> false
    }

    private fun release(calm: Boolean) {
        releaseJob = scope.launch {
            val held = System.nanoTime() / 1_000_000 - pressedAt
            if (held < MIN_PRESS_MS) delay(MIN_PRESS_MS - held)
            launch { glow.animateTo(0f, tween(250)) }
            scale.animateTo(1f, if (calm) FluidSpring.calm() else FluidSpring.release())
        }
    }
}

private fun DelegatableNode.pressDepth(size: Size): Float {
    val longest = max(size.width, size.height)
    if (longest <= 0f) return MIN_DEPTH
    return (with(requireDensity()) { PressTravel.toPx() } / longest).coerceIn(MIN_DEPTH, MAX_DEPTH)
}

// ----- Modifier.fluidPress ----------------------------------------------------------------------------------------

/**
 * Squish-and-rebound for a component that exposes its [interactionSource] (all Material components do). Scales the
 * whole element, background included, in a graphics layer, and ticks a light haptic on press-down.
 */
fun Modifier.fluidPress(interactionSource: InteractionSource, haptics: Boolean = true): Modifier =
    this then FluidPressElement(interactionSource, haptics)

private data class FluidPressElement(val source: InteractionSource, val haptics: Boolean) :
    ModifierNodeElement<FluidPressNode>() {
    override fun create() = FluidPressNode(source, haptics)
    override fun update(node: FluidPressNode) = node.update(source, haptics)
    override fun InspectorInfo.inspectableProperties() {
        name = "fluidPress"
        properties["interactionSource"] = source
    }
}

private class FluidPressNode(private var source: InteractionSource, private var haptics: Boolean) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var animator: PressAnimator? = null
    private var job: Job? = null
    private var size = Size.Zero

    override val shouldAutoInvalidate = false

    override fun onAttach() {
        animator = PressAnimator(coroutineScope)
        collect()
    }

    override fun onDetach() {
        animator = null
    }

    fun update(source: InteractionSource, haptics: Boolean) {
        this.haptics = haptics
        if (source != this.source) {
            this.source = source
            job?.cancel()
            if (isAttached) collect()
        }
    }

    private fun collect() {
        job = coroutineScope.launch {
            source.interactions.collect { i ->
                val a = animator ?: return@collect
                val style = currentValueOf(LocalFluidStyle)
                val first = a.onInteraction(i, { pressDepth(size) }, calm = style.reduceMotion)
                if (first && haptics) currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        size = Size(p.width.toFloat(), p.height.toFloat())
        return layout(p.width, p.height) {
            p.placeWithLayer(0, 0) {
                val s = animator?.scale?.value ?: 1f
                scaleX = s
                scaleY = s
            }
        }
    }
}

// ----- FluidIndication --------------------------------------------------------------------------------------------

/**
 * The app-wide [androidx.compose.foundation.LocalIndication]: replaces the ripple on plain `clickable`s with a soft
 * radial glow that starts under the finger plus a light content squish. Focus and hover keep a visible state layer
 * so keyboard and D-pad users can still see where they are.
 */
object FluidIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FluidIndicationNode(interactionSource)
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = javaClass.hashCode()
}

private class FluidIndicationNode(private val source: InteractionSource) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var animator: PressAnimator? = null
    private var size = Size.Zero
    private val focused = Animatable(0f)
    private val hovered = Animatable(0f)

    override fun onAttach() {
        val a = PressAnimator(coroutineScope)
        animator = a
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is FocusInteraction.Focus -> launch { focused.animateTo(1f, FluidSpring.gentle()) }
                    is FocusInteraction.Unfocus -> launch { focused.animateTo(0f, FluidSpring.gentle()) }
                    is HoverInteraction.Enter -> launch { hovered.animateTo(1f, FluidSpring.gentle()) }
                    is HoverInteraction.Exit -> launch { hovered.animateTo(0f, FluidSpring.gentle()) }
                    else -> a.onInteraction(i, { pressDepth(size) / 2f }, calm = currentValueOf(LocalFluidStyle).reduceMotion)
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        this@FluidIndicationNode.size = size
        val a = animator
        val s = a?.scale?.value ?: 1f
        if (s != 1f) scale(s) { this@draw.drawContent() } else drawContent()

        val tint = currentValueOf(LocalContentColor).takeIf { it != Color.Unspecified } ?: Color.Black
        val dark = currentValueOf(LocalFluidStyle).dark
        val layer = 0.10f * focused.value + 0.06f * hovered.value
        if (layer > 0f) drawRect(tint.copy(alpha = layer))

        val g = a?.glow?.value ?: 0f
        if (g > 0f && a != null) {
            val center = a.origin.takeIf { it.isSpecified } ?: this.center
            val radius = max(1.2f * min(size.width, size.height), 24.dp.toPx())
            val peak = (if (dark) 0.16f else 0.12f) * g
            clipRect {
                drawCircle(
                    Brush.radialGradient(listOf(tint.copy(alpha = peak), Color.Transparent), center, radius),
                    radius = radius,
                    center = center,
                )
            }
        }
    }
}
