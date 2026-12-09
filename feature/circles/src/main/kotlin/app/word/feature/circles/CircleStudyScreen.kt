package app.word.feature.circles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Answer
import app.word.core.circles.Extras
import app.word.core.circles.Question
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton

/**
 * A study: the current week's passage from the bundled Bible, the week list, shared verses and notes for that
 * passage, and discussion questions with answers under each. Leading starts Follow-me in the reader.
 */
@Composable
fun CircleStudyScreen(
    onBack: () -> Unit,
    onOpenNote: (cid: String, nid: String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
    viewModel: CircleStudyViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.openNote.collect { onOpenNote(viewModel.cid, it) } }
    LaunchedEffect(viewModel) { viewModel.gone.collect { onBack() } }
    val study = ui.study

    CirclesPage(
        title = study?.title ?: "Study", onBack = onBack, modifier = modifier, snackbar = snackbar,
        actions = {
            if (study != null) {
                IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit study") }
                if (study.createdBy == ui.myUid) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete study") }
            }
        },
    ) { padding ->
        if (study == null) {
            Text(if (ui.loaded) "This study no longer exists." else "Loading…", Modifier.padding(padding).padding(24.dp))
            return@CirclesPage
        }
        val names = viewModel.members.collectAsStateWithLifecycle().value.associate { it.uid to it.displayName }
        val now = remember { System.currentTimeMillis() }
        val leader = study.follow?.takeIf { it.uid != ui.myUid && Extras.followLive(it, now) }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp + LocalBottomChromePadding.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (study.description.isNotBlank()) item { Text(study.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (!study.bookId.isNullOrBlank()) {
                item {
                    OutlinedButton(onClick = { onOpenBook(study.bookId!!, 0, 0) }) {
                        Text("Open ${study.bookTitle?.ifBlank { study.bookId!! } ?: study.bookId!!}")
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.leading) OutlinedButton(onClick = viewModel::stop) { Text("Stop leading") }
                    else Button(onClick = { viewModel.lead(); study.schedule.getOrNull(study.current)?.range?.let { val v = Extras.followTarget(app.word.core.circles.FollowState("", "", it, null, null)); onOpenReader(v.first, v.second, v.third) } }) { Text("Lead in the reader") }
                    FilledTonalButton(onClick = viewModel::meetingNotes) { Text("Meeting notes") }
                }
            }
            if (leader != null) item {
                FluidGroup {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${leader.name.ifBlank { names[leader.uid] ?: "Someone" }} is leading now", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Button(onClick = {
                            viewModel.follow()
                            val bt = Extras.followBookTarget(leader)
                            if (bt != null) onOpenBook(bt.first, bt.second, bt.third)
                            else {
                                val t = Extras.followTarget(leader)
                                onOpenReader(t.first, t.second, t.third)
                            }
                        }) { Text(if (ui.following) "Following" else "Follow") }
                    }
                }
            }

            item { FluidSectionHeader("Weeks") }
            if (study.schedule.isEmpty()) item { Text("No passages yet. Edit the study to add a schedule, one passage per line.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else item {
                FluidGroup {
                    study.schedule.forEachIndexed { i, it ->
                        if (i > 0) FluidGroupDivider()
                        Row(Modifier.fillMaxWidth().clickable { viewModel.setWeek(i) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Week ${it.week ?: (i + 1)}  ${it.label}", Modifier.weight(1f), fontWeight = if (i == study.current) FontWeight.Bold else FontWeight.Normal)
                            if (i == study.current) Text("Current", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (ui.passage.isNotEmpty()) {
                item { FluidSectionHeader(ui.passageLabel) }
                item {
                    FluidGroup {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ui.passage.forEach { (id, text) ->
                                Text("${id % 1000}  $text", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clickable { onOpenReader(id / 1_000_000, id / 1_000 % 1_000, id % 1_000) })
                            }
                        }
                    }
                }
            }

            if (ui.sharedVerses.isNotEmpty()) {
                item { FluidSectionHeader("Shared verses") }
                item { FluidGroup { ui.sharedVerses.forEachIndexed { i, a -> if (i > 0) FluidGroupDivider(); VerseCard(a, onOpen = null) } } }
            }

            item { FluidSectionHeader("Notes for this passage") }
            item {
                FluidGroup {
                    ui.notes.forEachIndexed { i, n ->
                        if (i > 0) FluidGroupDivider()
                        Text(n.title.ifBlank { "Untitled" }, Modifier.fillMaxWidth().clickable { onOpenNote(viewModel.cid, n.id) }.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    if (ui.notes.isNotEmpty()) FluidGroupDivider()
                    TextButton(onClick = viewModel::newStudyNote, modifier = Modifier.padding(horizontal = 8.dp)) { Text("New note for this passage") }
                }
            }

            item { FluidSectionHeader("Discussion questions") }
            ui.questions.forEachIndexed { i, q -> item(key = q.id) { QuestionCard(q, viewModel, ui.myUid, canUp = i > 0, canDown = i < ui.questions.lastIndex) } }
            item { TextButton(onClick = { asking = true }) { Text("Add a question") } }
        }
    }
    if (editing && study != null) {
        StudyEditDialog(
            initialTitle = study.title, initialDescription = study.description, initialSchedule = viewModel.scheduleText(study), confirm = "Save",
            onDismiss = { editing = false }, onSave = { t, d, s -> editing = false; viewModel.edit(t, d, s) },
        )
    }
    if (asking) TextPromptDialog("Add a question", "Question", onDismiss = { asking = false }, onSubmit = { asking = false; viewModel.addQuestion(it) })
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this study?") },
            text = { Text("Its questions and answers are deleted too.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun QuestionCard(q: Question, viewModel: CircleStudyViewModel, myUid: String?, canUp: Boolean, canDown: Boolean) {
    val answers by remember(q.id) { viewModel.answers(q) }.collectAsStateWithLifecycle(emptyList())
    var answering by rememberSaveable(q.id) { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Answer?>(null) }
    FluidGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(q.text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { viewModel.moveQuestion(q, up = true) }, enabled = canUp) { Icon(Icons.Outlined.ArrowUpward, "Move question up") }
                IconButton(onClick = { viewModel.moveQuestion(q, up = false) }, enabled = canDown) { Icon(Icons.Outlined.ArrowDownward, "Move question down") }
                if (q.author == myUid) TextButton(onClick = { viewModel.deleteQuestion(q) }) { Text("Delete") }
            }
            answers.forEach { a ->
                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(a.text, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.authorName.ifBlank { "Former member" } + " · " + relativeTime(a.created), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (a.author == myUid) {
                            TextButton(onClick = { editing = a }) { Text("Edit") }
                            TextButton(onClick = { viewModel.deleteAnswer(q, a) }) { Text("Delete") }
                        }
                    }
                }
            }
            TextButton(onClick = { answering = true }) { Text("Answer") }
        }
    }
    if (answering) TextPromptDialog("Your answer", "Answer", onDismiss = { answering = false }, onSubmit = { answering = false; viewModel.addAnswer(q, it) })
    editing?.let { a -> TextPromptDialog("Edit answer", "Answer", initial = a.text, onDismiss = { editing = null }, onSubmit = { editing = null; viewModel.editAnswer(q, a, it) }) }
}

/** One text field in a dialog. */
@Composable
internal fun TextPromptDialog(title: String, label: String, onDismiss: () -> Unit, onSubmit: (String) -> Unit, initial: String = "") {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text(label) }, minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSubmit(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Title, description and the schedule (one passage per line: "Romans 1", "John 3:16-21"). */
@Composable
internal fun StudyEditDialog(
    initialTitle: String, initialDescription: String, initialSchedule: String, confirm: String,
    onDismiss: () -> Unit, onSave: (title: String, description: String, schedule: String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var description by rememberSaveable { mutableStateOf(initialDescription) }
    var schedule by rememberSaveable { mutableStateOf(initialSchedule) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTitle.isEmpty()) "New study" else "Edit study") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(120) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it.take(2000) }, label = { Text("Description (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = schedule, onValueChange = { schedule = it }, label = { Text("Passages, one per line") },
                    placeholder = { Text("Romans 1\nRomans 2\nRomans 3:1-20") }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                )
                Text("Each line is one week. Lines that aren't a Bible reference are skipped.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, description, schedule) }, enabled = title.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
