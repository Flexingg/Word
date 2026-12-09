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
    FluidSectionHeader("Study tools")
    FluidGroup {
        var shown = false
        if (onOpenMemory != null) {
            StudyToolRow("Memory verses", "Learn verses by heart with spaced repetition", onOpenMemory)
            shown = true
        }
        if (onOpenCatechisms != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Catechisms", "Write or import catechisms, memorize them and recite them in order", onOpenCatechisms)
            shown = true
        }
        if (onOpenLibrary != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Library", "Import commentaries, translations and books from files and read them next to the BSB", onOpenLibrary)
            shown = true
        }
        if (onOpenBookAudio != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Audiobook & TTS", "Offline Kokoro AI voice, OpenAI / Google API keys, and audio packs", onOpenBookAudio)
            shown = true
        }
        if (onOpenDonkey != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Balaam's Donkey", "Offline search, on-device AI, and optional cloud study assistant", onOpenDonkey)
            shown = true
        }
        if (onOpenCircles != null) {
            if (shown) FluidGroupDivider()
            StudyToolRow("Circles", "Read and pray together with your spouse, family or study group", onOpenCircles)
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
