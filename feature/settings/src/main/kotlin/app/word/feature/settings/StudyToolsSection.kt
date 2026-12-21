package app.word.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.pressBounce

/**
 * Study tools: [onOpenMemory] opens the memory verses deck, [onOpenCatechisms] the catechisms, [onOpenLibrary] the module library, and
 * [onOpenDonkey] Balaam's Donkey assistant settings. A null callback leaves its entry out.
 */
@Composable
internal fun StudyToolsSection(
    onOpenMemory: (() -> Unit)?,
    onOpenLibrary: (() -> Unit)?,
    onOpenDonkey: (() -> Unit)? = null,
    onOpenCircles: (() -> Unit)? = null,
    onOpenCatechisms: (() -> Unit)? = null,
    onOpenBookAudio: (() -> Unit)? = null,
) {
    if (onOpenMemory == null && onOpenLibrary == null && onOpenDonkey == null && onOpenCircles == null && onOpenCatechisms == null && onOpenBookAudio == null) return
    val cs = MaterialTheme.colorScheme
    FluidSectionHeader("Study tools")
    FluidGroup {
        var shown = false
        if (onOpenMemory != null) {
            StudyToolRow("Memory verses", "Learn verses by heart with spaced repetition", Icons.Outlined.Style, cs.primaryContainer, cs.onPrimaryContainer, onOpenMemory)
            shown = true
        }
        if (onOpenCatechisms != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Catechisms", "Write or import catechisms, memorize them and recite them in order", Icons.Outlined.School, cs.tertiaryContainer, cs.onTertiaryContainer, onOpenCatechisms)
            shown = true
        }
        if (onOpenLibrary != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Library", "Import commentaries, translations and books from files and read them next to the BSB", Icons.AutoMirrored.Outlined.MenuBook, cs.secondaryContainer, cs.onSecondaryContainer, onOpenLibrary)
            shown = true
        }
        if (onOpenBookAudio != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Audiobook & TTS", "Offline Kokoro AI voice, OpenAI / Google API keys, and audio packs", Icons.Outlined.Headphones, cs.primaryContainer, cs.onPrimaryContainer, onOpenBookAudio)
            shown = true
        }
        if (onOpenDonkey != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Balaam's Donkey", "Offline search, on-device AI, and optional cloud study assistant", Icons.Outlined.AutoAwesome, cs.tertiaryContainer, cs.onTertiaryContainer, onOpenDonkey)
            shown = true
        }
        if (onOpenCircles != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Circles", "Read and pray together with your spouse, family or study group", Icons.Outlined.Groups, cs.secondaryContainer, cs.onSecondaryContainer, onOpenCircles)
        }
    }
}

@Composable
private fun StudyToolRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeBg: Color,
    badgeFg: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).pressBounce(0.98f).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressiveIconBadge(
            icon = icon,
            tint = badgeFg,
            containerColor = badgeBg,
            shape = CircleShape,
            size = 40.dp,
            iconSize = 20.dp,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
    }
}
