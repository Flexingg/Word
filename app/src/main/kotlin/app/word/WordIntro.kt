package app.word

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.WordTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start intro that picks up exactly where the system splash ends (same mark, size, centre and teal): light pools
 * in from above, a ripple runs out of the orb as it rises and settles smaller, "Word" bounces in letter by letter,
 * then the whole layer swells and fades to reveal the app. Tap anywhere to skip; skipped with reduced motion.
 */
@Composable
fun WordIntro(onDone: () -> Unit) {
    if (WordTheme.fluid.reduceMotion) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    val markScale = remember { Animatable(1f) }
    val markLift = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    val light = remember { Animatable(0f) }
    val letters = remember { List(WORD.length) { Animatable(0f) } }
    val exit = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val bouncy = spring<Float>(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)
        launch { light.animateTo(1f, tween(900)) }
        launch { ripple.animateTo(1f, tween(1100, easing = LinearOutSlowInEasing)) }
        launch { markScale.animateTo(0.62f, bouncy) }
        launch { markLift.animateTo(1f, bouncy) }
        delay(160)
        letters.mapIndexed { i, a ->
            async {
                delay(i * 70L)
                a.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium))
            }
        }.awaitAll()
        delay(280)
        exit.animateTo(1f, tween(280))
        onDone()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - exit.value
                scaleX = 1f + 0.08f * exit.value
                scaleY = 1f + 0.08f * exit.value
            }
            // Brand colours, not the (possibly dynamic) theme, so the hand-off from the system splash is seamless.
            .background(INTRO_BG)
            .drawBehind {
                // A pool of lighter teal above the centre, matching the launcher icon's gradient.
                val r = maxOf(size.width, size.height) * 0.7f
                val c = Offset(size.width / 2, size.height * 0.4f)
                drawCircle(Brush.radialGradient(listOf(INTRO_LIGHT.copy(alpha = light.value), Color.Transparent), c, r), r, c)
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        val markLayer = Modifier.size(288.dp).graphicsLayer {
            scaleX = markScale.value
            scaleY = markScale.value
            translationY = -70.dp.toPx() * markLift.value
        }
        // The ripple runs out of the orb (radius 30 of the mark's 108 units) and fades.
        Canvas(markLayer) {
            val p = ripple.value
            val orb = size.minDimension * 30f / 108f
            drawCircle(
                color = AQUA.copy(alpha = 0.7f * (1f - p)),
                radius = orb * (1f + 0.7f * p),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Image(painterResource(R.drawable.word_mark), contentDescription = null, modifier = markLayer)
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
                        scaleX = p
                        scaleY = p
                        translationY = 28.dp.toPx() * (1f - p)
                        rotationZ = -14f * (1f - p)
                    },
                )
            }
        }
    }
}

private const val WORD = "Word"
private val INTRO_BG = Color(0xFF0B464B)
private val INTRO_LIGHT = Color(0xFF16666D)
private val AQUA = Color(0xFFBFEFF1)
private val PARCHMENT = Color(0xFFFBF8F1)
