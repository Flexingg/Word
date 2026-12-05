@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.Labs
import app.word.core.modules.ImportState
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleType

/**
 * Settings, Library (Labs): sideload commentaries, extra translations and documents to read next to the BSB.
 * Nothing is bundled or downloaded; every module comes from a file the user picks.
 */
@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    onOpenBook: (moduleId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val modules by viewModel.modules.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var details by remember { mutableStateOf<ModuleInfo?>(null) }
    var confirmDelete by remember { mutableStateOf<ModuleInfo?>(null) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val pickModule = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importModule) }
    val pickLibrary = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importLibrary) }
    val exportLibrary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(viewModel::exportLibrary) }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Library (Labs)") },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!Labs.enabled) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp)) { Text("The library is an experimental feature that is not in this build.") }
            return@FluidScaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Add open-format Bible modules from files on your phone and read them next to the BSB: commentaries, other translations and documents such as creeds. Word never downloads or bundles modules; check each one's license in its About.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
            Text(
                "Formats: SWORD module (.zip, zText/zCom/RawText/RawCom, KJV verse numbering), USFM (.usfm, .sfm or a .zip of them), OSIS (.xml, .osis), documents (.md, .txt).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            val running = importState as? ImportState.Running
            FilledTonalButton(onClick = { pickModule.launch(arrayOf("*/*")) }, enabled = running == null) { Text("Import a module") }
            if (running != null) {
                Text("Importing ${running.name}", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
            }
            (importState as? ImportState.Failed)?.let { failed ->
                Text(failed.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = viewModel::dismissImportResult) { Text("Dismiss") }
            }

            for ((type, title) in SECTIONS) {
                val of = modules.filter { it.type == type }
                if (of.isEmpty()) continue
                FluidSectionHeader(title)
                FluidGroup {
                    of.forEachIndexed { i, m ->
                        if (i > 0) FluidGroupDivider()
                        ModuleRow(m, onClick = { details = m })
                    }
                }
            }
            if (modules.isEmpty()) {
                Text(
                    "No modules yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 16.dp),
                )
            }

            FluidSectionHeader("Backup")
            Text(
                "The originals you imported can be saved as one zip and restored on another phone. Modules are not part of Word's JSON backup, because they are large.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLibrary.launch("word-library.zip") }, enabled = modules.isNotEmpty()) { Text("Export library") }
                OutlinedButton(onClick = { pickLibrary.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) }, enabled = running == null) {
                    Text("Import library")
                }
            }
        }
    }

    // After an import: show the module's license, so it is read before the module is used.
    (importState as? ImportState.Done)?.let { done ->
        AboutDialog(done.module, title = "Imported: ${done.module.name}", onDismiss = viewModel::dismissImportResult)
    }
    details?.let { m ->
        AboutDialog(
            m,
            onDismiss = { details = null },
            onOpen = if (m.type == ModuleType.BOOK) ({ details = null; onOpenBook(m.id) }) else null,
            onDelete = { details = null; confirmDelete = m },
        )
    }
    confirmDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove ${m.name}?") },
            text = { Text("The module and its kept original are deleted from this phone. You can import the file again later.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(m.id); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private val SECTIONS = listOf(
    ModuleType.COMMENTARY to "Commentaries",
    ModuleType.BIBLE to "Translations",
    ModuleType.BOOK to "Books and documents",
)

@Composable
private fun ModuleRow(m: ModuleInfo, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(m.name, style = MaterialTheme.typography.titleMedium)
        val language = m.language.ifBlank { null }
        Text(
            listOfNotNull(typeLabel(m.type), language, formatSize(m.sizeBytes)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutDialog(
    m: ModuleInfo,
    onDismiss: () -> Unit,
    title: String = m.name,
    onOpen: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    listOfNotNull(typeLabel(m.type), m.language.ifBlank { null }, m.format.ifBlank { null }, formatSize(m.sizeBytes)).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("About and license", style = MaterialTheme.typography.titleSmall)
                Text(m.about.ifBlank { "No license or about text came with this module." }, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Row {
                if (onOpen != null) TextButton(onClick = onOpen) { Text("Read") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = onDelete?.let { del -> { TextButton(onClick = del) { Text("Remove") } } },
    )
}

internal fun typeLabel(type: ModuleType) = when (type) {
    ModuleType.BIBLE -> "Translation"
    ModuleType.COMMENTARY -> "Commentary"
    ModuleType.BOOK -> "Book"
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}
