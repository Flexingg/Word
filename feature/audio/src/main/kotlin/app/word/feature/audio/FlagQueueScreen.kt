@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.word.feature.audio

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidAppear
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.rememberAppearState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * The study queue: verses flagged while listening (in the player or car mode), newest first. Each can be read
 * in context, written about in a new verse note, heard again from that verse, or marked done (with Undo).
 * `word://flagged`.
 */
@Composable
fun FlagQueueScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onWriteNote: (verseId: Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FlagQueueViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        viewModel.removed.collect { item ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val r = snackbar.showSnackbar("Done with ${item.label}", actionLabel = "Undo", withDismissAction = false)
                if (r == SnackbarResult.ActionPerformed) viewModel.undo(item)
            }
        }
    }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Study queue") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        if (state.loaded && state.items.isEmpty()) {
            EmptyQueue(Modifier.padding(inner))
            return@FluidScaffold
        }
        val appear = rememberAppearState()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = inner.calculateTopPadding() + 8.dp,
                bottom = inner.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    "Verses you flagged while listening. Read them in context, write about them, or hear them again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
            items(state.items, key = { it.flag.verse.value }) { item ->
                FluidAppear(
                    appear, "flag-${item.flag.verse.value}", -1,
                    Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()),
                ) {
                    FlagCard(
                        item = item,
                        onRead = {
                            val v = item.flag.verse
                            onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 })
                        },
                        onNote = { onWriteNote(item.flag.verse.value) },
                        onListen = { viewModel.listen(item) },
                        onDone = { viewModel.done(item) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun FlagCard(item: FlagItem, onRead: () -> Unit, onNote: () -> Unit, onListen: () -> Unit, onDone: () -> Unit) {
    Card(onClick = onRead, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Flagged " + DateUtils.getRelativeTimeSpanString(
                            item.flag.created, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                        ).toString().replaceFirstChar { it.lowercase() },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDone, modifier = Modifier.semantics { contentDescription = "Done with ${item.label}" }) {
                    Icon(Icons.Outlined.Check, contentDescription = null)
                }
            }
            if (item.text.isNotBlank()) {
                Text(
                    item.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = ScriptureFontFamily,
                    modifier = Modifier.padding(top = 8.dp, end = 10.dp),
                )
            } else if (item.flag.verse.verse == 0) {
                Text(
                    "Flagged at " + formatClock(item.flag.positionMs ?: 0) + " in the chapter's audio",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            FlowRow(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilledTonalButton(onClick = onNote) {
                    Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Write a note", Modifier.padding(start = 8.dp))
                }
                AssistChip(
                    onClick = onRead,
                    label = { Text("Read") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                AssistChip(
                    onClick = onListen,
                    label = { Text("Listen") },
                    leadingIcon = { Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}

@Composable
internal fun EmptyQueue(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.Flag, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp),
            )
            Text(
                "Nothing flagged yet",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                "While listening, tap Flag verse in the player, or hold the screen in car mode. The verse lands here to study later.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
