package app.word.feature.audio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.fluidGlass
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow

/**
 * The flag/unflag confirmation: a glass pill that springs in, says which verse went into (or out of) the study
 * queue, and drifts away after a moment. Also gives the haptic tick, and is announced by screen readers.
 * [large] is the car-mode size.
 */
@Composable
fun FlagToast(events: SharedFlow<FlagEvent>, large: Boolean, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<FlagEvent?>(null) }
    var visible by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(events) {
        events.collect { e ->
            haptics.performHapticFeedback(if (e.flagged) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            shown = e
            visible = true
        }
    }
    LaunchedEffect(shown) {
        if (shown != null) { delay(if (large) 2_400 else 1_900); visible = false }
    }
    AnimatedVisibility(
        visible = visible && shown != null,
        modifier = modifier,
        enter = slideInVertically(FluidSpring.release()) { -it / 2 } + scaleIn(FluidSpring.release(), 0.85f) + fadeIn(FluidSpring.gentle()),
        exit = slideOutVertically(FluidSpring.calm()) { -it / 3 } + fadeOut(FluidSpring.calm()),
    ) {
        val e = shown ?: return@AnimatedVisibility
        val shape = MaterialTheme.shapes.extraLarge
        Box(Modifier.fluidGlass(shape, GlassLevel.Thick, elevation = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(
                Modifier.padding(horizontal = if (large) 24.dp else 18.dp, vertical = if (large) 16.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    if (e.flagged) Icons.Filled.Flag else Icons.Outlined.Flag,
                    contentDescription = null,
                    tint = if (e.flagged) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(if (large) 28.dp else 20.dp),
                )
                Text(
                    (if (e.flagged) "Flagged " else "Unflagged ") + e.label,
                    style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The flag glyph, filled when [flagged], with a small springy pop whenever it changes. */
@Composable
fun FlagGlyph(flagged: Boolean, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(flagged) {
        if (first) { first = false; return@LaunchedEffect }
        pop.snapTo(0.7f)
        pop.animateTo(1f, FluidSpring.release())
    }
    Icon(
        if (flagged) Icons.Filled.Flag else Icons.Outlined.Flag,
        contentDescription = null,
        tint = tint,
        modifier = modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
    )
}
