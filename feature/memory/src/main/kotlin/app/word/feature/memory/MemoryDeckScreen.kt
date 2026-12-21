package app.word.feature.memory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.verticalScroll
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
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.wordPanel
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.memory.ProgressiveCloze

/** Every memory verse with search and filters, and the actions on a verse: reset its progress or remove it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MemoryDeckScreen(
    onBack: () -> Unit,
    onReview: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int) -> Unit,
    onOpenCatechisms: () -> Unit,
    onOpenCatechism: (catechismId: String) -> Unit,
    onReviewCatechism: (catechismId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MemoryDeckViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val catechisms by viewModel.catechisms.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val retention by viewModel.retention.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { viewModel.refreshRetention() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("memory_collections", 0) }
    var collection by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<DeckItem?>(null) }
    var sets by remember { mutableStateOf(prefs.all.mapValues { it.value.toString() }) }
    val visible = state.visible.filter { collection.isBlank() || sets[it.card.id] == collection }
    var practice by remember { mutableStateOf<List<DeckItem>>(emptyList()) }
    if (practice.isNotEmpty()) {
        val current = practice.first()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { practice = emptyList() },
            title = { Text(current.reference) },
            text = {
                androidx.compose.runtime.key(current.card.id) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { TypedRecall(current.text) }
                }
            },
            confirmButton = { TextButton(onClick = { practice = practice.drop(1) }) { Text(if (practice.size > 1) "Next" else "Done") } },
            dismissButton = { TextButton(onClick = { practice = emptyList() }) { Text("Close") } },
        )
    }
    editing?.let { item ->
        var name by remember(item.card.id) { mutableStateOf(sets[item.card.id].orEmpty()) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(item.reference) },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Collection (blank to remove)") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                if (name.isBlank()) prefs.edit().remove(item.card.id).apply()
                else prefs.edit().putString(item.card.id, name.trim()).apply()
                sets = prefs.all.mapValues { it.value.toString() }
                if (collection !in sets.values) collection = ""
                editing = null
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.exportCsv(uri)
    }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DeckItem?>(null) }
    var confirmReset by remember { mutableStateOf<DeckItem?>(null) }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Memory") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    },
                    actions = {
                        IconButton(onClick = onReview) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Review") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Export deck as CSV") },
                                    onClick = { menu = false; exportCsv.launch("memory-verses.csv") },
                                )
                            }
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { inner ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
            return@FluidScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = inner.calculateTopPadding() + 8.dp, bottom = inner.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "catechisms") {
                CatechismsSection(catechisms, onOpenAll = onOpenCatechisms, onOpen = onOpenCatechism, onReview = onReviewCatechism)
            }
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        with(state.counts) { "$total verses · $due due · $new new · $mature mature" },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(retention, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (name in sets.values.distinct().sorted()) {
                            FilterChip(selected = collection == name, onClick = { collection = if (collection == name) "" else name }, label = { Text(name) })
                        }
                        TextButton(onClick = { practice = visible }, enabled = visible.isNotEmpty()) { Text("Practice list") }
                        val missed = visible.filter { it.card.schedule.lapses > 0 }.sortedByDescending { it.card.schedule.lapses }
                        TextButton(onClick = { practice = missed }, enabled = missed.isNotEmpty()) { Text("Most missed (${missed.size})") }
                    }
                    OutlinedTextField(
                        value = query, onValueChange = { viewModel.query.value = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Search verses") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DeckFilter.entries.forEach { f ->
                            FilterChip(selected = f == filter, onClick = { viewModel.filter.value = f }, label = { Text(f.label) })
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (state.items.isEmpty()) "No memory verses yet. Select a verse in the reader, open the ⋮ menu and choose Memorize."
                        else "No verses match.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(visible, key = { it.card.id }) { item ->
                DeckRow(
                    item, state.now, onCollection = { editing = item }, onOpen = { onOpenReader(item.card.verseStart / 1_000_000, item.card.verseStart / 1_000 % 1_000, item.card.verseStart % 1_000) },
                    onReset = { confirmReset = item }, onDelete = { confirmDelete = item },
                )
            }
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove ${item.reference}?") },
            text = { Text("It leaves your memory verses. Your review history for it is kept.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(item.card.id); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
    confirmReset?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmReset = null },
            title = { Text("Reset ${item.reference}?") },
            text = { Text("It becomes a new verse again and starts over with the whole verse showing.") },
            confirmButton = { TextButton(onClick = { viewModel.resetProgress(item.card.id); confirmReset = null }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DeckRow(item: DeckItem, now: Long, onCollection: () -> Unit, onOpen: () -> Unit, onReset: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().wordPanel(if (item.card.isNew) scheme.secondary else scheme.primary, featured = false),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.reference, style = MaterialTheme.typography.titleMedium)
                Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    Deck.status(item.card, now) + if (item.card.isNew) "" else " · " + ProgressiveCloze.stageLabel(item.card.clozeStage),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Actions for ${item.reference}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Set collection") }, onClick = { menu = false; onCollection() })
                    DropdownMenuItem(text = { Text("Reset progress") }, onClick = { menu = false; onReset() })
                    DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

/** The Catechisms section of the Memory screen: each catechism with its progress, and the way to the full list. */
@Composable
private fun CatechismsSection(
    rows: List<CatechismRow>,
    onOpenAll: () -> Unit,
    onOpen: (String) -> Unit,
    onReview: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Catechisms", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onOpenAll) { Text(if (rows.isEmpty()) "Add one" else "All catechisms") }
        }
        if (rows.isEmpty()) {
            Text(
                "Memorize a catechism question by question, with the Bible references in each answer kept visible.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        rows.forEach { row ->
            Card(onClick = { onOpen(row.catechism.id) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.catechism.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(summaryLine(row), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (row.progress.withCards > 0) {
                        IconButton(onClick = { onReview(row.catechism.id) }) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Review ${row.catechism.title}") }
                    }
                }
            }
        }
    }
}
