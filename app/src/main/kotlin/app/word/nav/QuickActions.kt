package app.word.nav

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.pressBounce
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.wordPanel
import app.word.core.model.NoteKind

internal fun readTabs(prefs: SharedPreferences): List<TopLevelDestination> {
    val all = TopLevelDestination.entries
    return prefs.getString("tabs", "").orEmpty().split(',').mapNotNull { name ->
        all.find { it.name == name }
    }.distinct().takeIf { it.size >= 3 && TopLevelDestination.TODAY in it } ?: all
}

@Composable
internal fun NavigationSettings(
    tabs: List<TopLevelDestination>,
    onSave: (List<TopLevelDestination>) -> Unit,
    onAudio: () -> Unit,
    onLibrary: () -> Unit,
) {
    var edit by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf(false) }
    OutlinedButton({ edit = true }, Modifier.fillMaxWidth()) { Text("Customize navigation") }
    OutlinedButton({ download = true }, Modifier.fillMaxWidth()) { Text("Downloads and offline storage") }
    if (download) AlertDialog(
        onDismissRequest = { download = false },
        title = { Text("Downloads") },
        text = {
            Column {
                TextButton(onClick = { download = false; onAudio() }) { Text("Bible audio · manage storage and retry") }
                TextButton(onClick = { download = false; onLibrary() }) { Text("Library · books and modules") }
            }
        },
        confirmButton = { TextButton(onClick = { download = false }) { Text("Close") } },
    )
    if (!edit) return
    var draft by remember { mutableStateOf(tabs) }
    AlertDialog(
        onDismissRequest = { edit = false },
        title = { Text("Bottom tabs") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Keep at least three tabs. Hold any tab to reach hidden pages.")
                for (tab in draft + TopLevelDestination.entries.filterNot { it in draft }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            tab in draft,
                            { draft = if (it) draft + tab else draft - tab },
                            enabled = tab != TopLevelDestination.TODAY && (draft.size > 3 || tab !in draft),
                        )
                        Text(tab.label, Modifier.weight(1f))
                        if (tab in draft) TextButton(
                            enabled = draft.first() != tab,
                            onClick = {
                                val index = draft.indexOf(tab)
                                draft = draft.toMutableList().apply { removeAt(index); add(index - 1, tab) }
                            },
                        ) { Text("Move up") }
                    }
                }
                TextButton(onClick = { draft = TopLevelDestination.entries }) { Text("Reset order") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft); edit = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } },
    )
}

private data class QuickTile(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val motif: BlobShape,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickActions(
    source: TopLevelDestination,
    tabs: List<TopLevelDestination>,
    close: () -> Unit,
    tab: (TopLevelDestination) -> Unit,
    go: (Any) -> Unit,
    downloads: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val help = when (source) {
        TopLevelDestination.READ -> "Hold a verse to highlight it, write a note or add it to Memory."
        TopLevelDestination.TODAY -> "Set up Read before apps in Settings to make time for reading each day."
        TopLevelDestination.PLANS -> "Browse a plan or build your own. Today shows your next unfinished chapter."
        TopLevelDestination.NOTES -> "Use #tags to organize notes and [[links]] to connect them."
        TopLevelDestination.LISTEN -> "Download chapters for offline listening. Retry interrupted downloads under Downloads."
        TopLevelDestination.PRAYER -> "Use People to edit a name or manage group membership."
    }
    val featured = listOf(
        QuickTile("search", "Search", Icons.Outlined.Search, BlobShape.FLOWER8) { close(); go(Search()) },
        QuickTile("note", "New note", Icons.Outlined.EditNote, BlobShape.CLOVER4) { close(); go(NoteEditor(kind = NoteKind.FREE.id)) },
        QuickTile("memory", "Review memory", Icons.Outlined.Style, BlobShape.COOKIE9) { close(); go(MemoryReview) },
        QuickTile("progress", "Progress", Icons.Outlined.Insights, BlobShape.SUNNY12) { close(); go(Progress) },
    )
    val accents = listOf(cs.primary, cs.secondary, cs.tertiary, cs.primary)
    val appear = rememberAppearState()

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Quick actions", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(FluidRadius.md))
                    .background(cs.primaryContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(help, style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer)
            }
            featured.chunked(2).forEachIndexed { rowIdx, pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEachIndexed { colIdx, tile ->
                        val idx = rowIdx * 2 + colIdx
                        val accent = accents[idx % accents.size]
                        Surface(
                            onClick = tile.onClick,
                            modifier = Modifier
                                .weight(1f)
                                .fluidAppear(appear, tile.key, idx)
                                .pressBounce(0.93f)
                                .wordPanel(accent, featured = true, motif = tile.motif),
                            color = Color.Transparent,
                            contentColor = cs.onSurface,
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Column(
                                Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ExpressiveIconBadge(
                                    icon = tile.icon,
                                    tint = accent,
                                    containerColor = accent.copy(alpha = 0.14f),
                                    shape = FlowerShape,
                                    size = 48.dp,
                                    iconSize = 24.dp,
                                )
                                Text(
                                    tile.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
            FluidGroup(Modifier.fluidAppear(appear, "rows", 4)) {
                val hiddenTabs = TopLevelDestination.entries.filterNot { it in tabs }
                var shown = false
                hiddenTabs.forEach { hidden ->
                    if (shown) FluidGroupDivider()
                    QuickActionRow(hidden.label, hidden.icon, cs.primaryContainer, cs.onPrimaryContainer) {
                        close()
                        tab(hidden)
                    }
                    shown = true
                }
                val secondary = listOf(
                    Triple("Study queue", Icons.Outlined.Flag) { close(); go(FlagQueue) },
                    Triple("Library", Icons.AutoMirrored.Outlined.MenuBook) { close(); go(Library) },
                    Triple("Audio downloads", Icons.Outlined.Download) { close(); downloads() },
                    Triple("Settings", Icons.Outlined.Settings) { close(); go(Settings) },
                )
                secondary.forEachIndexed { i, (label, icon, onClick) ->
                    if (shown) FluidGroupDivider()
                    val bg = when (i % 3) {
                        0 -> cs.secondaryContainer
                        1 -> cs.tertiaryContainer
                        else -> cs.primaryContainer
                    }
                    val fg = when (i % 3) {
                        0 -> cs.onSecondaryContainer
                        1 -> cs.onTertiaryContainer
                        else -> cs.onPrimaryContainer
                    }
                    QuickActionRow(label, icon, bg, fg, onClick)
                    shown = true
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun QuickActionRow(
    label: String,
    icon: ImageVector,
    badgeBg: Color,
    badgeFg: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressBounce(0.98f)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveIconBadge(
            icon = icon,
            tint = badgeFg,
            containerColor = badgeBg,
            shape = CircleShape,
            size = 36.dp,
            iconSize = 18.dp,
        )
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
    }
}
