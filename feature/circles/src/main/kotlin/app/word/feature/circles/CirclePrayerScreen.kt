package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton
import java.time.LocalDate

/** One circle prayer: the request, "I prayed", the updates thread, and marking it answered with a praise note. */
@Composable
fun CirclePrayerScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: CirclePrayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by rememberSaveable { mutableStateOf(false) }
    var answering by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var update by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.gone.collect { onBack() } }
    val p = state.prayer
    val canDelete = p != null && (p.author == state.myUid || state.isOwner)

    CirclesPage(
        title = "Prayer request", onBack = onBack, modifier = modifier, snackbar = snackbar,
        actions = {
            if (p != null && p.author == state.myUid) IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit request") }
            if (canDelete) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete request") }
        },
    ) { padding ->
        if (p == null) {
            Text(if (state.loaded) "This request no longer exists." else "Loading…", Modifier.padding(padding).padding(24.dp))
            return@CirclesPage
        }
        val today = remember { LocalDate.now().toString() }
        val prayedToday = state.myUid != null && p.prayedBy[state.myUid] == today
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(top = padding.calculateTopPadding()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(p.text, style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(p.forWhom?.let { "For $it" }, "from ${p.authorName.ifBlank { "Former member" }}", relativeTime(p.created)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (p.isAnswered) {
                FluidGroup {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Answered ${relativeTime(p.answered)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(p.praise ?: "Praise God!", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Text(
                prayedSummary(p, state.names, today).ifEmpty { "Nobody has prayed yet" },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!p.isAnswered) {
                    Button(onClick = viewModel::iPrayed, enabled = !prayedToday) { Text(if (prayedToday) "You prayed today" else "I prayed") }
                    OutlinedButton(onClick = { answering = true }) { Text("Mark answered") }
                }
            }

            FluidSectionHeader("Updates")
            if (state.updates.isEmpty()) {
                Text("No updates yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FluidGroup {
                    state.updates.forEachIndexed { i, u ->
                        if (i > 0) FluidGroupDivider()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(u.text, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                u.authorName.ifBlank { "Former member" } + " · " + relativeTime(u.created),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = update, onValueChange = { update = it.take(1000) }, label = { Text("Post an update") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.weight(1f),
                )
                FilledTonalButton(onClick = { viewModel.postUpdate(update); update = "" }, enabled = update.isNotBlank()) { Text("Post") }
            }
        }
        if (editing) {
            var text by rememberSaveable { mutableStateOf(p.text) }
            var forWhom by rememberSaveable { mutableStateOf(p.forWhom.orEmpty()) }
            AlertDialog(
                onDismissRequest = { editing = false },
                title = { Text("Edit request") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = text, onValueChange = { text = it.take(2000) }, label = { Text("Request") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = forWhom, onValueChange = { forWhom = it.take(80) }, label = { Text("For (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton(onClick = { editing = false; viewModel.edit(text, forWhom.ifBlank { null }) }, enabled = text.isNotBlank()) { Text("Save") } },
                dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
            )
        }
        if (answering) {
            var praise by rememberSaveable { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { answering = false },
                title = { Text("Praise God") },
                text = {
                    OutlinedTextField(
                        value = praise, onValueChange = { praise = it.take(1000) }, label = { Text("How was it answered? (optional)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), minLines = 3, modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = { TextButton(onClick = { answering = false; viewModel.answer(praise) }) { Text("Mark answered") } },
                dismissButton = { TextButton(onClick = { answering = false }) { Text("Cancel") } },
            )
        }
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Delete this request?") },
                text = { Text("It and its updates are removed for everyone in the circle.") },
                confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            )
        }
    }
}
