package app.word.nav

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.word.core.model.NoteKind

internal fun readTabs(prefs: SharedPreferences): List<TopLevelDestination> {
    val all = TopLevelDestination.entries
    return prefs.getString("tabs", "").orEmpty().split(',').mapNotNull { name ->
        all.find { it.name == name }
    }.distinct().takeIf { it.size >= 3 && TopLevelDestination.TODAY in it } ?: all
}

@Composable
internal fun NavigationSettings(tabs: List<TopLevelDestination>, onSave: (List<TopLevelDestination>) -> Unit,
                                onAudio: () -> Unit, onLibrary: () -> Unit) {
    var edit by remember { mutableStateOf(false) }
    var download by remember { mutableStateOf(false) }
    OutlinedButton({ edit = true }, Modifier.fillMaxWidth()) { Text("Customize navigation") }
    OutlinedButton({ download = true }, Modifier.fillMaxWidth()) { Text("Downloads and offline storage") }
    if (download) AlertDialog(onDismissRequest = { download = false }, title = { Text("Downloads") }, text = {
        Column {
            TextButton(onClick = { download = false; onAudio() }) { Text("Bible audio · manage storage and retry") }
            TextButton(onClick = { download = false; onLibrary() }) { Text("Library · books and modules") }
        }
    }, confirmButton = { TextButton(onClick = { download = false }) { Text("Close") } })
    if (!edit) return
    var draft by remember { mutableStateOf(tabs) }
    AlertDialog(onDismissRequest = { edit = false }, title = { Text("Bottom tabs") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Keep at least three tabs. Hold any tab to reach hidden pages.")
            for (tab in draft + TopLevelDestination.entries.filterNot { it in draft }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(tab in draft, { draft = if (it) draft + tab else draft - tab },
                        enabled = tab != TopLevelDestination.TODAY && (draft.size > 3 || tab !in draft))
                    Text(tab.label, Modifier.weight(1f))
                    if (tab in draft) TextButton(enabled = draft.first() != tab, onClick = {
                        val index = draft.indexOf(tab)
                        draft = draft.toMutableList().apply { removeAt(index); add(index - 1, tab) }
                    }) { Text("Move up") }
                }
            }
            TextButton(onClick = { draft = TopLevelDestination.entries }) { Text("Reset order") }
        }
    }, confirmButton = { TextButton(onClick = { onSave(draft); edit = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } })
}

@Composable
internal fun QuickActions(source: TopLevelDestination, tabs: List<TopLevelDestination>, close: () -> Unit,
                          tab: (TopLevelDestination) -> Unit, go: (Any) -> Unit, downloads: () -> Unit) {
    val help = when (source) {
        TopLevelDestination.READ -> "Hold a verse to highlight it, write a note or add it to Memory."
        TopLevelDestination.TODAY -> "Set up Read before apps in Settings to make time for reading each day."
        TopLevelDestination.PLANS -> "Browse a plan or build your own. Today shows your next unfinished chapter."
        TopLevelDestination.NOTES -> "Use #tags to organize notes and [[links]] to connect them."
        TopLevelDestination.LISTEN -> "Download chapters for offline listening. Retry interrupted downloads under Downloads."
        TopLevelDestination.PRAYER -> "Use People to edit a name or manage group membership."
    }
    AlertDialog(onDismissRequest = close, title = { Text("Quick actions") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(help, style = MaterialTheme.typography.bodyMedium)
            TopLevelDestination.entries.filterNot { it in tabs }.forEach { hidden ->
                TextButton(onClick = { close(); tab(hidden) }) { Text(hidden.label) }
            }
            for ((label, route) in listOf(
                "Search" to Search(), "New note" to NoteEditor(kind = NoteKind.FREE.id),
                "Review memory" to MemoryReview, "Study queue" to FlagQueue,
                "Progress" to Progress, "Library" to Library, "Settings" to Settings,
            )) {
                TextButton(onClick = { close(); go(route) }) { Text(label) }
            }
            TextButton(onClick = { close(); downloads() }) { Text("Audio downloads") }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Close") } })
}
