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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.CatechismItem
import app.word.core.data.MemoryCard
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.catechism.CatechismCaps
import app.word.core.model.memory.ProgressiveCloze
import app.word.feature.notes.MarkdownView
import kotlinx.coroutines.launch

/** An item the editor dialog is open for: [itemId] null means a new one, [number] is its suggested number. */
private data class ItemDraft(val itemId: String?, val number: Int, val question: String, val answer: String)

/**
 * One catechism: its description, progress and every question with its answer. Verse references in the answers are
 * tappable and open a sheet with the verse. The ⋮ menu has edit, memorize all, recite, import, export, share and delete.
 * [onShareToCircle] is null in a build without circles. [onSetQuestionOfWeek] is offered only for a catechism that came from or went to a circle.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatechismDetailScreen(
    onBack: () -> Unit,
    onReview: (catechismId: String) -> Unit,
    onRecite: (catechismId: String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int) -> Unit,
    onShareToCircle: ((catechismId: String) -> Unit)?,
    onSetQuestionOfWeek: ((catechismId: String, itemId: String) -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: CatechismDetailViewModel = hiltViewModel(),
    refs: RefSheetViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val parser by refs.parser.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf<ItemDraft?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteItem by remember { mutableStateOf<CatechismItem?>(null) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.deleted.collect { if (it) onBack() } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri -> if (uri != null) viewModel.export(uri) }
    val reimport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) viewModel.importInto(uri) }
    val catechism = state.catechism

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FluidTopBar(scroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(catechism?.title ?: "Catechism", maxLines = 1) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    actions = {
                        if (catechism != null) {
                            if (state.cards.isNotEmpty()) IconButton(onClick = { onReview(viewModel.id) }) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Review this catechism") }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Edit title and description") }, onClick = { menu = false; editing = true })
                                    DropdownMenuItem(text = { Text("Memorize all") }, onClick = { menu = false; viewModel.memorizeAll() })
                                    DropdownMenuItem(text = { Text("Recite") }, enabled = catechism.items.isNotEmpty(), onClick = { menu = false; onRecite(viewModel.id) })
                                    if (onShareToCircle != null) DropdownMenuItem(text = { Text("Share with a circle") }, onClick = { menu = false; onShareToCircle(viewModel.id) })
                                    DropdownMenuItem(
                                        text = { Text("Export as Markdown") },
                                        onClick = { menu = false; export.launch(fileName(catechism.title)) },
                                    )
                                    DropdownMenuItem(text = { Text("Import from Markdown") }, onClick = { menu = false; reimport.launch(MARKDOWN_MIME_TYPES) })
                                    DropdownMenuItem(text = { Text("Delete catechism") }, onClick = { menu = false; confirmDelete = true })
                                }
                            }
                        }
                    },
                    scrollBehavior = scroll,
                )
            }
        },
    ) { inner ->
        if (!state.loaded) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
            return@FluidScaffold
        }
        if (catechism == null) {
            Text("This catechism is gone.", Modifier.padding(inner).padding(24.dp), style = MaterialTheme.typography.bodyLarge)
            return@FluidScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = inner.calculateTopPadding() + 8.dp, bottom = inner.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (catechism.description.isNotBlank()) {
                        MarkdownView(catechism.description, parser, onRef = refs::show)
                    }
                    val p = state.progress
                    Text(
                        buildString {
                            append("${p.items} ${if (p.items == 1) "question" else "questions"}")
                            if (p.withCards > 0) append(" · ${p.withCards} being memorized · ${p.memorized} memorized")
                            if (catechism.fromCircle) append(" · from a circle")
                        },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { scope.launch { draft = ItemDraft(null, viewModel.nextNumber(), "", "") } }) { Text("Add question") }
                        if (catechism.items.isNotEmpty()) {
                            OutlinedButton(onClick = { onRecite(viewModel.id) }) { Text("Recite") }
                            if (p.withCards < p.items) OutlinedButton(onClick = viewModel::memorizeAll) { Text("Memorize all") }
                        }
                    }
                }
            }
            if (catechism.items.isEmpty()) item(key = "empty") {
                Text(
                    "No questions yet. Add one, or import a Markdown file from the ⋮ menu.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            items(catechism.items, key = { it.id }) { item ->
                ItemCard(
                    item, card = state.cards[item.id], now = state.now, parser = parser, onRef = refs::show,
                    onEdit = { draft = ItemDraft(item.id, item.number, item.question, item.answerMd) },
                    onMemorize = { viewModel.memorizeItem(item.id) }, onForget = { viewModel.forgetItem(item.id) },
                    onDelete = { confirmDeleteItem = item },
                    onQuestionOfWeek = if (onSetQuestionOfWeek != null && catechism.fromCircle) { { onSetQuestionOfWeek(viewModel.id, item.id) } } else null,
                )
            }
        }
    }

    RefSheetHost(refs, onOpenReader) { scope.launch { snackbar.showSnackbar(it) } }

    if (editing && catechism != null) {
        EditCatechismDialog(catechism.title, catechism.description, onDismiss = { editing = false }, onSave = { t, d -> editing = false; viewModel.rename(t, d) })
    }
    draft?.let { d ->
        ItemEditorDialog(
            d, parser = parser, onRef = refs::show, onDismiss = { draft = null },
            onSave = { number, q, a -> draft = null; viewModel.saveItem(d.itemId, number, q, a) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this catechism?") },
            text = { Text("Its questions and memory cards are removed. A copy you shared with a circle stays there.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    confirmDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItem = null },
            title = { Text("Delete Q${item.number}?") },
            text = { Text("The question and its memory card are removed.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteItem(item.id); confirmDeleteItem = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDeleteItem = null }) { Text("Cancel") } },
        )
    }
}

private fun fileName(title: String): String =
    title.trim().replace(Regex("[^A-Za-z0-9 _-]"), "").trim().replace(' ', '-').ifEmpty { "catechism" } + ".md"

@Composable
private fun ItemCard(
    item: CatechismItem,
    card: MemoryCard?,
    now: Long,
    parser: app.word.core.model.ReferenceParser?,
    onRef: (app.word.core.model.BibleRef) -> Unit,
    onEdit: () -> Unit,
    onMemorize: () -> Unit,
    onForget: () -> Unit,
    onDelete: () -> Unit,
    onQuestionOfWeek: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "Q${item.number}. ${item.question}", Modifier.weight(1f).padding(top = 8.dp), style = MaterialTheme.typography.titleMedium,
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Actions for question ${item.number}") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                        if (card == null) DropdownMenuItem(text = { Text("Memorize this question") }, onClick = { menu = false; onMemorize() })
                        else DropdownMenuItem(text = { Text("Stop memorizing") }, onClick = { menu = false; onForget() })
                        if (onQuestionOfWeek != null) DropdownMenuItem(text = { Text("Question of the week…") }, onClick = { menu = false; onQuestionOfWeek() })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            Box(Modifier.padding(end = 12.dp)) {
                if (item.answerMd.isBlank()) Text("No answer yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else MarkdownView(item.answerMd, parser, onRef = onRef)
            }
            Text(
                if (card == null) "Not being memorized" else Deck.status(card, now) + if (card.isNew) "" else " · " + ProgressiveCloze.stageLabel(card.clozeStage),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun EditCatechismDialog(title: String, description: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var t by rememberSaveable { mutableStateOf(title) }
    var d by rememberSaveable { mutableStateOf(description) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit catechism") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = t, onValueChange = { t = it.take(CatechismCaps.TITLE) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    value = d, onValueChange = { d = it.take(CatechismCaps.DESCRIPTION) }, label = { Text("Description (Markdown)") }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(t, d) }, enabled = t.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The item editor: number, question, and the answer in Markdown with a preview that shows the tappable references. */
