package app.word.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Light as signal: soft pools of the theme's accent colours drifting slowly behind a surface. While [active] (audio
 * playing) they glow brighter and breathe; at rest they dim and nearly hold still. Static with reduced motion.
 */
@Composable
fun LivingGlow(active: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val calm = LocalFluidStyle.current.reduceMotion
    val dark = LocalFluidStyle.current.dark
    val energy by animateFloatAsState(if (active) 1f else 0.4f, FluidSpring.gentle(), label = "glowEnergy")
    val phase = if (calm) 0f else {
        val t = rememberInfiniteTransition(label = "livingGlow")
        t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "glowPhase").value
    }
    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
    val peak = if (dark) 0.30f else 0.22f
    Canvas(modifier.fillMaxSize()) {
        val span = max(size.width, size.height)
        colors.forEachIndexed { i, c ->
            val p = phase * (1f + 0.25f * i) + i * 2.1f
            val center = Offset(
                size.width * (0.5f + 0.32f * cos(p)),
                size.height * (0.32f + 0.22f * sin(p * 1.3f)),
            )
            // Breathing: the pools swell and shrink a little with the phase when energised.
            val radius = span * (0.42f + 0.06f * energy * sin(p * 2f))
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = peak * energy), Color.Transparent), center, radius), radius, center)
        }
    }
}
