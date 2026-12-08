package app.word.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.catechism.CatechismText
import app.word.feature.notes.MarkdownView
import kotlinx.coroutines.launch

/**
 * Recite mode, the family-table drill: the questions in order, tap to reveal the answer, then mark yourself right or
 * wrong. A wrong answer counts as a Hard review on that question's memory card (when it has one).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatechismReciteScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CatechismReciteViewModel = hiltViewModel(),
    refs: RefSheetViewModel = hiltViewModel(),
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val parser by refs.parser.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val session = ui.session
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FluidTopBar(scroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(if (ui.loaded && !session.finished) "Recite · ${session.index + 1} of ${session.items.size}" else "Recite", maxLines = 1) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    scrollBehavior = scroll,
                )
            }
        },
    ) { inner ->
        val content = Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).padding(horizontal = 16.dp)
        val item = session.current
        when {
            !ui.loaded -> Box(content, contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
            ui.all.isEmpty() -> Column(content, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("There are no questions to recite yet.", style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = onBack, Modifier.padding(top = 12.dp)) { Text("Back") }
            }
            item != null -> Column(content.padding(bottom = inner.calculateBottomPadding() + 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(ui.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(CatechismText.front(item.number, item.question), style = MaterialTheme.typography.titleLarge)
                            if (session.revealed) MarkdownView(item.answerMd.ifBlank { "(no answer written)" }, parser, onRef = refs::show)
                        }
                    }
                }
                if (!session.revealed) {
                    Button(onClick = viewModel::reveal, Modifier.fillMaxWidth()) { Text("Show answer") }
                } else {
                    Text(
                        "Did you get it right?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val scheme = MaterialTheme.colorScheme
                        FilledTonalButton(
                            onClick = { viewModel.mark(false) }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.errorContainer),
                        ) { Text("Missed it") }
                        FilledTonalButton(
                            onClick = { viewModel.mark(true) }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.primaryContainer),
                        ) { Text("Got it") }
                    }
                }
            }
            else -> Column(content.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Card(
                    Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (session.missed.isEmpty()) "All right!" else "Done", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "${session.right.size} right · ${session.missed.size} missed",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (session.missed.isNotEmpty()) Text("Missed questions count as a Hard review on their memory cards.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (session.missed.isNotEmpty()) {
                    val missed = ui.all.filter { it.id in session.missed }.sortedBy { it.number }
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("To practise", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            missed.forEach { Text(CatechismText.front(it.number, it.question), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    Button(onClick = viewModel::retryMissed, Modifier.fillMaxWidth()) { Text("Recite the missed ones") }
                }
                OutlinedButton(onClick = viewModel::again, Modifier.fillMaxWidth()) { Text("Recite from the start") }
                OutlinedButton(onClick = onBack, Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
    RefSheetHost(refs, onOpenReader) { scope.launch { snackbar.showSnackbar(it) } }
}
