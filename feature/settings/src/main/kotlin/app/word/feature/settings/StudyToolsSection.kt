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
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader

/**
 * Study tools: [onOpenMemory] opens the memory verses deck, [onOpenLibrary] the module library. A null callback
 * leaves its entry out; with both null the section is not shown.
 */
@Composable
internal fun StudyToolsSection(onOpenMemory: (() -> Unit)?, onOpenLibrary: (() -> Unit)?) {
    if (onOpenMemory == null && onOpenLibrary == null) return
    FluidSectionHeader("Study tools")
    FluidGroup {
        if (onOpenMemory != null) {
            StudyToolRow("Memory verses", "Learn verses by heart with spaced repetition", onOpenMemory)
        }
        if (onOpenMemory != null && onOpenLibrary != null) FluidGroupDivider()
        if (onOpenLibrary != null) {
            StudyToolRow("Library", "Import commentaries, translations and books from files and read them next to the BSB", onOpenLibrary)
        }
    }
}

@Composable
private fun StudyToolRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
    }
}
