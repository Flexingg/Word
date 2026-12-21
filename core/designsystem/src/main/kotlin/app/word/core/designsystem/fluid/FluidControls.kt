package app.word.core.designsystem.fluid

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalFluidStyle
import app.word.core.designsystem.LuminousProgress
import app.word.core.designsystem.fluidPress
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.material3.OutlinedTextField as M3OutlinedTextField

/*
 * Fluid controls: drop-in replacements for Material's switch, slider, segmented row, linear progress and text field,
 * built around flexible feedback (things stretch while held and overshoot when let go) and light as signal.
 */

@Composable
private fun source(given: MutableInteractionSource?) = given ?: remember { MutableInteractionSource() }

// ----- switch -----------------------------------------------------------------------------------------------------

/**
 * A pill switch whose thumb stretches toward its travel while pressed, then springs across with a small overshoot;
 * a light toggle haptic confirms each change. Same parameters as Material's Switch (thumbContent is not drawn).
 */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val s = source(interactionSource)
    val scheme = MaterialTheme.colorScheme
    val calm = LocalFluidStyle.current.reduceMotion
    val haptics = LocalHapticFeedback.current
    val pressed by s.collectIsPressedAsState()
    val position = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { position.animateTo(if (checked) 1f else 0f, if (calm) FluidSpring.calm() else FluidSpring.release()) }
    val stretch by animateFloatAsState(if (pressed && !calm) 1f else 0f, FluidSpring.press(), label = "switchStretch")
    val track by animateColorAsState(if (checked) scheme.primary else scheme.surfaceContainerHighest, FluidSpring.gentle(), label = "switchTrack")
    val thumb by animateColorAsState(if (checked) scheme.onPrimary else scheme.outline, FluidSpring.gentle(), label = "switchThumb")
    val outline by animateColorAsState(if (checked) scheme.primary else scheme.outline, FluidSpring.gentle(), label = "switchOutline")
    val toggle = if (onCheckedChange != null) {
        Modifier.toggleable(checked, s, indication = null, enabled = enabled, role = Role.Switch) {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onCheckedChange(it)
        }
    } else Modifier
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .then(toggle)
            .alpha(if (enabled) 1f else 0.38f)
            .size(52.dp, 32.dp)
            .drawBehind {
                val r = size.height / 2
                drawRoundRect(track, cornerRadius = CornerRadius(r))
                drawRoundRect(outline, cornerRadius = CornerRadius(r), style = Stroke(2.dp.toPx()))
                // Thumb grows when on and stretches while held, leaning away from the side it rests on.
                val p = position.value
                val d = (16.dp.toPx() + 8.dp.toPx() * p.coerceIn(0f, 1f)) + 4.dp.toPx() * stretch
                val w = d * (1f + 0.28f * stretch)
                val cx = (16.dp.toPx() + 20.dp.toPx() * p) + (w - d) / 2 * (if (p < 0.5f) 1f else -1f)
                drawRoundRect(thumb, Offset(cx - w / 2, size.height / 2 - d / 2), Size(w, d), CornerRadius(d / 2))
            },
    )
}

// ----- slider -----------------------------------------------------------------------------------------------------

/**
 * A luminous slider: a thick rounded track that swells under the finger, filled with a glowing comet head. Drag or
 * tap anywhere on it; with [steps] it snaps and ticks at each detent. Same parameters as Material's Slider.
 */
@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val onChange by rememberUpdatedState(onValueChange)
    val onFinished by rememberUpdatedState(onValueChangeFinished)
    var width by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (active) 14.dp else 8.dp, FluidSpring.release(), label = "sliderThickness")
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val shown by animateFloatAsState(fraction, if (active) spring(stiffness = 3000f) else FluidSpring.morph(), label = "sliderValue")

    fun snapped(f: Float): Float = if (steps > 0) (f * (steps + 1)).roundToInt() / (steps + 1).toFloat() else f
    fun valueAt(x: Float): Float =
        valueRange.start + snapped((x / width.coerceAtLeast(1)).coerceIn(0f, 1f)) * span

    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .onSizeChanged { width = it.width }
            .progressSemantics(value, valueRange, steps)
            .semantics {
                if (enabled) setProgress { target ->
                    val f = snapped(((target - valueRange.start) / span).coerceIn(0f, 1f))
                    onChange(valueRange.start + f * span); onFinished?.invoke(); true
                }
            }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(valueRange, steps) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        active = true
                        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                        if (slop == null) {
                            // A tap (not a scroll that took the gesture) sets the value where it landed.
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && !up.pressed && !up.isConsumed) {
                                onChange(valueAt(down.position.x)); onFinished?.invoke()
                            }
                            active = false
                            return@awaitEachGesture
                        }
                        var last = valueAt(slop.position.x)
                        onChange(last)
                        horizontalDrag(slop.id) { c ->
                            c.consume()
                            val v = valueAt(c.position.x)
                            if (v != last) {
                                if (steps > 0) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                last = v
                                onChange(v)
                            }
                        }
                        active = false
                        onFinished?.invoke()
                    }
                },
            )
            .drawBehind {
                val t = thickness.toPx()
                val y = size.height / 2
                val radius = CornerRadius(t / 2)
                drawRoundRect(scheme.onSurface.copy(alpha = 0.10f), Offset(0f, y - t / 2), Size(size.width, t), radius)
                if (steps > 0) {
                    for (i in 1..steps) {
                        val x = size.width * i / (steps + 1)
                        drawCircle(scheme.onSurface.copy(alpha = 0.25f), 1.5.dp.toPx(), Offset(x, y))
                    }
                }
                val head = (size.width * shown).coerceAtLeast(t)
                drawRoundRect(
                    Brush.horizontalGradient(listOf(scheme.primary.copy(alpha = 0.6f), scheme.primary), 0f, head),
                    Offset(0f, y - t / 2), Size(head, t), radius,
                )
                val glow = t * (if (active) 2.4f else 1.8f)
                drawCircle(Brush.radialGradient(listOf(scheme.primary.copy(alpha = 0.45f), Color.Transparent), Offset(head - t / 2, y), glow), glow, Offset(head - t / 2, y))
                drawCircle(scheme.onPrimary, t * 0.32f, Offset(head - t / 2, y))
            },
    )
}

