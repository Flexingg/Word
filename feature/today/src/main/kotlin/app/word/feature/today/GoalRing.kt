package app.word.feature.today

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.wordPanel
import app.word.core.model.habit.GoalProgress
import app.word.core.model.habit.GoalType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private fun animationsEnabled(context: android.content.Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
        .getOrDefault(1f) != 0f

private fun unitWord(type: GoalType, n: Int): String = when (type) {
    GoalType.MINUTES -> "min"
    GoalType.CHAPTERS -> if (n == 1) "chapter" else "chapters"
    GoalType.PLAN -> if (n == 1) "reading" else "readings"
}

private fun encouragement(goal: GoalProgress): String {
    if (goal.met) return "Goal met - well done"
    if (goal.target <= 0) return "Nothing is scheduled for today"
    val left = (goal.target - goal.current).coerceAtLeast(0)
    if (goal.current == 0) {
        return when (goal.type) {
            GoalType.MINUTES -> "A few quiet minutes is a lovely start"
            GoalType.CHAPTERS -> "One chapter at a time"
            GoalType.PLAN -> "Today's reading is waiting for you"
        }
    }
    return when (goal.type) {
        GoalType.MINUTES -> if (left == 1) "1 minute to go" else "$left minutes to go"
        GoalType.CHAPTERS -> if (left == 1) "1 chapter to go" else "$left chapters to go"
        GoalType.PLAN -> if (left == 1) "1 reading to go" else "$left readings to go"
    }
}

/** The daily goal ring; celebrates once when the goal flips from not met to met while it is on screen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GoalRingCard(goal: GoalProgress, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val animate = remember { animationsEnabled(context) }
    val scheme = MaterialTheme.colorScheme

    val shown = remember { Animatable(0f) }
    // Lively spring fill matching Salt's expressive progress indicators.
    LaunchedEffect(goal.fraction) {
        if (animate) shown.animateTo(goal.fraction, spring(dampingRatio = 0.45f, stiffness = 220f))
        else shown.snapTo(goal.fraction)
    }

    val pulse = remember { Animatable(1f) }
    val burst = remember { Animatable(0f) }
    var previousMet by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(goal.met) {
        val prev = previousMet
        previousMet = goal.met
        if (prev == false && goal.met && animate) {
            coroutineScope {
                launch {
                    burst.snapTo(0.001f)
                    burst.animateTo(1f, tween(1400))
                    burst.snapTo(0f)
                }
                launch {
                    pulse.animateTo(1.10f, FluidSpring.press())
                    pulse.animateTo(1f, FluidSpring.release())
                }
            }
        }
    }

    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
    val description = "Daily goal: ${goal.current} of ${goal.target} ${unitWord(goal.type, goal.target)}. ${encouragement(goal)}"

    Card(
        modifier = modifier.fillMaxWidth().wordPanel(scheme.primary, featured = true, motif = BlobShape.SUNNY12),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Today's goal", style = MaterialTheme.typography.titleMedium, color = scheme.primary)
            Box(
                Modifier.size(220.dp).semantics(mergeDescendants = true) { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                CircularWavyProgressIndicator(
                    progress = { shown.value },
                    modifier = Modifier.fillMaxSize().padding(8.dp).graphicsLayer {
                        scaleX = pulse.value
                        scaleY = pulse.value
                    },
                    color = scheme.primary,
                    trackColor = scheme.primary.copy(alpha = 0.14f),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (goal.met) {
                        MetBadge(spin = animate)
                    }
                    Text(
                        if (goal.target > 0) "${goal.current} / ${goal.target}" else "${goal.current}",
                        style = if (goal.met) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall,
                    )
                    Text(
                        unitWord(goal.type, goal.target),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Canvas(Modifier.fillMaxSize()) {
                    val b = burst.value
                    if (b > 0f && b < 1f) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val startR = size.minDimension * 0.30f
                        val endR = size.minDimension * 0.62f
                        val eased = 1f - (1f - b) * (1f - b)
                        val count = 18
                        for (i in 0 until count) {
                            val a = i * (2.0 * Math.PI / count)
                            val r = startR + (endR - startR) * eased + (if (i % 2 == 0) 8.dp.toPx() else 0f) * eased
                            val radius = (if (i % 3 == 0) 6.dp.toPx() else 4.dp.toPx()) * (1f - 0.5f * b)
                            drawCircle(
                                color = colors[i % colors.size].copy(alpha = 1f - b),
                                radius = radius,
                                center = Offset(c.x + (cos(a) * r).toFloat(), c.y + (sin(a) * r).toFloat()),
                            )
                        }
                    }
                }
            }
            Text(
                encouragement(goal),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = if (goal.met) scheme.primary else scheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MetBadge(spin: Boolean) {
    val pop = remember { Animatable(if (spin) 0.4f else 1f) }
    LaunchedEffect(spin) {
        if (spin) pop.animateTo(1f, FluidSpring.release())
    }
    val angle = if (spin) {
        val t = rememberInfiniteTransition(label = "badge")
        val a by t.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
            label = "badgeAngle",
        )
        a
    } else 0f
    Box(
        Modifier.size(56.dp).graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { rotationZ = angle }
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.tertiaryContainer),
        )
        Icon(
            Icons.Outlined.Eco,
            contentDescription = "Goal met",
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(28.dp),
        )
    }
}
