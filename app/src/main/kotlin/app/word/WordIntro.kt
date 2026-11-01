package app.word

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.WordTheme
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one launch animation. The system splash is a plain teal frame (no icon), identical to this intro's first frame,
 * so nothing visibly hands over. From there, in one continuous motion: light pools in, the glass orb condenses, the
 * flowing W draws itself with a glowing tip, a single ripple runs out as it completes, the mark glides up while "Word"
 * rises in beneath it, and the layer dissolves into the app. Stages overlap, so no step waits for the last to stop.
 *
 * Tap to skip (it dissolves rather than cutting). Skipped entirely with reduced motion. The mark matches the launcher
 * icon; both come from the path and colours in tools/icon/make_icon.py.
 */
@Composable
fun WordIntro(onDone: () -> Unit) {
    if (WordTheme.fluid.reduceMotion) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    val light = remember { Animatable(0f) }
    val orb = remember { Animatable(0f) }
    val draw = remember { Animatable(0f) }
    val glow = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    val settle = remember { Animatable(0f) }
    val letters = remember { List(WORD.length) { Animatable(0f) } }
    val exit = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dissolve: suspend (Int) -> Unit = { ms ->
        if (!exit.isRunning && exit.value == 0f) {
            exit.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
            onDone()
        }
    }

    LaunchedEffect(Unit) {
        launch { light.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) }
        // Soft condensing, a touch of give at the end rather than a bounce.
        launch { delay(40); orb.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 140f)) }
        // The stroke accelerates in and eases out like a brush; the glow follows a beat behind.
        launch { delay(120); draw.animateTo(1f, tween(700, easing = BRUSH)) }
        launch { delay(190); glow.animateTo(1f, tween(700, easing = BRUSH)) }
        launch { delay(700); ripple.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) }
        // The mark starts gliding up while the last of the stroke is still drawing.
        delay(640)
        launch { settle.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 110f)) }
        delay(140)
        letters.mapIndexed { i, a ->
            async {
                delay(i * 55L)
                a.animateTo(1f, spring(dampingRatio = 0.74f, stiffness = 260f))
            }
        }.awaitAll()
        delay(260)
        dissolve(420)
    }

    val flow = remember { PathParser().parsePathString(FLOW).toPath() }
    val measure = remember { PathMeasure().apply { setPath(flow, false) } }
    val length = remember { measure.length }
    val strokeSeg = remember { Path() }
    val glowSeg = remember { Path() }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value }
            // Brand colours, not the (possibly dynamic) theme, so it matches the system splash frame exactly.
            .background(INTRO_BG)
            .drawBehind {
                // A pool of lighter teal above the centre, matching the launcher icon's gradient.
                val r = maxOf(size.width, size.height) * 0.7f
                val c = Offset(size.width / 2, size.height * 0.4f)
                drawCircle(Brush.radialGradient(listOf(INTRO_LIGHT.copy(alpha = light.value), Color.Transparent), c, r), r, c)
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch { dissolve(240) }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier.size(288.dp).graphicsLayer {
                val s = lerp(1f, 0.62f, settle.value) * (1f + 0.06f * exit.value)
                scaleX = s
                scaleY = s
                translationY = -70.dp.toPx() * settle.value
            },
        ) {
            // Draw in the icon's 108-unit space.
            scale(size.minDimension / 108f, pivot = Offset.Zero) {
                drawOrb(orb.value)
                drawRipple(ripple.value)
                trim(measure, length * glow.value, glowSeg)
                drawGlow(glowSeg)
                trim(measure, length * draw.value, strokeSeg)
                if (draw.value > 0f) drawPath(strokeSeg, STROKE_BRUSH, style = flowStroke(6f))
                drawTip(measure.getPosition(length * draw.value), draw.value)
            }
        }
        Row(Modifier.offset(y = 72.dp)) {
            WORD.forEachIndexed { i, ch ->
                val p = letters[i].value
                Text(
                    ch.toString(),
                    fontFamily = ScriptureFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 56.sp,
                    color = PARCHMENT,
                    modifier = Modifier.graphicsLayer {
                        alpha = p.coerceIn(0f, 1f)
                        translationY = 18.dp.toPx() * (1f - p)
                        val s = 0.94f + 0.06f * p
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
    }
}

private fun trim(measure: PathMeasure, to: Float, into: Path) {
    into.reset()
    if (to > 0f) measure.getSegment(0f, to, into, true)
}

private fun DrawScope.drawOrb(p: Float) {
    if (p <= 0f) return
    val a = p.coerceIn(0f, 1f)
    withTransform({ scale(lerp(1.18f, 1f, p), pivot = CENTER) }) {
        drawCircle(GLASS_BRUSH, radius = 30f, center = CENTER, alpha = a)
        drawCircle(RING_BRUSH, radius = 29.4f, center = CENTER, alpha = a, style = Stroke(1.2f))
    }
}

private fun DrawScope.drawRipple(p: Float) {
    if (p <= 0f || p >= 1f) return
    val fade = (1f - p) * (1f - p)
    drawCircle(AQUA, radius = 30f * (1f + 0.55f * p), center = CENTER, alpha = 0.7f * fade, style = Stroke(0.9f))
}

private fun DrawScope.drawGlow(seg: Path) {
    // Same three faint bands as the launcher icon, so the finished frame matches it.
    drawPath(seg, GOLD_LIGHT, alpha = 0.06f, style = flowStroke(14f))
    drawPath(seg, GOLD_LIGHT, alpha = 0.10f, style = flowStroke(11f))
    drawPath(seg, GOLD_LIGHT, alpha = 0.16f, style = flowStroke(8.5f))
}

/** A soft light at the tip of the drawing stroke, there only while it moves. */
private fun DrawScope.drawTip(at: Offset, p: Float) {
    val a = sin(PI * p).toFloat().coerceAtLeast(0f)
    if (a <= 0.01f) return
    drawCircle(Brush.radialGradient(listOf(GOLD_LIGHT.copy(alpha = 0.55f * a), Color.Transparent), at, 9f), 9f, at)
}

private fun flowStroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private const val WORD = "Word"

/** The mark's flowing W, in the 108-unit icon space (same as FLOW in tools/icon/make_icon.py). */
private const val FLOW = "M32,45 C35.5,45 37,48.5 38.5,53 L43,66 Q45,71 47,66 L51.8,52.5 Q54,47 56.2,52.5 " +
    "L61,66 Q63,71 65,66 L69.5,53 C71,48.5 72.5,45 76,45"
private val CENTER = Offset(54f, 54f)
private val BRUSH = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

private val INTRO_BG = Color(0xFF0B464B)
private val INTRO_LIGHT = Color(0xFF16666D)
private val AQUA = Color(0xFFBFEFF1)
private val PARCHMENT = Color(0xFFFBF8F1)
private val GOLD_LIGHT = Color(0xFFF7CB5E)

private val STROKE_BRUSH = Brush.linearGradient(
    0f to GOLD_LIGHT, 0.55f to PARCHMENT, 1f to AQUA,
    start = Offset(32f, 0f), end = Offset(76f, 0f),
)
private val GLASS_BRUSH = Brush.radialGradient(
    listOf(Color(0x38FFFFFF), Color(0x0AFFFFFF)), center = Offset(46f, 42f), radius = 48f,
)
private val RING_BRUSH = Brush.linearGradient(
    0f to Color(0xF2FFFFFF), 0.5f to Color(0x33FFFFFF), 1f to Color(0x999FE3E6),
    start = Offset(54f, 24f), end = Offset(64f, 84f),
)