// ----- segmented row ----------------------------------------------------------------------------------------------

/** Scope for [SegmentedButton]s inside a fluid [SingleChoiceSegmentedButtonRow]. */
@Stable
class FluidSegmentedRowScope internal constructor(rowScope: RowScope) : RowScope by rowScope {
    internal var nextIndex = 0
    internal var selected by mutableIntStateOf(-1)
    internal val bounds = mutableStateMapOf<Int, Pair<Float, Float>>()
}

/**
 * A pill of options with one sliding indicator that stretches toward the newly picked option and settles, instead
 * of each segment changing colour on its own. Same call shape as Material's row.
 */
@Composable
fun SingleChoiceSegmentedButtonRow(modifier: Modifier = Modifier, content: @Composable FluidSegmentedRowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val calm = LocalFluidStyle.current.reduceMotion
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    Row(
        modifier
            .heightIn(min = 48.dp)
            .drawBehind {
                drawRoundRect(scheme.surfaceContainerHigh, cornerRadius = CornerRadius(size.height / 2))
                if (!placed) return@drawBehind
                val inset = 4.dp.toPx()
                val h = size.height - inset * 2
                val w = right.value - left.value
                drawRoundRect(scheme.primaryContainer, Offset(left.value + inset, inset), Size(w - inset * 2, h), CornerRadius(h / 2))
                drawRoundRect(
                    scheme.primary.copy(alpha = 0.42f), Offset(left.value + inset, inset), Size(w - inset * 2, h),
                    CornerRadius(h / 2), style = Stroke(1.dp.toPx()),
                )
            }
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val s = remember(this) { FluidSegmentedRowScope(this) }
        s.content()
        val target = s.bounds[s.selected]
        LaunchedEffect(target) {
            val (l, r) = target ?: return@LaunchedEffect
            if (!placed || calm) { left.snapTo(l); right.snapTo(r); placed = true; return@LaunchedEffect }
            val movingRight = r > right.value
            val lead = spring<Float>(dampingRatio = 0.48f, stiffness = 750f)
            val trail = spring<Float>(dampingRatio = 0.55f, stiffness = 280f)
            coroutineScope {
                launch { left.animateTo(l, if (movingRight) trail else lead) }
                launch { right.animateTo(r, if (movingRight) lead else trail) }
            }
        }
    }
}

/** One option of a fluid segmented row. [shape] and [icon] are accepted for Material compatibility and not drawn. */
@Composable
fun FluidSegmentedRowScope.SegmentedButton(
    selected: Boolean,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: @Composable () -> Unit = {},
    label: @Composable () -> Unit,
) {
    val index = remember { nextIndex++ }
    if (selected) SideEffect { this.selected = index }
    val scheme = MaterialTheme.colorScheme
    val tint by animateColorAsState(if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant, FluidSpring.gentle(), label = "segmentTint")
    val s = remember { MutableInteractionSource() }
    Box(
        modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .onPlaced { c -> bounds[index] = c.positionInParent().x to c.positionInParent().x + c.size.width }
            .selectable(selected, s, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .fluidPress(s)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { label() }
        }
    }
}

// ----- progress ---------------------------------------------------------------------------------------------------

/** Material's linear progress as a luminous comet line that glides to each new value. */
@Composable
fun LinearProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(progress().coerceIn(0f, 1f), FluidSpring.morph(), label = "progress")
    LuminousProgress(progress = { shown }, modifier = modifier)
}

/** Organic wavy progress bar matching Salt's expressive progress indicators. */
@Composable
fun LinearWavyProgressIndicator(progress: () -> Float, modifier: Modifier = Modifier) {
    app.word.core.designsystem.WavyLinearProgress(
        progress = progress(),
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.fillMaxWidth(),
    )
}

// ----- text fields ------------------------------------------------------------------------------------------------

/**
 * Material's OutlinedTextField as a filled, softly rounded field with no resting outline; focus draws an accent
 * contour. Same parameters.
 */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = RoundedCornerShape(FluidRadius.md),
    colors: TextFieldColors = fluidTextFieldColors(),
) {
    M3OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = interactionSource,
        shape = shape,
        colors = colors,
    )
}

@Composable
fun fluidTextFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surfaceContainerHigh,
        unfocusedContainerColor = scheme.surfaceContainerHigh,
        disabledContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.6f),
        errorContainerColor = scheme.surfaceContainerHigh,
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        cursorColor = scheme.primary,
    )
}
