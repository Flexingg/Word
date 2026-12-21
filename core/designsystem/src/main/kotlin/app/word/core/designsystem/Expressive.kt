package app.word.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Material 3 Expressive building blocks adapted from Salt: organic morphing shapes (flower, clover, cookie, sunny),
 * colourful tonal panels with corner motifs, wavy progress bars, expressive icon badges, and springy connected buttons.
 */

private const val BLOB_SAMPLES = 96

/** Shapes from the Material expressive shape library, described as a polar radius around the centre. */
enum class BlobShape(private val radius: (Double) -> Double) {
    COOKIE9({ 1 + 0.06 * cos(9 * it) }),
    CLOVER4({ 1 + 0.14 * cos(4 * it) }),
    FLOWER8({ 1 + 0.09 * cos(8 * it) }),
    SUNNY12({ 1 + 0.045 * cos(12 * it) }),
    PENTAGON({ 1 + 0.07 * cos(5 * it) }),
    CIRCLE({ 1.0 }),
    SQUIRCLE({ val c = abs(cos(it)); val s = abs(sin(it)); 0.94 / (c.pow(4) + s.pow(4)).pow(0.25) });

    fun radii(): FloatArray = FloatArray(BLOB_SAMPLES) { radius(it.toDouble() / BLOB_SAMPLES * 2 * PI).toFloat() }
}

/** Morphs between shapes on a slow spatial spring and spins gently. */
@Stable
class MorphState(initial: BlobShape) {
    private var from by mutableStateOf(initial.radii())
    private var to by mutableStateOf(initial.radii())
    val progress = Animatable(1f)
    val rotation = Animatable(0f)
    var shape = initial
        private set

    fun current(): FloatArray {
        val p = progress.value
        val a = from
        val b = to
        return FloatArray(BLOB_SAMPLES) { a[it] + (b[it] - a[it]) * p }
    }

    suspend fun morphTo(target: BlobShape, spinDegrees: Float, reduce: Boolean) {
        val now = current()
        shape = target
        from = now
        to = target.radii()
        if (reduce) {
            progress.snapTo(1f)
            return
        }
        progress.snapTo(0f)
        coroutineScope {
            launch { progress.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 200f)) }
            launch { rotation.animateTo(rotation.value + spinDegrees, spring(dampingRatio = 0.55f, stiffness = 340f)) }
        }
    }
}

@Composable
fun rememberMorphState(shape: BlobShape, spinDegrees: Float = 60f): MorphState {
    val reduce = LocalFluidStyle.current.reduceMotion
    val state = remember { MorphState(shape) }
    LaunchedEffect(shape) { if (shape != state.shape) state.morphTo(shape, spinDegrees, reduce) }
    return state
}

/** The outline of [radii] as a smooth closed cubic path. */
fun blobPath(radii: FloatArray, rotationDegrees: Float, radius: Float, center: Offset): Path {
    val n = radii.size
    val rot = rotationDegrees / 180f * PI.toFloat()
    val xs = FloatArray(n)
    val ys = FloatArray(n)
    for (i in 0 until n) {
        val a = i.toFloat() / n * 2f * PI.toFloat() + rot
        xs[i] = center.x + cos(a) * radii[i] * radius
        ys[i] = center.y + sin(a) * radii[i] * radius
    }
    return Path().apply {
        moveTo(xs[0], ys[0])
        for (i in 0 until n) {
            val i0 = (i - 1 + n) % n
            val i2 = (i + 1) % n
            val i3 = (i + 2) % n
            cubicTo(
                xs[i] + (xs[i2] - xs[i0]) / 6f, ys[i] + (ys[i2] - ys[i0]) / 6f,
                xs[i2] - (xs[i3] - xs[i]) / 6f, ys[i2] - (ys[i3] - ys[i]) / 6f,
                xs[i2], ys[i2],
            )
        }
        close()
    }
}

fun DrawScope.drawBlob(radii: FloatArray, rotationDegrees: Float, color: Color, radius: Float, center: Offset = this.center) {
    drawPath(blobPath(radii, rotationDegrees, radius, center), color)
}

@Composable
fun MorphingBlob(shape: BlobShape, color: Color, modifier: Modifier = Modifier, spinDegrees: Float = 60f, fill: Float = 0.9f) {
    val state = rememberMorphState(shape, spinDegrees)
    Canvas(modifier) { drawBlob(state.current(), state.rotation.value, color, min(size.width, size.height) / 2f * fill) }
}

private class BlobOutlineShape(shape: BlobShape, private val divisor: Float) : Shape {
    private val radii = shape.radii()
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(blobPath(radii, 0f, size.minDimension / divisor, Offset(size.width / 2f, size.height / 2f)))
}

val FlowerShape: Shape = BlobOutlineShape(BlobShape.FLOWER8, 2.18f)
val CloverShape: Shape = BlobOutlineShape(BlobShape.CLOVER4, 2.28f)
val CookieShape: Shape = BlobOutlineShape(BlobShape.COOKIE9, 2.12f)

