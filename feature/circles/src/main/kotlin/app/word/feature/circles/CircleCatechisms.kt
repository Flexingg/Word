package app.word.feature.circles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.CatechismOfWeek
import app.word.core.circles.CircleCatechism
import app.word.core.circles.CirclesRepository
import app.word.core.circles.ContractCatechism
import app.word.core.data.Catechism
import app.word.core.data.CatechismItem
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.TextButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A catechism published to the circle, with the user's own copy of it when they learned it. */
data class CircleCatechismRow(val cat: CircleCatechism, val local: Catechism?) {
    val learned: Boolean get() = local != null
    /** "Catechism updated, apply?": the circle has a newer revision than the user's copy. */
    val updateAvailable: Boolean get() = local != null && ContractCatechism.updateAvailable(cat, local.sourceRev)
}

data class CircleCatechismsState(val rows: List<CircleCatechismRow> = emptyList(), val myUid: String? = null)

@HiltViewModel
class CircleCatechismsViewModel @Inject constructor(handle: SavedStateHandle, private val repo: CirclesRepository) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])

    val state: StateFlow<CircleCatechismsState> = combine(repo.catechisms(cid), repo.myCatechisms) { cats, mine ->
        CircleCatechismsState(
            cats.map { c -> CircleCatechismRow(c, mine.firstOrNull { it.sourceCircle == cid && it.sourceId == c.id }) }.sortedByDescending { it.cat.created ?: 0L },
            repo.me?.uid,
        )
    }.catch { }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CircleCatechismsState(myUid = repo.me?.uid))

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private fun report(r: Result<*>, ok: String? = null) {
        viewModelScope.launch { r.exceptionOrNull()?.let { _messages.send(it.message ?: "That didn't work") } ?: ok?.let { _messages.send(it) } }
    }

    fun learn(row: CircleCatechismRow) { viewModelScope.launch { report(repo.learnCatechism(cid, row.cat), "Learning ${row.cat.title}: cards added to Memory") } }

    fun apply(row: CircleCatechismRow) {
        val local = row.local ?: return
        viewModelScope.launch { report(repo.applyCatechismUpdate(local.id, row.cat), "${row.cat.title} updated") }
    }

    fun setQuestionOfWeek(cat: CircleCatechism, item: CatechismItem) {
        viewModelScope.launch { report(repo.setCatechismOfWeek(cid, cat.id, item), "Question of the week set") }
    }

    fun delete(cat: CircleCatechism) { viewModelScope.launch { report(repo.deleteCatechism(cid, cat.id)) } }
}

/** The "Question of the week" block of the circle home. */
internal fun LazyListScope.questionOfWeekItems(week: CatechismOfWeek, names: Map<String, String>) {
    item { FluidSectionHeader("Question of the week") }
    item {
        FluidGroup {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Q${week.number}. ${week.question}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Set by ${names[week.setBy] ?: "a member"} · ${relativeTime(week.at)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The "Catechisms" section of the circle home: published catechisms with Learn this, and an update prompt for learned ones. */
internal fun LazyListScope.catechismItems(
    state: CircleCatechismsState,
    names: Map<String, String>,
    onLearn: (CircleCatechismRow) -> Unit,
    onApply: (CircleCatechismRow) -> Unit,
    onOpenLocal: (String) -> Unit,
    onOpen: (CircleCatechismRow) -> Unit,
) {
    item { FluidSectionHeader("Catechisms") }
    item {
        FluidGroup {
            if (state.rows.isEmpty()) {
                Text(
                    "Nothing shared yet. Open one of your catechisms and choose Share with a circle.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            state.rows.forEachIndexed { i, row ->
                if (i > 0) FluidGroupDivider()
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(row) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.cat.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val n = row.cat.items.size
                        Text(
                            "$n ${if (n == 1) "question" else "questions"} · shared by ${names[row.cat.publishedBy] ?: row.cat.publishedByName.ifBlank { "a member" }}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (row.updateAvailable) Text("Catechism updated, apply?", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    when {
                        !row.learned -> FilledTonalButton(onClick = { onLearn(row) }) { Text("Learn this") }
                        row.updateAvailable -> FilledTonalButton(onClick = { onApply(row) }) { Text("Apply") }
                        else -> TextButton(onClick = { onOpenLocal(row.local!!.id) }) { Text("Open") }
                    }
                }
            }
        }
    }
}

/** The questions of a circle catechism, each with "Set as question of the week"; the publisher or an owner may also remove it. */
@Composable
internal fun CatechismQuestionsDialog(
    cat: CircleCatechism,
    canDelete: Boolean,
    onSetQuestion: (CatechismItem) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(cat.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (cat.description.isNotBlank()) Text(cat.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Tap a question to make it the question of the week.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                cat.items.sortedBy { it.number }.forEach { item ->
                    Text(
                        "Q${item.number}. ${item.question}",
                        Modifier.fillMaxWidth().clickable { onSetQuestion(item) }.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = if (canDelete) { { TextButton(onClick = onDelete) { Text("Remove from circle") } } } else null,
    )
}
