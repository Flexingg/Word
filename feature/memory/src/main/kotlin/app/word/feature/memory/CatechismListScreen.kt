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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.wordPanel
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors

/** Mime types the import picker offers: Markdown files are often typed as plain text or as an unknown binary. */
internal val MARKDOWN_MIME_TYPES = arrayOf("text/markdown", "text/x-markdown", "text/plain", "application/octet-stream", "*/*")

/** Settings, Study tools, Catechisms: every catechism with create and import. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatechismListScreen(
    onBack: () -> Unit,
    onOpen: (catechismId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CatechismListViewModel = hiltViewModel(),
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var creating by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.opened.collect(onOpen) }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) viewModel.import(uri) }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FluidTopBar(scroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Catechisms") },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    actions = {
                        IconButton(onClick = { importFile.launch(MARKDOWN_MIME_TYPES) }) { Icon(Icons.Outlined.FileOpen, contentDescription = "Import from a Markdown file") }
                        IconButton(onClick = { creating = true }) { Icon(Icons.Outlined.Add, contentDescription = "New catechism") }
                    },
                    scrollBehavior = scroll,
                )
            }
        },
    ) { inner ->
        val list = rows
        if (list == null) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
            return@FluidScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = inner.calculateTopPadding() + 8.dp, bottom = inner.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (list.isEmpty()) item {
                Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "No catechisms yet. Write one here, or import a Markdown file you typed on a computer (a \"# Title\" line, then \"## 1. Question\" headings with the answers below them).",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { creating = true }) { Text("New catechism") }
                        OutlinedButton(onClick = { importFile.launch(MARKDOWN_MIME_TYPES) }) { Text("Import file") }
                    }
                }
            }
            items(list, key = { it.catechism.id }) { row -> CatechismRowCard(row, onClick = { onOpen(row.catechism.id) }) }
        }
    }
    if (creating) NewCatechismDialog(onDismiss = { creating = false }, onCreate = { t, d -> creating = false; viewModel.create(t, d) })
}

/** One catechism as a card: its title, how many questions, how many memorized. */
@Composable
internal fun CatechismRowCard(row: CatechismRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().wordPanel(scheme.tertiary, featured = false),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.catechism.title, style = MaterialTheme.typography.titleMedium)
            Text(summaryLine(row), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

internal fun summaryLine(row: CatechismRow): String {
    val n = row.progress.items
    return buildList {
        add("$n ${if (n == 1) "question" else "questions"}")
        if (row.progress.withCards > 0) add("${row.progress.memorized} memorized")
        if (row.catechism.fromCircle) add("from a circle")
    }.joinToString(" · ")
}

@Composable
internal fun NewCatechismDialog(onDismiss: () -> Unit, onCreate: (title: String, description: String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New catechism") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it.take(200) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    value = description, onValueChange = { description = it.take(4000) }, label = { Text("Description (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(title, description) }, enabled = title.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
