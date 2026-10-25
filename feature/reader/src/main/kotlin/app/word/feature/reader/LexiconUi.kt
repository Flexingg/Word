@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.word.feature.reader

import androidx.compose.runtime.CompositionLocalProvider
import app.word.core.designsystem.LocalTopChromePadding
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import app.word.core.designsystem.fluid.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.model.LexiconEntry
import app.word.core.model.VerseId

/** Bottom sheet shown when a word is tapped in the reader (or a `[[G906]]` link is followed). */
@Composable
fun LexiconSheet(
    viewModel: LexiconViewModel,
    onOccurrenceClick: (VerseId) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.strongs == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = state.showOccurrences)
    ModalBottomSheet(onDismissRequest = viewModel::close, sheetState = sheetState) {
        LexiconPane(
            state = state,
            onLink = viewModel::openLink,
            onShowOccurrences = viewModel::showOccurrences,
            onBack = { viewModel.back() },
            onLoadMore = viewModel::loadMore,
            onOccurrenceClick = onOccurrenceClick,
            modifier = Modifier.navigationBarsPadding(),
        )
    }
}

/** Full-screen lexicon entry (deep-linkable route). */
@Composable
fun LexiconScreen(
    onBack: () -> Unit,
    onOccurrenceClick: (VerseId) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LexiconViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(state.strongs ?: "Lexicon") },
                    navigationIcon = {
                        IconButton(onClick = { if (!viewModel.back()) onBack() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalTopChromePadding provides padding.calculateTopPadding()) {
        LexiconPane(
            state = state,
            onLink = viewModel::openLink,
            onShowOccurrences = viewModel::showOccurrences,
            onBack = { viewModel.back() },
            onLoadMore = viewModel::loadMore,
            onOccurrenceClick = onOccurrenceClick,
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        )
        }
    }
}

@Composable
fun LexiconPane(
    state: LexiconUiState,
    onLink: (String) -> Unit,
    onShowOccurrences: () -> Unit,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onOccurrenceClick: (VerseId) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        state.loading -> Box(modifier.padding(top = LocalTopChromePadding.current).fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            LoadingIndicator()
        }
        state.showOccurrences -> OccurrenceList(state, onBack, onLoadMore, onOccurrenceClick, modifier)
        state.entry == null -> Box(modifier.padding(top = LocalTopChromePadding.current).fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
            Text("No lexicon entry for ${state.strongs}", style = MaterialTheme.typography.bodyLarge)
        }
        else -> EntryContent(state.entry, state.count, onLink, onShowOccurrences, modifier)
    }
}

@Composable
private fun EntryContent(
    entry: LexiconEntry,
    count: Int,
    onLink: (String) -> Unit,
    onShowOccurrences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp + LocalTopChromePadding.current, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        entry.strongs,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                    )
                    Text(
                        entry.lemma,
                        style = TextStyle(
                            fontFamily = ScriptureFontFamily,
                            fontSize = 44.sp,
                            lineHeight = 56.sp,
                            fontWeight = FontWeight.Normal,
                            // Hebrew is right-to-left; the direction also keeps "word / variant" ordering right.
                            textDirection = if (entry.isHebrew) TextDirection.Rtl else TextDirection.Ltr,
                        ),
                        textAlign = TextAlign.Center,
                    )
                    if (entry.translit.isNotBlank()) {
                        Text(
                            entry.translit,
                            style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                        )
                    }
                    if (entry.pronunciation.isNotBlank()) {
                        Text(
                            entry.pronunciation,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (count > 0) {
            item {
                FilledTonalButton(onClick = onShowOccurrences, modifier = Modifier.fillMaxWidth()) {
                    Text(if (count == 1) "1 occurrence" else "$count occurrences")
                    Spacer(Modifier.size(8.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, Modifier.size(18.dp))
                }
            }
        }
        item { MarkdownText(Markdown.parse(entry.definition), onLink) }
        if (entry.seeAlso.isNotEmpty()) {
            item {
                Text("See also", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    entry.seeAlso.forEach { code ->
                        AssistChip(onClick = { onLink(code) }, label = { Text(code) })
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun OccurrenceList(
    state: LexiconUiState,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onOccurrenceClick: (VerseId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    EndReached(listState, onLoadMore)
    Column(modifier.padding(top = LocalTopChromePadding.current).fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to entry")
            }
            Column {
                Text(
                    "${state.entry?.lemma.orEmpty()} ${state.strongs.orEmpty()}".trim(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text("${state.count} occurrences", style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(state.occurrences, key = { it.verseId.value }) { row ->
                OccurrenceItem(row, onClick = { onOccurrenceClick(row.verseId) })
            }
            if (state.loadingMore) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                }
            }
        }
    }
}

@Composable
private fun OccurrenceItem(row: OccurrenceRow, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val text = remember(row) { highlighted(row.text, row.highlights, SpanStyle(fontWeight = FontWeight.Bold, color = primary)) }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(row.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ScriptureFontFamily, fontSize = 16.sp))
    }
}

internal fun highlighted(text: String, ranges: List<IntRange>, style: SpanStyle): AnnotatedString =
    buildAnnotatedString {
        append(text)
        for (r in ranges) {
            val s = r.first.coerceIn(0, text.length)
            val e = (r.last + 1).coerceIn(s, text.length)
            if (e > s) addStyle(style, s, e)
        }
    }

/** Calls [onEnd] when the last items of the list come into view. */
@Composable
internal fun EndReached(listState: LazyListState, onEnd: () -> Unit, buffer: Int = 4) {
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - buffer && info.totalItemsCount > 0
        }.collect { if (it) onEnd() }
    }
}

@Composable
fun MarkdownText(blocks: List<MdBlock>, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val linkStyle = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
    )
    val body = MaterialTheme.typography.bodyLarge
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in blocks) {
            val text = remember(b, linkStyle) { inlineText(b.inlines, linkStyle, onLink) }
            when (b) {
                is MdBlock.Paragraph -> Text(text, style = body)
                is MdBlock.Bullet -> Row {
                    Text("•", style = body, modifier = Modifier.padding(end = 10.dp, start = 4.dp))
                    Text(text, style = body, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun inlineText(inlines: List<Inline>, linkStyle: TextLinkStyles, onLink: (String) -> Unit): AnnotatedString =
    buildAnnotatedString {
        for (i in inlines) when (i) {
            is Inline.Text -> append(i.text)
            is Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(i.text) }
            is Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(i.text) }
            is Inline.StrongsLink -> withLink(
                LinkAnnotation.Clickable(tag = i.code, styles = linkStyle) { onLink(i.code) },
            ) { append(i.code) }
        }
    }
