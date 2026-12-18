@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.settings

import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidGroup
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import app.word.core.designsystem.fluid.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.Button
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import app.word.core.data.backup.RecoveryWorker
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.backup.RestoreMode
import app.word.core.data.backup.RestorePreview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** Settings > Notes & export: vault folder sync, zip export, JSON backup and restore. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun NotesExportSection(viewModel: SettingsViewModel) {
    val vault by viewModel.vault.collectAsStateWithLifecycle()
    val pending by viewModel.pendingRestore.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.setVaultFolder(uri)
        }
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportZip(uri)
    }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.inspectBackup(uri)
    }

    FluidSectionHeader("Notes & export")
    FluidGroup {
        SettingSwitch(
            title = "Sync notes to a folder",
            subtitle = if (vault.configured) {
                (if (vault.twoWay) "Two-way: Word and ${folderName(vault.treeUri)} stay in step"
                else "One-way: Word writes Markdown files into ${folderName(vault.treeUri)}")
            } else "Choose a folder first (a Syncthing, Drive or Obsidian vault works well)",
            checked = vault.enabled && vault.configured,
            onChange = { on -> if (!vault.configured) pickFolder.launch(null) else viewModel.setVaultEnabled(on) },
        )
        if (vault.configured) {
            FluidGroupDivider()
            SettingSwitch(
                title = "Two-way sync",
                subtitle = "Notes edited, added, moved or deleted in the folder come back into the app",
                checked = vault.twoWay,
                onChange = viewModel::setVaultTwoWay,
            )
        }
        FluidGroupDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vault.configured) {
                Text(
                    buildString {
                        append(if (vault.lastSyncMs == 0L) "Not synced yet" else "Last sync: " +
                            WHEN.format(Instant.ofEpochMilli(vault.lastSyncMs).atZone(ZoneId.systemDefault())))
                        if (vault.lastStatus.isNotBlank()) append(" · ").append(vault.lastStatus)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (vault.twoWay && vault.lastSyncMs != 0L) {
                    Text(
                        "Imported ${vault.lastImported} · Exported ${vault.lastExported} · " +
                            "Conflicts ${vault.lastConflicts} · Errors ${vault.lastErrors}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                run {
                    Text(
                        "Works with Obsidian, Logseq, Syncthing, Git and Nextcloud: edit the .md files under Word/Notes " +
                            "and Word reads them back. If a note changed on both sides, Word keeps its version and saves " +
                            "yours as \"name (conflict date time).md\" next to it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pickFolder.launch(null) }) { Text(if (vault.configured) "Change folder" else "Choose folder") }
                if (vault.configured) {
                    FilledTonalButton(onClick = viewModel::syncNow) { Text("Sync now") }
                    TextButton(onClick = viewModel::forgetVault) { Text("Disconnect") }
                }
            }
        }
    }
    FluidSectionHeader("Export and backup")
    FluidGroup {
        FlowRow(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { zip.launch("word-export.zip") }) { Text("Export everything (.zip)") }
            FilledTonalButton(onClick = { saveBackup.launch("word-backup.json") }) { Text("Back up (.json)") }
            FilledTonalButton(onClick = { openBackup.launch(arrayOf("application/json", "text/*", "*/*")) }) { Text("Restore…") }
        }
    }

    val prefs = remember { context.getSharedPreferences(RecoveryWorker.KEY, 0) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var copies by remember { mutableStateOf(RecoveryWorker.copies(context)) }
    var failed by remember { mutableStateOf(prefs.getBoolean("failed", false)) }
    var deleting by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            copies = RecoveryWorker.copies(context)
            failed = prefs.getBoolean("failed", false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SettingSwitch("Daily recovery copies", "Keep the latest three Word backups privately on this phone, including notes and prayers. Copies may contain deleted entries and are lost on uninstall. Export separately before changing devices.", enabled) {
        enabled = it
        RecoveryWorker.enable(context, it)
    }
    if (enabled && failed) Text("Last backup failed. Check available storage.")
    if (enabled && copies.isEmpty()) Text("Waiting for the first daily backup.")
    copies.forEach { file ->
        TextButton(onClick = { viewModel.inspectBackup(android.net.Uri.fromFile(file)) }) {
            Text("Review backup · " + WHEN.format(Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault())))
        }
    }
    if (!enabled && copies.isNotEmpty()) TextButton(onClick = { deleting = true }) { Text("Delete local recovery copies") }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false }, title = { Text("Delete all recovery copies?") },
        text = { Text("Your current data and exported files will stay.") },
        confirmButton = { TextButton(onClick = {
            copies.forEach { it.delete() }
            copies = RecoveryWorker.copies(context)
            deleting = false
        }) { Text("Delete copies") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )

    pending?.let { p -> RestoreDialog(p, viewModel) }
}

private fun folderName(uri: String?): String =
    uri?.let { android.net.Uri.decode(it).substringAfterLast(':').substringAfterLast('/').ifBlank { "the selected folder" } }
        ?: "the selected folder"

@Composable
private fun RestoreDialog(p: RestorePreview, viewModel: SettingsViewModel) {
    val web = p.source == RestorePreview.Source.WORDWIDEWEB
    AlertDialog(
        onDismissRequest = viewModel::cancelRestore,
        title = { Text(if (web) "Import WordWideWeb backup" else "Restore backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.createdAt.isNotBlank()) Text("Created ${p.createdAt}")
                Text("${p.notes} notes, ${p.highlights} highlights" + if (web) "" else ", ${p.bookmarks} bookmarks")
                if (p.note.isNotBlank()) Text(p.note, style = MaterialTheme.typography.bodySmall)
                if (!web) {
                    Text(
                        "Replace removes everything currently in the app first. Merge keeps what you have and " +
                            "adds or updates items from the backup (newer note edits win).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (web) TextButton(onClick = { viewModel.restore(RestoreMode.MERGE) }) { Text("Import") }
            else Column {
                TextButton(onClick = { viewModel.restore(RestoreMode.MERGE) }) { Text("Merge") }
                TextButton(onClick = { viewModel.restore(RestoreMode.REPLACE) }) { Text("Replace everything") }
            }
        },
        dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text("Cancel") } },
    )
}
