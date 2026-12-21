package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.wordPanel

/**
 * The compact "Your circles" card on Today: the newest few activity items across circles. Not shown at all in the
 * foss build; signed out or without circles it is a one-line invitation to open Circles.
 */
@Composable
fun CirclesTodayCard(
    onOpenCircles: () -> Unit,
    onOpenCircle: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CirclesTodayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.available) return
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = { if (state.items.size == 1) onOpenCircle(state.items[0].first.id) else onOpenCircles() },
        modifier = modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = true, motif = BlobShape.CLOVER4),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveIconBadge(
                    icon = Icons.Outlined.Groups,
                    tint = scheme.onSecondaryContainer,
                    containerColor = scheme.secondaryContainer,
                    shape = FlowerShape,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                Text("Your circles", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = scheme.secondary)
            }
            when {
                !state.signedIn -> Text("Read and pray together with family and friends. Sign in to start.", style = MaterialTheme.typography.bodyMedium)
                state.circleCount == 0 -> Text("Start a circle for your spouse, family or study group.", style = MaterialTheme.typography.bodyMedium)
                state.items.isEmpty() && state.verses.isEmpty() && state.questions.isEmpty() -> Text("No activity yet.", style = MaterialTheme.typography.bodyMedium)
                else -> {
                    state.verses.forEach { (name, label) ->
                        Text("Verse of the week" + (if (state.circleCount > 1) " ($name)" else "") + ": $label", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    state.questions.forEach { (name, question) ->
                        Text("Question of the week" + (if (state.circleCount > 1) " ($name)" else "") + ": $question", style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    state.items.forEach { (circle, a) ->
                        Text(
                            (if (state.circleCount > 1) "${circle.name}: " else "") + a.summary,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
