package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Circle
import app.word.core.circles.CirclesRepository
import app.word.core.data.Catechism
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.fluid.FilledTonalButton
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

data class CatechismPublishState(val loaded: Boolean = false, val catechism: Catechism? = null, val circles: List<Circle> = emptyList())

/**
 * Publishing one of the user's catechisms to a circle, and (with [itemId]) making one of its questions the circle's
 * question of the week. Both work on the circle the catechism was published to or learned from.
 */
@HiltViewModel
class CatechismPublishViewModel @Inject constructor(handle: SavedStateHandle, private val repo: CirclesRepository) : ViewModel() {
    val catechismId: String = checkNotNull(handle["catechismId"])
    val itemId: String? = handle["itemId"]

    val state: StateFlow<CatechismPublishState> = combine(repo.circles, repo.myCatechisms) { circles, mine ->
        CatechismPublishState(true, mine.firstOrNull { it.id == catechismId }, circles)
    }.catch { }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CatechismPublishState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun publish(circle: Circle) {
        viewModelScope.launch {
            repo.publishCatechism(circle.id, catechismId).fold(
                onSuccess = {
                    _messages.send(
                        when (it) {
                            is CirclesRepository.Published.New -> "Shared with ${circle.name}"
                            is CirclesRepository.Published.Updated -> "Update shared with ${circle.name}"
                            CirclesRepository.Published.Unchanged -> "${circle.name} already has the latest version"
                        },
                    )
                },
                onFailure = { _messages.send(it.message ?: "That didn't work") },
            )
        }
    }

    /** Sets the question of the week from the user's copy; the circle's catechism id is the copy's source id. */
    fun setQuestion(circle: Circle) {
        val c = state.value.catechism ?: return
        val item = c.item(itemId) ?: return
        val sourceId = c.sourceId ?: return
        viewModelScope.launch {
            repo.setCatechismOfWeek(circle.id, sourceId, item).fold(
                onSuccess = { _messages.send("Q${item.number} is the question of the week in ${circle.name}") },
                onFailure = { _messages.send(it.message ?: "That didn't work") },
            )
        }
    }
}

@Composable
fun CatechismPublishScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: CatechismPublishViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val c = state.catechism
    val questionMode = viewModel.itemId != null
    CirclesPage(
        title = if (questionMode) "Question of the week" else "Share with a circle", onBack = onBack, modifier = modifier, snackbar = snackbar,
    ) { padding ->
        if (c == null) {
            Text(if (state.loaded) "This catechism is gone." else "Loading…", Modifier.padding(padding).padding(24.dp), style = MaterialTheme.typography.bodyLarge)
            return@CirclesPage
        }
        // Question of the week only applies to the circle the catechism is shared in.
        val circles = if (questionMode) state.circles.filter { it.id == c.sourceCircle } else state.circles
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val item = c.item(viewModel.itemId)
                Text(
                    if (questionMode && item != null) "Q${item.number}. ${item.question}" else c.title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (circles.isEmpty()) item {
                Text(
                    when {
                        questionMode -> "Share this catechism with a circle first, or learn it from one, to set its question of the week."
                        else -> "You are not in a circle yet. Create one or join with an invite link from the Circles screen."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                FluidGroup {
                    circles.forEachIndexed { i, circle ->
                        if (i > 0) FluidGroupDivider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(circle.name, style = MaterialTheme.typography.bodyLarge)
                                val shared = c.sourceCircle == circle.id
                                if (!questionMode) {
                                    Text(
                                        when {
                                            shared && !c.fromCircle -> "Shared"
                                            shared -> "Learned from this circle"
                                            else -> "Not shared here yet"
                                        },
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (questionMode) FilledTonalButton(onClick = { viewModel.setQuestion(circle) }) { Text("Set") }
                            else FilledTonalButton(onClick = { viewModel.publish(circle) }) { Text(if (c.sourceCircle == circle.id) "Publish update" else "Share") }
                        }
                    }
                }
            }
        }
    }
}
