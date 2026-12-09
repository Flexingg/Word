package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.NoteKinds
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.TextButton
import app.word.feature.notes.MarkdownView

/**
 * A live shared note. Edits save 600 ms after you stop typing and merge with other people's edits; the presence line
 * shows who else has it open. Preview renders the same Markdown as personal notes (verse references open the reader).
 */
@Composable
fun CircleNoteScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: CircleNoteEditorViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val parser by viewModel.parser.collectAsStateWithLifecycle()
    var preview by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val heading = when (ui.kind) { NoteKinds.JOURNAL -> "Journal"; NoteKinds.MEETING -> "Meeting notes"; else -> "Shared note" }

    CirclesPage(
        title = heading, onBack = onBack, modifier = modifier,
        actions = {
            IconButton(onClick = { preview = !preview }) { Icon(if (preview) Icons.Outlined.Edit else Icons.Outlined.Visibility, if (preview) "Edit" else "Preview") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete note") }
        },
    ) { padding ->
        when {
            ui.missing -> Text("This note was deleted.", Modifier.padding(padding).padding(24.dp))
            !ui.loaded -> Text("Loading…", Modifier.padding(padding).padding(24.dp))
            else -> Column(
                Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ui.bookRef?.let { br ->
                    val loc = buildString {
                        append(br.bookTitle.ifBlank { br.bookId })
                        if (br.sectionTitle.isNotBlank()) append(" · ${br.sectionTitle}")
                        else append(" · §${br.section + 1}")
                        if (br.start > 0) append(" ¶${br.start}")
                    }
                    AssistChip(
                        onClick = { onOpenBook(br.bookId, br.section, br.start) },
                        leadingIcon = { Icon(Icons.Outlined.MenuBook, null) },
                        label = { Text(loc, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                    if (!br.quote.isNullOrBlank()) {
                        Text(
                            br.quote!!,
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = ui.title, onValueChange = viewModel::onTitle, singleLine = true, label = { Text("Title") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
                )
                if (ui.editing.isNotEmpty()) Text(ui.editing + "…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (ui.offline) Text("Offline. Your edits are kept here and merge when you're back online.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                if (preview) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        MarkdownView(
                            markdown = ui.value.text, parser = parser,
                            onRef = { r -> onOpenReader(r.book, r.chapter, r.verseStart) },
                        )
                    }
                } else {
                    androidx.compose.material3.OutlinedTextField(
                        value = ui.value, onValueChange = viewModel::onText,
                        placeholder = { Text("Write together. Markdown works, and so do verse references like John 3:16.") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this note?") },
            text = { Text("It is deleted for everyone in the circle.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
