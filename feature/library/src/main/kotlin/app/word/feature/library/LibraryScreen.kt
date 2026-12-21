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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Circle
import app.word.core.data.BookProgress
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.wordPanel
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.modules.ImportState
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleType
import app.word.core.sync.CloudBookMeta

/**
 * Settings, Library: sideload books (EPUB/TXT/Markdown), commentaries, and extra translations to read next to the BSB.
 * Nothing is bundled; every module comes from a file the user picks or the user's own cloud-synced books.
 */
@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    onOpenBook: (moduleId: String) -> Unit,
    modifier: Modifier = Modifier,
    onShareBookToCircle: ((module: ModuleInfo, circleId: String) -> Unit)? = null,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val modules by viewModel.modules.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val cloudBooks by viewModel.cloudBooks.collectAsStateWithLifecycle()
    val bookProgress by viewModel.bookProgress.collectAsStateWithLifecycle()
    val audioManifests by viewModel.audioManifests.collectAsStateWithLifecycle()
    val busyBookIds by viewModel.busyBookIds.collectAsStateWithLifecycle()
    val circles by viewModel.circles.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    var details by remember { mutableStateOf<ModuleInfo?>(null) }
    var confirmDelete by remember { mutableStateOf<ModuleInfo?>(null) }
    var shareTarget by remember { mutableStateOf<ModuleInfo?>(null) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val pickModule = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importModule) }
    val pickAudioPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importAudioPack) }
    val pickLibrary = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importLibrary) }
    val exportLibrary = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(viewModel::exportLibrary) }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Library") },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(top = 8.dp).wordPanel(MaterialTheme.colorScheme.primary, featured = true, motif = app.word.core.designsystem.BlobShape.FLOWER8).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Add EPUB books, Markdown/text documents, commentaries, and translations to read alongside the Bible.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "Formats: books (.epub, .txt, .md), audiobook packs (.wordaudio.zip), SWORD (.zip), USFM, OSIS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val running = importState as? ImportState.Running
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { pickModule.launch(arrayOf("*/*")) }, enabled = running == null) { Text("Import book / module") }
                OutlinedButton(
                    onClick = { pickAudioPack.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                ) {
                    Icon(Icons.Outlined.Headphones, null, Modifier.width(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import audio")
                }
            }
            if (running != null) {
                Text("Importing ${running.name}", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
            }
            (importState as? ImportState.Failed)?.let { failed ->
                Text(failed.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = viewModel::dismissImportResult) { Text("Dismiss") }
            }

            val books = modules.filter { it.type == ModuleType.BOOK }
            if (books.isNotEmpty()) {
                FluidSectionHeader("Books")
                FluidGroup {
                    books.forEachIndexed { i, m ->
                        if (i > 0) FluidGroupDivider()
                        BookLibraryRow(
                            m = m,
                            progress = bookProgress[m.id],
                            audioChapters = audioManifests[m.id]?.chapters?.size ?: 0,
                            onOpen = { onOpenBook(m.id) },
                            onDetails = { details = m },
                        )
                    }
                }
            }

            if (account != null) {
                val installedIds = modules.map { it.id }.toSet()
                val availableCloud = cloudBooks.filter { it.id !in installedIds }
                if (availableCloud.isNotEmpty()) {
                    FluidSectionHeader("Available in your cloud")
                    FluidGroup {
                        availableCloud.forEachIndexed { i, cb ->
                            if (i > 0) FluidGroupDivider()
                            CloudBookRow(
                                meta = cb,
                                busy = cb.id in busyBookIds,
                                onDownload = { viewModel.downloadCloudBook(cb) },
                            )
                        }
                    }
                }
            }

            for ((type, title) in EXTRA_SECTIONS) {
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

    (importState as? ImportState.Done)?.let { done ->
        AboutDialog(
            m = done.module,
            title = "Imported: ${done.module.name}",
            onDismiss = viewModel::dismissImportResult,
            onOpen = if (done.module.type == ModuleType.BOOK) ({
                val id = done.module.id
                viewModel.dismissImportResult()
                onOpenBook(id)
            }) else null,
        )
    }
    details?.let { m ->
        val current = modules.firstOrNull { it.id == m.id } ?: m
        AboutDialog(
            m = current,
            onDismiss = { details = null },
            onOpen = if (current.type == ModuleType.BOOK) ({ details = null; onOpenBook(current.id) }) else null,
            onDelete = { details = null; confirmDelete = current },
            canSync = current.type == ModuleType.BOOK && account != null,
            syncBusy = current.id in busyBookIds,
            onToggleSync = { enabled -> viewModel.toggleCloudSync(current, enabled) },
            onShareToCircle = if (current.type == ModuleType.BOOK && circles.isNotEmpty() && (viewModel.circlesAvailable || onShareBookToCircle != null)) ({
                details = null
                shareTarget = current
            }) else null,
        )
    }
    shareTarget?.let { m ->
        CirclePickerDialog(
            book = m,
            circles = circles,
            onPick = { cid ->
                shareTarget = null
                if (onShareBookToCircle != null) onShareBookToCircle(m, cid) else viewModel.shareBookToCircle(m, cid)
            },
            onDismiss = { shareTarget = null },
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

private val EXTRA_SECTIONS = listOf(
    ModuleType.COMMENTARY to "Commentaries",
    ModuleType.BIBLE to "Translations",
)

@Composable
private fun BookLibraryRow(
    m: ModuleInfo,
    progress: BookProgress?,
    audioChapters: Int,
    onOpen: () -> Unit,
    onDetails: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(m.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val author = m.author.ifBlank { null }
            val progText = if (progress != null && m.entryCount > 0) "${progress.readSections.size}/${m.entryCount} sections" else null
            Text(
                listOfNotNull(author, m.format.uppercase().ifBlank { null }, progText, formatSize(m.sizeBytes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (m.synced || m.circleIds.isNotEmpty() || audioChapters > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (audioChapters > 0) {
                        AssistChip(
                            onClick = onOpen,
                            label = { Text("$audioChapters ch audio", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Outlined.Headphones, null, Modifier.width(14.dp)) },
                        )
                    }
                    if (m.synced) {
                        AssistChip(
                            onClick = onDetails,
                            label = { Text("Synced", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Outlined.CloudDone, null, Modifier.width(14.dp)) },
                        )
                    }
                    if (m.circleIds.isNotEmpty()) {
                        AssistChip(
                            onClick = onDetails,
                            label = { Text("Shared", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Outlined.Groups, null, Modifier.width(14.dp)) },
                        )
                    }
                }
            }
        }
        IconButton(onClick = onDetails) {
            Icon(Icons.Outlined.Info, contentDescription = "Book info and options")
        }
    }
}

@Composable
private fun CloudBookRow(meta: CloudBookMeta, busy: Boolean, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(meta.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    meta.author.ifBlank { null },
                    meta.format.uppercase().ifBlank { null },
                    "${meta.sectionCount} sections".takeIf { meta.sectionCount > 0 },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onDownload, enabled = !busy) {
            Icon(Icons.Outlined.CloudDownload, null, Modifier.width(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (busy) "…" else "Download")
        }
    }
}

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
    canSync: Boolean = false,
    syncBusy: Boolean = false,
    onToggleSync: ((Boolean) -> Unit)? = null,
    onShareToCircle: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (m.author.isNotBlank()) {
                    Text(m.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    listOfNotNull(typeLabel(m.type), m.language.ifBlank { null }, m.format.ifBlank { null }, formatSize(m.sizeBytes)).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (canSync && onToggleSync != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Sync across my devices", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Uploads parsed book chapters privately to your account",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = m.synced, onCheckedChange = onToggleSync, enabled = !syncBusy)
                    }
                }
                if (onShareToCircle != null) {
                    OutlinedButton(onClick = onShareToCircle, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Groups, null, Modifier.width(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share to Circle…")
                    }
                }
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

@Composable
private fun CirclePickerDialog(
    book: ModuleInfo,
    circles: List<Circle>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share “${book.name}”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Choose a Circle to share this book with. Members can download chapters and share notes, highlights, and cross-links.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                circles.forEach { c ->
                    val already = c.id in book.circleIds
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c.id) }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.name, style = MaterialTheme.typography.titleSmall)
                        if (already) Text("Shared", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
