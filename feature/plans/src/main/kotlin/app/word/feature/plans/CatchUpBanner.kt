package app.word.feature.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.word.core.data.SubscribedPlan

/**
 * A gentle, tonal card shown when a plan has fallen behind (two or more missed days). It offers two ways to
 * get back on track and never uses warning colors.
 */
@Composable
fun CatchUpBanner(
    subscribed: SubscribedPlan,
    onSpread: () -> Unit,
    onShift: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (!subscribed.isBehind) return
    val missed = subscribed.missedDays.size
    val newEnd = subscribed.endDate.plusDays(missed.toLong())
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Life happens - let's get you back on track",
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                "You have $missed readings waiting. Choose what feels right:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Button(onClick = onSpread, modifier = Modifier.fillMaxWidth()) {
                Text("Spread them over the remaining days")
            }
            OutlinedButton(onClick = onShift, modifier = Modifier.fillMaxWidth()) {
                Text("Shift my end date")
            }
            Text(
                "Shifting moves your end date from ${formatDate(subscribed.endDate)} to ${formatDate(newEnd)}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}
