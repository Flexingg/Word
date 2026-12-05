package app.word.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.model.Labs

/** Experimental features, shown only in builds with [Labs] on. [onOpenMemory] opens the memory verses deck. */
@Composable
internal fun LabsSection(onOpenMemory: (() -> Unit)?) {
    if (!Labs.enabled || onOpenMemory == null) return
    FluidSectionHeader("Labs")
    FluidGroup {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onOpenMemory).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Memory verses", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Learn verses by heart with spaced repetition",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
        }
    }
}
