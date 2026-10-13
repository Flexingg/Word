package app.word

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.designsystem.ScriptureFontFamily
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start intro that picks up exactly where the system splash ends (same mark, same size, same centre):
 * the mark springs up and shrinks, "Word" bounces in letter by letter, then the whole layer swells and fades
 * to reveal the app. Tap anywhere to skip.
 */
@Composable
fun WordIntro(onDone: () -> Unit) {
    val markScale = remember { Animatable(1f) }
    val markLift = remember { Animatable(0f) }
    val letters = remember { List(WORD.length) { Animatable(0f) } }
    val exit = remember { Animatable(0f) }
    // Brand colours, not the (possibly dynamic) theme, so the hand-off from the system splash is seamless.
    val dark = isSystemInDarkTheme()

    LaunchedEffect(Unit) {
        val bouncy = spring<Float>(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)
        launch { markScale.animateTo(0.62f, bouncy) }
        launch { markLift.animateTo(1f, bouncy) }
        delay(120)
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
            .background(if (dark) INTRO_BG_DARK else INTRO_BG_LIGHT)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.word_mark),
            contentDescription = null,
            modifier = Modifier
                .size(288.dp)
                .graphicsLayer {
                    scaleX = markScale.value
                    scaleY = markScale.value
                    translationY = -70.dp.toPx() * markLift.value
                },
        )
        Row(Modifier.offset(y = 72.dp)) {
            WORD.forEachIndexed { i, ch ->
                val p = letters[i].value
                Text(
                    ch.toString(),
                    fontFamily = ScriptureFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 56.sp,
                    color = if (dark) PARCHMENT else TEAL,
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
private val INTRO_BG_LIGHT = Color(0xFFFBF8F1)
private val INTRO_BG_DARK = Color(0xFF141311)
private val TEAL = Color(0xFF0F5C62)
private val PARCHMENT = Color(0xFFFBF8F1)
