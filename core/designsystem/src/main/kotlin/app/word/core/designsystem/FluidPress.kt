package app.word.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/*
 * Bouncy feedback tuned to Salt 1.75.0: pressable controls squash asymmetrically with a slight downward dip,
 * fast taps still receive a visible impulse, scroll cancellation settles quietly, and releases rebound with overshoot.
 */

private val PressTravel = 8.dp
private const val MIN_DEPTH = 0.025f
private const val MAX_DEPTH = 0.075f
private const val FAST_TAP_IMPULSE = 0.55f

/** A bar, ring, or value that springs to its target (snaps when motion is reduced). */
@Composable
fun animateBouncy(
    target: Float,
    label: String = "bouncy",
    dampingRatio: Float = 0.48f,
    stiffness: Float = 260f,
): Float {
    val reduce = LocalFluidStyle.current.reduceMotion
    val animated by animateFloatAsState(
        target,
        if (reduce) FluidSpring.calm() else spring(dampingRatio = dampingRatio, stiffness = stiffness),
        label = label,
    )
    return if (reduce) target else animated
}

/** Observes touches without consuming them and squashes/rebounds on Salt's lively spring. */
fun Modifier.pressBounce(scaleDown: Float = 0.955f): Modifier = composed {
    if (LocalFluidStyle.current.reduceMotion) return@composed this
    val pressure = remember { Animatable(0f) }
    this
        .pointerInput(Unit) {
            coroutineScope {
                var motion: Job? = null
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    motion?.cancel()
                    motion = launch { pressure.animateTo(1f, FluidSpring.press()) }
                    val released = waitForUpOrCancellation() != null
                    motion?.cancel()
                    motion = launch {
                        if (released && pressure.value < FAST_TAP_IMPULSE) pressure.snapTo(FAST_TAP_IMPULSE)
                        pressure.animateTo(
                            0f,
                            if (released) FluidSpring.release() else spring(dampingRatio = 1f, stiffness = 800f),
                        )
                    }
                }
            }
        }
        .graphicsLayer {
            val amount = (1f - scaleDown) * pressure.value
            scaleX = 1f - amount * 1.65f
            scaleY = 1f - amount * 2.1f
            translationY = amount * 29.dp.toPx()
        }
}

/** Pressure and touch-glow state driven by press interactions. */
private class PressAnimator(private val scope: CoroutineScope) {
    val pressure = Animatable(0f)
    val glow = Animatable(0f)
    var origin = Offset.Unspecified
        private set
    private val presses = mutableListOf<PressInteraction.Press>()
    private var motionJob: Job? = null

    /** Returns true when this is the first finger down (the moment to tick haptics). */
    fun onInteraction(i: Interaction, calm: Boolean): Boolean = when (i) {
        is PressInteraction.Press -> {
            presses += i
            origin = i.pressPosition
            if (!calm) {
                motionJob?.cancel()
                motionJob = scope.launch { pressure.animateTo(1f, FluidSpring.press()) }
            }
            scope.launch { glow.animateTo(1f, tween(90)) }
            presses.size == 1
        }
        is PressInteraction.Release -> {
            presses -= i.press
            if (presses.isEmpty()) settle(released = true, calm = calm)
            false
        }
        is PressInteraction.Cancel -> {
            presses -= i.press
            if (presses.isEmpty()) settle(released = false, calm = calm)
            false
        }
        else -> false
    }

    private fun settle(released: Boolean, calm: Boolean) {
        motionJob?.cancel()
        motionJob = scope.launch {
            launch { glow.animateTo(0f, tween(250)) }
            if (calm) {
                pressure.animateTo(0f, FluidSpring.calm())
            } else {
                // Fast taps still get a visible impulse; scroll cancellation settles quietly.
                if (released && pressure.value < FAST_TAP_IMPULSE) pressure.snapTo(FAST_TAP_IMPULSE)
                pressure.animateTo(
                    0f,
                    if (released) FluidSpring.release() else spring(dampingRatio = 1f, stiffness = 800f),
                )
            }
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
                val first = a.onInteraction(i, calm = style.reduceMotion)
                if (first && haptics) {
                    currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        size = Size(p.width.toFloat(), p.height.toFloat())
        return layout(p.width, p.height) {
            p.placeWithLayer(0, 0) {
                val amount = pressDepth(size) * (animator?.pressure?.value ?: 0f)
                scaleX = 1f - amount * 1.35f
                scaleY = 1f - amount * 1.75f
                translationY = amount * 22.dp.toPx()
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
                    else -> a.onInteraction(i, calm = currentValueOf(LocalFluidStyle).reduceMotion)
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        this@FluidIndicationNode.size = size
        val a = animator
        val p = a?.pressure?.value ?: 0f
        val s = 1f - (pressDepth(size) * 0.5f) * p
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
