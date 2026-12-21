package app.word.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.CloverShape
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.cornerMotif
import app.word.core.designsystem.fluid.Card

/** Memory cards (verses and catechism questions) waiting for review. Only shown (by [TodayScreen]) when there are some. */
@Composable
internal fun MemoryDueCard(due: Int, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .cornerMotif(scheme.tertiary, BlobShape.PENTAGON, alpha = 0.14f),
        colors = CardDefaults.cardColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExpressiveIconBadge(
                icon = Icons.Outlined.Style,
                tint = scheme.onTertiary,
                containerColor = scheme.tertiary,
                shape = CloverShape,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Text(
                if (due == 1) "1 card to review" else "$due cards to review",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
        }
    }
}
