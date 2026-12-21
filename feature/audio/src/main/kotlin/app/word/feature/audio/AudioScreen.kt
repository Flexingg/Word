@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.word.feature.audio

import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidAppear
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidItem
import app.word.core.designsystem.wordPanel
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.LocalBottomChromePadding
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.media.DownloadStatus
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import app.word.core.model.Testament

/** The Listen tab: continue-listening card, a book browser, and downloads management. */
@Composable
fun AudioScreen(onOpenQueue: () -> Unit, openDownloads: Boolean = false, onDownloadsOpened: () -> Unit = {}, modifier: Modifier = Modifier, viewModel: AudioViewModel = hiltViewModel()) {
    val flagCount by viewModel.flagCount.collectAsStateWithLifecycle()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val last by viewModel.last.collectAsStateWithLifecycle()
    val listened by viewModel.listened.collectAsStateWithLifecycle()
    val downloads by viewModel.downloadMap.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(openDownloads) {
        if (openDownloads) { tab = 1; onDownloadsOpened() }
    }
    var testament by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableIntStateOf(-1) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val completedCount = downloads.values.count { it.status == DownloadStatus.Completed }
    LaunchedEffect(completedCount) { viewModel.refreshStorage() }
    val rows = remember(books, downloads) { viewModel.rows(downloads) }

    val appear = rememberAppearState()
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + LocalTopChromePadding.current, bottom = 16.dp + LocalBottomChromePadding.current),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        fluidItem(appear, "continue") {
            ContinueCard(
                title = last?.chapter?.let(viewModel::title),
                positionMs = last?.positionMs ?: 0,
                durationMs = last?.chapter?.let(viewModel::durationOf) ?: 0,
                onContinue = viewModel::resume,
            )
        }
        if (flagCount > 0) {
            fluidItem(appear, "queue") { QueueCard(flagCount, onOpenQueue) }
        }
        fluidItem(appear, "tabs") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Books", "Downloads").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(label) }
                }
            }
        }
        if (tab == 0) {
            fluidItem(appear, "testaments") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Old Testament", "New Testament").forEachIndexed { i, label ->
                        SegmentedButton(
                            selected = testament == i,
                            onClick = { testament = i; expanded = -1 },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
            }
            val shown = rows.filter { (it.book.testament == Testament.OT) == (testament == 0) }
            items(shown, key = { it.book.id }) { row ->
                FluidAppear(appear, "book-${row.book.id}", -1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) {
                BookCard(
                    row = row,
                    expanded = expanded == row.book.id,
                    onToggle = { expanded = if (expanded == row.book.id) -1 else row.book.id },
                    viewModel = viewModel,
                    listened = listened,
                    downloads = downloads,
                )
                }
            }
        } else {
            fluidItem(appear, "notice") {
                val notice by viewModel.downloadNotice.collectAsStateWithLifecycle()
                notice?.let { n ->
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(n, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            androidx.compose.material3.TextButton(onClick = viewModel::dismissDownloadNotice) { Text("OK") }
                        }
                    }
                }
            }
            fluidItem(appear, "storage") {
                StorageCard(storage, onClearCache = viewModel::clearStreamCache)
            }
            fluidItem(appear, "wifi") {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Download on Wi-Fi only", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Queued downloads wait for an unmetered network",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = settings.downloadWifiOnly, onCheckedChange = viewModel::setWifiOnly)
                    }
                }
            }
            fluidItem(appear, "all") {
                val total = viewModel.manifest.totals()
                val size = formatBytes(total.bytes)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::downloadAll) {
                        Icon(Icons.Outlined.Download, contentDescription = null)
                        Text(if (size.isEmpty()) "  Download whole Bible" else "  Download whole Bible ($size)")
                    }
                    OutlinedButton(onClick = { confirmDeleteAll = true }, enabled = downloads.isNotEmpty()) { Text("Delete all") }
                }
            }
            val withDownloads = rows.filter { it.downloaded + it.active + it.failed + it.stopped > 0 }
            if (withDownloads.isEmpty()) {
                fluidItem(appear, "none") {
                    Text(
                        "No downloads yet. Downloaded chapters play offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(withDownloads, key = { "dl" + it.book.id }) { row ->
                FluidAppear(appear, "dl" + row.book.id, -1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) {
                    DownloadRow(row, onRetry = { viewModel.retry(row.book) }, onDelete = { viewModel.removeBook(row.book) })
                }
            }
        }
    }

    if (confirmDeleteAll) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Delete all downloads?") },
            text = { Text("Chapters can still be streamed, or downloaded again.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.removeAll(); confirmDeleteAll = false }) { Text("Delete") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmDeleteAll = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ContinueCard(title: String?, positionMs: Long, durationMs: Long, onContinue: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    app.word.core.designsystem.fluid.Card(
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.primary, featured = true, motif = BlobShape.FLOWER8),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = scheme.onSurface,
        ),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Continue listening", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            if (title == null) {
                Text("Nothing yet", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Pick a book below to start listening.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            } else {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (durationMs > 0) "${formatClock(positionMs)} of ${formatClock(durationMs)}" else formatClock(positionMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                if (durationMs > 0) {
                    LinearProgressIndicator(progress = { (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
                Button(onClick = onContinue, modifier = Modifier.padding(top = 6.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Text("  Resume")
                }
            }
        }
    }
}

@Composable
private fun BookCard(
    row: BookRow,
    expanded: Boolean,
    onToggle: () -> Unit,
    viewModel: AudioViewModel,
    listened: Set<ChapterRef>,
    downloads: Map<ChapterRef, app.word.core.media.ChapterDownload>,
) {
    val book = row.book
    val fully = row.audioChapters > 0 && row.downloaded >= row.audioChapters
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column {
            Surface(onClick = onToggle, color = androidx.compose.ui.graphics.Color.Transparent) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(book.name, style = MaterialTheme.typography.titleMedium)
                        val parts = listOfNotNull(
                            if (row.audioChapters == 0) "No audio yet" else "${row.audioChapters} ch",
                            formatDuration(row.durationMs).ifEmpty { null },
                            formatBytes(row.bytes).ifEmpty { null },
                        )
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (row.active > 0) {
                            LinearProgressIndicator(progress = { row.downloadPercent }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp))
                        }
                    }
                    when {
                        row.audioChapters == 0 -> {}
                        fully -> IconButton(onClick = { viewModel.removeBook(book) }) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = "Downloaded. Tap to delete download")
                        }
                        else -> IconButton(onClick = { viewModel.downloadBook(book) }) {
                            Icon(Icons.Outlined.Download, contentDescription = "Download ${book.name}")
                        }
                    }
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                }
            }
            if (expanded) {
                FlowRow(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    viewModel.chaptersOf(book).forEach { ref ->
                        val has = viewModel.hasAudio(ref)
                        val done = downloads[ref]?.status == DownloadStatus.Completed
                        FilterChip(
                            selected = ref in listened,
                            enabled = has,
                            onClick = { viewModel.play(ref) },
                            label = { Text(if (has) ref.chapter.toString() else "${ref.chapter} –") },
                            leadingIcon = if (done) ({ Icon(Icons.Outlined.CheckCircle, contentDescription = "Downloaded") }) else null,
                        )
                    }
                }
                if (row.audioChapters < book.chapterCount && row.audioChapters > 0 || row.audioChapters == 0) {
                    Text(
                        "Chapters marked – have no audio yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageCard(info: app.word.core.media.StorageInfo?, onClearCache: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Storage", style = MaterialTheme.typography.titleMedium)
            if (info == null) {
                Text("Calculating…", style = MaterialTheme.typography.bodyMedium)
            } else {
                val used = info.downloadedBytes + info.streamCacheBytes
                LinearProgressIndicator(
                    progress = { if (info.totalBytes > 0) (used.toFloat() / info.totalBytes).coerceIn(0.01f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Downloads: ${formatBytes(info.downloadedBytes).ifEmpty { "0 MB" }}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Streaming cache: ${formatBytes(info.streamCacheBytes).ifEmpty { "0 MB" }} (up to 300 MB)",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${formatBytes(info.freeBytes)} free of ${formatBytes(info.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.TextButton(onClick = onClearCache) { Text("Clear streaming cache") }
            }
        }
    }
}

@Composable
private fun DownloadRow(row: BookRow, onRetry: () -> Unit, onDelete: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.book.name, style = MaterialTheme.typography.titleMedium)
                val status = buildString {
                    append("${row.downloaded} of ${row.audioChapters} chapters")
                    if (row.failed > 0) append(" · ${row.failed} failed")
                    if (row.stopped > 0) append(" · ${row.stopped} stopped")
                    if (row.active > 0) append(" · downloading ${row.active}")
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (row.active > 0) {
                    LinearProgressIndicator(progress = { row.downloadPercent }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp))
                }
            }
            if (row.stopped + row.failed > 0) {
                androidx.compose.material3.TextButton(onClick = onRetry) { Text("Retry") }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, contentDescription = "Delete downloads for ${row.book.name}") }
        }
    }
}

/** Entry to the study queue: verses flagged while listening. */
@Composable
private fun QueueCard(count: Int, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    app.word.core.designsystem.fluid.Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.tertiary, featured = false),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = scheme.onSurface,
        ),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Flag, contentDescription = null, tint = scheme.tertiary)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Study queue", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (count == 1) "1 verse flagged while listening" else "$count verses flagged while listening",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = scheme.tertiary)
        }
    }
}