/** Soft organic shape tucked into the bottom-right corner of a featured panel. */
fun Modifier.cornerMotif(accent: Color, motif: BlobShape, alpha: Float = 0.11f): Modifier = drawWithCache {
    val radius = minOf(size.height * 0.74f, size.width * 0.37f)
    val path = blobPath(motif.radii(), 18f, radius, Offset(size.width - radius * 0.16f, size.height * 0.9f))
    onDrawBehind { drawPath(path, accent.copy(alpha = alpha)) }
}

/** Tonal surface tinted toward [accent]; featured panels use extraLarge corners and a corner motif. */
@Composable
fun Modifier.wordPanel(
    accent: Color = MaterialTheme.colorScheme.primary,
    featured: Boolean = false,
    motif: BlobShape = BlobShape.FLOWER8,
): Modifier {
    val base = MaterialTheme.colorScheme.surfaceContainer
    val panel = clip(if (featured) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large)
        .background(lerp(base, accent, if (featured) 0.14f else 0.055f))
    return if (featured) panel.cornerMotif(accent, motif) else panel
}

/** Expressive sculpted badge holding a single icon. */
@Composable
fun ExpressiveIconBadge(
    icon: ImageVector,
    tint: Color,
    containerColor: Color,
    shape: Shape = FlowerShape,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.size(size).clip(shape).background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Wavy linear progress indicator that animates with Salt's bouncy spring and tapers neatly into the track. */
@Composable
fun WavyLinearProgress(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.13f),
    height: Dp = 12.dp,
    amplitude: Dp = 2.8.dp,
    wavelength: Dp = 22.dp,
    stroke: Dp = 4.dp,
) {
    val target = progress.coerceIn(0f, 1f)
    val animated = animateBouncy(target, label = "wavy_progress")
    Canvas(modifier.height(height).progressSemantics(target)) {
        if (size.minDimension <= 0f) return@Canvas
        val sw = min(stroke.toPx(), size.minDimension * 0.5f)
        val left = sw / 2f
        val right = size.width - left
        val y = size.height / 2f
        val length = (right - left) * animated.coerceIn(0f, 1f)
        val start = if (length > 0f) left + length + sw + 3.dp.toPx() else left
        if (start < right) drawLine(trackColor, Offset(start, y), Offset(right, y), sw, StrokeCap.Round)
        if (length <= 0f) return@Canvas
        val wave = wavelength.toPx().coerceAtLeast(1f)
        val amp = min(amplitude.toPx(), y - left)
        val steps = ceil(length * 16f / wave).toInt().coerceAtLeast(1)
        val path = Path().apply {
            moveTo(left, y)
            for (i in 1..steps) {
                val x = length * i / steps
                val fade = min(1f, min(x, length - x) * 4f / wave)
                lineTo(left + x, y - amp * fade * sin(x * 2f * PI / wave).toFloat())
            }
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * Material 3 Expressive connected button group: outer corners round to 22dp, inner seams stay crisp at 6dp,
 * the active option morphs into a full pill, and pressing expands the active button on a bouncy spring.
 */
@Composable
fun <T> ConnectedSegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemContent: @Composable (T, String, Boolean) -> Unit = { _, label, isSelected ->
        val cs = MaterialTheme.colorScheme
        Text(
            label,
            color = if (isSelected) cs.onPrimary else cs.onSurface,
            fontSize = 13.5.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    },
) {
    val cs = MaterialTheme.colorScheme
    val reduce = LocalFluidStyle.current.reduceMotion
    var pressedIndex by remember { mutableIntStateOf(-1) }
    val outer = 22.dp
    val inner = 6.dp
    Row(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, (value, label) ->
            val isSelected = value == selected
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            LaunchedEffect(pressed) {
                pressedIndex = if (pressed) i else if (pressedIndex == i) -1 else pressedIndex
            }
            val targetWeight = when {
                reduce -> 1f
                pressedIndex == i -> 1.35f
                pressedIndex >= 0 -> 0.88f
                else -> 1f
            }
            val weight by animateFloatAsState(
                targetWeight,
                if (reduce) FluidSpring.calm() else FluidSpring.release(),
                label = "conn_weight",
            )
            val startR by animateDpAsState(
                if (isSelected || i == 0 || pressed) outer else inner,
                if (reduce) FluidSpring.calm() else FluidSpring.morph(),
                label = "conn_start",
            )
            val endR by animateDpAsState(
                if (isSelected || i == options.lastIndex || pressed) outer else inner,
                if (reduce) FluidSpring.calm() else FluidSpring.morph(),
                label = "conn_end",
            )
            val bg by animateColorAsState(
                if (isSelected) cs.primary else cs.surfaceContainerHigh,
                FluidSpring.gentle(),
                label = "conn_bg",
            )
            val shape = RoundedCornerShape(topStart = startR, bottomStart = startR, topEnd = endR, bottomEnd = endR)
            Box(
                Modifier
                    .weight(weight)
                    .heightIn(min = 44.dp)
                    .pressBounce(0.94f)
                    .clip(shape)
                    .background(bg)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = isSelected
                    }
                    .clickable(interactionSource = source, indication = null) { onSelect(value) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                itemContent(value, label, isSelected)
            }
        }
    }
}