@Composable
private fun ItemEditorDialog(
    draft: ItemDraft,
    parser: app.word.core.model.ReferenceParser?,
    onRef: (app.word.core.model.BibleRef) -> Unit,
    onDismiss: () -> Unit,
    onSave: (number: Int, question: String, answer: String) -> Unit,
) {
    var number by rememberSaveable(draft.itemId) { mutableStateOf(draft.number.toString()) }
    var question by rememberSaveable(draft.itemId) { mutableStateOf(draft.question) }
    var answer by rememberSaveable(draft.itemId) { mutableStateOf(draft.answer) }
    var preview by rememberSaveable(draft.itemId) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.itemId == null) "New question" else "Edit question") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = number, onValueChange = { number = it.filter(Char::isDigit).take(4) }, label = { Text("Number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = question, onValueChange = { question = it.take(CatechismCaps.QUESTION) }, label = { Text("Question") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Answer", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { preview = !preview }) { Text(if (preview) "Edit" else "Preview") }
                }
                if (preview) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp)) {
                        if (answer.isBlank()) Text("Nothing to preview.", color = MaterialTheme.colorScheme.onSurfaceVariant) else MarkdownView(answer, parser, onRef = onRef)
                    }
                } else {
                    OutlinedTextField(
                        value = answer, onValueChange = { answer = it.take(CatechismCaps.ANSWER) }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Man's chief end is to glorify God (1 Cor 10:31)…") },
                        supportingText = { Text("Markdown. Bible references such as Rom 3:23 become links.") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(number.toIntOrNull() ?: draft.number, question, answer) }, enabled = question.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
