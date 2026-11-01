package app.word.feature.today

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
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.word.core.model.habit.StreakState
import app.word.core.model.habit.WeekDot
import java.time.format.TextStyle
import java.util.Locale

private fun dayWord(n: Int) = if (n == 1) "1 day" else "$n days"

@Composable
fun StreakCard(streak: StreakState, dots: List<WeekDot>, modifier: Modifier = Modifier) {
    var showInfo by remember { mutableStateOf(false) }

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
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Eco,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(headline, style = MaterialTheme.typography.titleLarge)
                    if (sub != null) {
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                dots.forEach { WeekDotItem(it) }
            }

            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    when (streak.graceHeld) {
                        0 -> "Earn a grace day every 7 days in a row"
                        1 -> "1 grace day saved"
                        else -> "${streak.graceHeld} grace days saved"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun WeekDotItem(dot: WeekDot) {
    val scheme = MaterialTheme.colorScheme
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
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$longName, $state" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            dayName,
            style = MaterialTheme.typography.labelMedium,
            color = if (dot.isToday) scheme.primary else scheme.onSurfaceVariant,
        )
        val base = Modifier.size(32.dp)
        val shaped = when {
            dot.active -> base.background(scheme.primary, CircleShape)
            dot.protected -> base.background(scheme.tertiaryContainer, CircleShape)
            dot.isFuture -> base.background(scheme.surfaceVariant.copy(alpha = 0.4f), CircleShape)
            else -> base.background(scheme.surfaceVariant, CircleShape)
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
