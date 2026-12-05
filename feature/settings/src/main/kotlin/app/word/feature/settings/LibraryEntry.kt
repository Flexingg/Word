package app.word.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.model.Labs

/** Settings, Library (Labs): the way into the module library. Shown only while Labs is on. */
@Composable
internal fun LibraryEntry(onOpen: (() -> Unit)?) {
    if (!Labs.enabled || onOpen == null) return
    FluidSectionHeader("Library (Labs)")
    FluidGroup {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp)) {
            Text("Commentaries, translations and books", style = MaterialTheme.typography.titleMedium)
            Text(
                "Import open-format modules from files and read them next to the BSB",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
