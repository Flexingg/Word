package app.word.feature.today

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalFluidStyle
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.wordPanel
import app.word.core.model.habit.StreakState
import app.word.core.model.habit.WeekDot
import kotlinx.coroutines.delay
import java.time.format.TextStyle
import java.util.Locale

private fun dayWord(n: Int) = if (n == 1) "1 day" else "$n days"

@Composable
fun StreakCard(streak: StreakState, dots: List<WeekDot>, modifier: Modifier = Modifier) {
    var showInfo by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    val headline = if (streak.current > 0) "${dayWord(streak.current)} streak" else "Start a streak today"
    val sub: String? = when {
        streak.current == 0 && streak.longest > 0 ->
            "Your longest was ${dayWord(streak.longest)}. Today is a good day to begin again."
        streak.longest > streak.current -> "Longest: ${dayWord(streak.longest)}"
        streak.current > 0 -> "This is your longest so far"
        else -> null
    }
    val note: String? = when {
        streak.protectedYesterday -> "Streak protected - a grace day covered yesterday"
        streak.graceEarnedToday -> "You earned a grace day"
        streak.current > 0 && streak.graceHeld < 2 && streak.daysToNextGrace in 1..3 ->
            if (streak.daysToNextGrace == 1) "1 more day to earn a grace day"
            else "${streak.daysToNextGrace} more days to earn a grace day"
        else -> null
    }

    Card(
        modifier = modifier.fillMaxWidth().wordPanel(scheme.tertiary, featured = true, motif = BlobShape.CLOVER4),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ExpressiveIconBadge(
                    icon = Icons.Outlined.Eco,
                    tint = scheme.onTertiaryContainer,
                    containerColor = scheme.tertiaryContainer,
                    shape = FlowerShape,
                    size = 50.dp,
                    iconSize = 24.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(headline, style = MaterialTheme.typography.titleLarge)
                    if (sub != null) {
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                dots.forEachIndexed { i, dot -> WeekDotItem(dot, index = i) }
            }

            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = scheme.tertiary)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    when (streak.graceHeld) {
                        0 -> "Earn a grace day every 7 days in a row"
                        1 -> "1 grace day saved"
                        else -> "${streak.graceHeld} grace days saved"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                IconButton(onClick = { showInfo = true }) {
                    Icon(Icons.Outlined.Info, contentDescription = "About grace days")
                }
            }
        }
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("Grace days") },
            text = {
                Text(
                    "You earn one grace day for every 7 days in a row, and you can hold up to 2. " +
                        "If you miss a day, one is applied automatically so your streak keeps going.",
                )
            },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Got it") } },
        )
    }
}

@Composable
private fun WeekDotItem(dot: WeekDot, index: Int) {
    val scheme = MaterialTheme.colorScheme
    val calm = LocalFluidStyle.current.reduceMotion
    val pop = remember(dot.date) { Animatable(if (calm) 1f else 0.6f) }
    LaunchedEffect(dot.date, dot.active, dot.protected) {
        if (calm) {
            pop.snapTo(1f)
            return@LaunchedEffect
        }
        delay(index * 40L)
        pop.animateTo(1f, FluidSpring.release())
    }
    val dayName = dot.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault())
    val longName = dot.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val state = when {
        dot.active -> "read or listened"
        dot.protected -> "covered by a grace day"
        dot.isToday -> "today"
        dot.isFuture -> "upcoming"
        else -> "rest day"
    }
    Column(
        Modifier
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .semantics(mergeDescendants = true) { contentDescription = "$longName, $state" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            dayName,
            style = MaterialTheme.typography.labelMedium,
            color = if (dot.isToday) scheme.primary else scheme.onSurfaceVariant,
        )
        val base = Modifier.size(34.dp)
        val shaped = when {
            dot.active -> base.background(scheme.primary, CircleShape)
            dot.protected -> base.background(scheme.tertiaryContainer, CircleShape)
            dot.isFuture -> base.background(scheme.secondaryContainer.copy(alpha = 0.35f), CircleShape)
            else -> base.background(scheme.secondaryContainer.copy(alpha = 0.7f), CircleShape)
        }.let { if (dot.isToday) it.border(BorderStroke(2.dp, scheme.primary), CircleShape) else it }
        Box(shaped, contentAlignment = Alignment.Center) {
            when {
                dot.active -> Icon(
                    Icons.Outlined.Check, contentDescription = null,
                    tint = scheme.onPrimary, modifier = Modifier.size(18.dp),
                )
                dot.protected -> Icon(
                    Icons.Outlined.Shield, contentDescription = null,
                    tint = scheme.onTertiaryContainer, modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
