package app.word.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Height of the floating chrome (nav island, mini-player) that overlaps the bottom of a top-level screen. Content
 * runs edge to edge underneath it, so scrolling lists should add this to their bottom content padding.
 */
val LocalBottomChromePadding = compositionLocalOf { 0.dp }

@Immutable
data class FluidNavItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** Full height of the island; [FluidNavIsland] shrinks to [IslandCompactHeight] while content scrolls down. */
val IslandHeight = 64.dp
private val IslandCompactHeight = 52.dp
private val IndicatorInset = 5.dp

/**
 * Floating glass navigation pill. The selected-tab indicator is a lighter pill that stretches toward the new tab
 * (its leading edge on a stiff spring, the trailing edge on a soft one) and then settles. Sliding a finger across the
 * bar drags the indicator from tab to tab with a light tick at each crossing; lifting selects. [selectedIndex] may be
 * -1 when the current screen belongs to no tab.
 */
@Composable
fun FluidNavIsland(
    items: List<FluidNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onHold: ((Int) -> Unit)? = null,
) {
    val style = LocalFluidStyle.current
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val currentOnSelect by rememberUpdatedState(onSelect)
    var widthPx by remember { mutableIntStateOf(0) }
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    val target = dragIndex ?: selectedIndex
    val height by animateDpAsState(if (compact) IslandCompactHeight else IslandHeight, FluidSpring.morph(), label = "islandHeight")

    // Indicator edges in px; animated independently so the pill stretches in the direction of travel.
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    val shown = remember { Animatable(if (selectedIndex >= 0) 1f else 0f) }
    var placed by remember { mutableStateOf(false) }

    LaunchedEffect(target, widthPx, items.size) {
        if (widthPx == 0 || items.isEmpty()) return@LaunchedEffect
        launch { shown.animateTo(if (target >= 0) 1f else 0f, FluidSpring.gentle()) }
        if (target < 0) return@LaunchedEffect
        val slot = widthPx / items.size.toFloat()
        val l = target * slot
        val r = (target + 1) * slot
        if (!placed || style.reduceMotion) {
            left.snapTo(l); right.snapTo(r); placed = true
            return@LaunchedEffect
        }
        val lead = spring<Float>(dampingRatio = 0.48f, stiffness = 750f)
        val trail = spring<Float>(dampingRatio = 0.55f, stiffness = 280f)
        val movingRight = r > right.value
        coroutineScope {
            launch { left.animateTo(l, if (movingRight) trail else lead) }
            launch { right.animateTo(r, if (movingRight) lead else trail) }
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .fluidGlass(CircleShape, GlassLevel.Thin, elevation = 16.dp)
            .onSizeChanged { widthPx = it.width }
            .drawBehind {
                if (!placed || shown.value <= 0f || items.isEmpty()) return@drawBehind
                val inset = IndicatorInset.toPx()
                val slot = size.width / items.size
                val w = (right.value - left.value).coerceAtLeast(slot * 0.5f)
                // Stretch reads as width beyond one slot; squash the pill vertically to keep its "volume".
                val stretch = ((w - slot) / slot).coerceIn(0f, 1f)
                val h = (size.height - inset * 2) * (1f - 0.18f * stretch)
                val top = (size.height - h) / 2
                val a = shown.value
                val topLeft = Offset(left.value + inset, top)
                val pill = Size(w - inset * 2, h)
                val radius = CornerRadius(h / 2, h / 2)
                drawRoundRect(scheme.primary.copy(alpha = 0.16f * a), topLeft - Offset(3f, 3f), pill.copy(pill.width + 6f, pill.height + 6f), CornerRadius(h / 2 + 3f))
                drawRoundRect(scheme.primaryContainer.copy(alpha = a), topLeft, pill, radius)
                drawRoundRect(
                    Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.55f * a), scheme.primary.copy(alpha = 0.18f * a)), top, top + h),
                    topLeft, pill, radius, style = Stroke(1.dp.toPx()),
                )
            }
            .pointerSlide(
                count = items.size,
                widthPx = { widthPx },
                onSlide = { i ->
                    if (i != dragIndex) {
                        dragIndex = i
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                },
                onRelease = { i ->
                    dragIndex = null
                    if (i != null) currentOnSelect(i)
                },
            ),
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
            items.forEachIndexed { i, item ->
                NavIslandItem(
                    item = item,
                    selected = i == target,
                    compact = compact,
                    onClick = { currentOnSelect(i) },
                    onHold = onHold?.let { hold -> { hold(i) } },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

/** Horizontal slide across the bar: reports the slot under the finger while dragging and on lift. */
private fun Modifier.pointerSlide(
    count: Int,
    widthPx: () -> Int,
    onSlide: (Int) -> Unit,
    onRelease: (Int?) -> Unit,
): Modifier = pointerInput(count) {
    fun indexAt(x: Float): Int {
        val w = widthPx().takeIf { it > 0 } ?: return 0
        return (x / (w / count.toFloat())).toInt().coerceIn(0, count - 1)
    }
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            ?: return@awaitEachGesture
        var last = indexAt(slop.position.x)
        onSlide(last)
        val completed = horizontalDrag(slop.id) { change ->
            change.consume()
            last = indexAt(change.position.x)
            onSlide(last)
        }
        onRelease(if (completed) last else null)
    }
}

@Composable
private fun NavIslandItem(
    item: FluidNavItem,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val calm = LocalFluidStyle.current.reduceMotion
    val tint by animateColorAsState(
        if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        FluidSpring.gentle(),
        label = "navTint",
    )
    // The icon pops (squeezes then overshoots back) each time it becomes selected.
    val pop = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected && !wasSelected && !calm) {
            pop.snapTo(0.70f)
            pop.animateTo(1f, FluidSpring.release())
        }
        wasSelected = selected
    }
    val source = remember { MutableInteractionSource() }
    Column(
        modifier
            .semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onHold, onLongClickLabel = "Quick actions", role = Role.Tab, interactionSource = source, indication = null)
            .fluidPress(source),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (selected) item.selectedIcon else item.icon,
            contentDescription = if (compact) item.label else null,
            tint = tint,
            modifier = Modifier.size(24.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                translationY = -3.dp.toPx() * (1f - pop.value).coerceAtLeast(0f)
            },
        )
        AnimatedVisibility(
            visible = !compact,
            enter = fadeIn(FluidSpring.gentle()) + expandVertically(FluidSpring.morph()),
            exit = fadeOut(FluidSpring.calm()) + shrinkVertically(FluidSpring.morph()),
        ) {
            Text(
                item.label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Light as signal: a rounded progress track whose fill ends in a soft glowing "comet" head. Use for playback and
 * plan progress anywhere a plain linear indicator would sit.
 */
@Composable
fun LuminousProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    thickness: Dp = 4.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
) {
    Canvas(modifier.fillMaxWidth().height(thickness * 3)) {
        // An explicit, thinner height on the modifier wins over the default thickness.
        val t = minOf(thickness.toPx(), size.height)
        val y = size.height / 2
        val p = progress().coerceIn(0f, 1f)
        drawLine(trackColor, Offset(t / 2, y), Offset(size.width - t / 2, y), t, StrokeCap.Round)
        if (p <= 0f) return@Canvas
        val head = t / 2 + (size.width - t) * p
        drawLine(
            Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color), 0f, head),
            Offset(t / 2, y), Offset(head, y), t, StrokeCap.Round,
        )
        val glow = t * 2.6f
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent), Offset(head, y), glow), glow, Offset(head, y))
        drawCircle(Color.White.copy(alpha = 0.85f), t * 0.42f, Offset(head, y))
    }
}
