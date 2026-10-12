@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.word.feature.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.markdown.EditState
import app.word.core.markdown.MarkdownDoc
import app.word.core.markdown.MarkdownEdit
import app.word.core.model.BibleRef
import app.word.core.model.NoteKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Markdown note editor: title, formatting toolbar, body, preview toggle, tags, debounced autosave.
 * Deleting pops back; the app shows an Undo snackbar.
 */
@Composable
fun NoteEditorScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val parser by viewModel.parser.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flush() }
    val leave = { viewModel.flush(); onBack() }
    BackHandler { leave() }
    val openRef: (BibleRef) -> Unit = { r -> viewModel.flush(); onOpenReader(r.book, r.chapter, r.verseStart) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (state.kind) {
                            NoteKind.VERSE -> "Verse note"
                            NoteKind.CHAPTER -> "Chapter note"
                            NoteKind.FREE -> "Note"
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = viewModel::togglePreview) {
                        Icon(
                            if (state.preview) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                            contentDescription = if (state.preview) "Edit" else "Preview",
                        )
                    }
                    IconButton(onClick = { viewModel.delete(); onBack() }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete note")
                    }
                },
            )
        },
    ) { padding ->
        if (!state.loaded) {
            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
            }
            return@Scaffold
        }
        if (state.missing) {
            Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("This note no longer exists.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onBack) { Text("Back") }
            }
            return@Scaffold
        }
        EditorBody(state, parser, suggestions, viewModel, openRef, onOpenReader, Modifier.padding(padding))
    }
}

@Composable
private fun EditorBody(
    state: EditorUiState,
    parser: app.word.core.model.ReferenceParser?,
    suggestions: List<String>,
    viewModel: NoteEditorViewModel,
    openRef: (BibleRef) -> Unit,
    onOpenReader: (Int, Int, Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var body by remember(state.loaded) { mutableStateOf(TextFieldValue(state.body, TextRange(state.body.length))) }
    var showLink by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.isNew, state.loaded) {
        if (state.isNew && state.kind == NoteKind.FREE) { delay(150); runCatching { focus.requestFocus() } }
    }

    fun apply(edit: (EditState) -> EditState) {
        val v = body
        val r = edit(EditState(v.text, v.selection.min, v.selection.max))
        body = TextFieldValue(r.text, TextRange(r.start, r.end))
        viewModel.onBody(r.text)
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (state.refLabel != null) {
                AssistChip(
                    onClick = {
                        val s = state.anchorStart ?: return@AssistChip
                        onOpenReader(s / 1_000_000, s / 1_000 % 1_000, (s % 1_000).takeIf { it > 0 })
                    },
                    label = { Text(state.refLabel) },
                    leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(18.dp)) },
                )
                if (state.quote.isNotBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Text(
                            state.quote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::onTitle,
                placeholder = { Text("Title") },
                textStyle = MaterialTheme.typography.titleLarge,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            TagEditor(state.tags, suggestions, viewModel)
            if (state.preview) {
                if (state.title.isNotBlank()) {
                    Text(state.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                }
                MarkdownView(
                    markdown = state.body,
                    parser = parser,
                    onRef = openRef,
                    onToggleTask = { line -> viewModel.onBody(MarkdownDoc.toggleTask(state.body, line)); body = TextFieldValue(MarkdownDoc.toggleTask(state.body, line)) },
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it; viewModel.onBody(it.text) },
                    placeholder = { Text("Write in Markdown. Link a verse with [[John 3#16]] or just type John 3:16.") },
                    minLines = 8,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).focusRequester(focus),
                )
            }
        }
        if (!state.preview) {
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FormatButton(Icons.Outlined.FormatBold, "Bold") { apply(MarkdownEdit::bold) }
                FormatButton(Icons.Outlined.FormatItalic, "Italic") { apply(MarkdownEdit::italic) }
                FormatButton(Icons.Outlined.Title, "Heading") { apply(MarkdownEdit::heading) }
                FormatButton(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullet list") { apply(MarkdownEdit::bullet) }
                FormatButton(Icons.Outlined.FormatListNumbered, "Numbered list") { apply(MarkdownEdit::numbered) }
                FormatButton(Icons.Outlined.Checklist, "Checklist") { apply(MarkdownEdit::checklist) }
                FormatButton(Icons.Outlined.FormatQuote, "Quote") { apply(MarkdownEdit::quote) }
                FormatButton(Icons.Outlined.Link, "Link to a verse") { showLink = true }
            }
        }
    }

    if (showLink) {
        VerseLinkDialog(
            viewModel,
            onDismiss = { showLink = false },
            onInsert = { link -> showLink = false; apply { MarkdownEdit.insert(it, link) } },
        )
    }
}

@Composable
private fun FormatButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
}

@Composable
private fun TagEditor(tags: List<String>, suggestions: List<String>, viewModel: NoteEditorViewModel) {
    var draft by remember { mutableStateOf("") }
    fun commit() { viewModel.addTag(draft); draft = "" }
    Column(Modifier.padding(top = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { t ->
                InputChip(
                    selected = false,
                    onClick = { viewModel.removeTag(t) },
                    label = { Text("#$t") },
                    trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Remove tag $t", modifier = Modifier.size(16.dp)) },
                )
            }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { v -> if (v.endsWith(",") || v.endsWith(" ")) { draft = v.dropLast(1); commit() } else draft = v },
            placeholder = { Text("Add tag") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            trailingIcon = {
                if (draft.isNotBlank()) IconButton(onClick = { commit() }) { Icon(Icons.Outlined.Add, contentDescription = "Add tag") }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
        val unused = suggestions.filter { it !in tags && (draft.isBlank() || it.contains(draft.trim(), ignoreCase = true)) }.take(8)
        if (unused.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                unused.forEach { SuggestionChip(onClick = { viewModel.addTag(it); draft = "" }, label = { Text("#$it") }) }
            }
        }
    }
}

/** The "reference picker": type a reference, see the verse, insert a `[[John 3#16]]` link. */
@Composable
private fun VerseLinkDialog(viewModel: NoteEditorViewModel, onDismiss: () -> Unit, onInsert: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val candidate by produceState<RefCandidate?>(null, input) {
        delay(150)
        value = viewModel.resolve(input)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link to a verse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Reference") },
                    placeholder = { Text("John 3:16-18") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val c = candidate
                if (c != null) {
                    Text(c.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (c.text.isNotBlank()) {
                        Text(c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                } else if (input.isNotBlank()) {
                    Text("Not a reference yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { candidate?.let { onInsert(it.wikilink) } }, enabled = candidate != null) { Text("Insert") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
