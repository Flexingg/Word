@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.CrossRefPreview
import app.word.core.data.ReaderSettings
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.scriptureTextStyle
import app.word.core.model.VerseId

/**
 * The reader tab / route. [onOpenSearch] and [onOpenSettings] are top-bar actions wired by navigation.
 */
@Composable
fun ReaderScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
    lexiconViewModel: LexiconViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    var showPicker by remember { mutableStateOf(false) }
    var footnote by remember { mutableStateOf<Pair<String, String>?>(null) }

    BackHandler(enabled = state.selection.isNotEmpty()) { viewModel.clearSelection() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            when (e) {
                is ReaderEvent.Copy -> {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Bible", e.text))
                    snackbar.showSnackbar("Copied")
                }
                is ReaderEvent.Share -> {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, e.text)
                        putExtra(Intent.EXTRA_SUBJECT, e.subject)
                    }
                    context.startActivity(Intent.createChooser(send, "Share ${e.subject}"))
                }
            }
        }
    }

    // Apply scroll requests (initial restore, picker / search navigation).
    LaunchedEffect(state.scrollRequest) {
        val r = state.scrollRequest ?: return@LaunchedEffect
        val index = state.items.indexOfFirst { it.key == r.key }
        if (index >= 0) listState.scrollToItem(index, r.offset)
        viewModel.onScrollRequestHandled(r.id)
    }
    // Report the viewport so the VM can update the title, save the position and load more chapters.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                info.visibleItemsInfo.lastOrNull()?.index ?: 0,
            )
        }.collect { (first, offset, last) -> viewModel.onScrolled(first, offset, last) }
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Surface(
                        onClick = { showPicker = true },
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                state.title.ifEmpty { "Read" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Outlined.ArrowDropDown, contentDescription = "Choose book and chapter")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::listenToCurrentChapter) {
                        Icon(Icons.Outlined.Headphones, contentDescription = "Listen to this chapter")
                    }
                    IconButton(onClick = onOpenSearch) { Icon(Icons.Outlined.Search, contentDescription = "Search") }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            ReaderList(state, settings, viewModel, listState, onFootnote = { m, t -> footnote = m to t }, lexiconViewModel)
            if (state.loading && state.items.isEmpty()) {
                LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
            }
            AnimatedVisibility(
                visible = state.selection.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                SelectionToolbar(
                    count = state.selection.size,
                    onCopy = viewModel::copySelection,
                    onShare = viewModel::shareSelection,
                    onCrossRefs = viewModel::showCrossRefs,
                    onListen = viewModel::listenFromSelection,
                    onClose = viewModel::clearSelection,
                )
            }
        }
    }

    if (showPicker) {
        BookPickerSheet(
            books = state.books,
            currentBook = state.currentBook,
            currentChapter = state.currentChapter,
            onPick = { b, c -> showPicker = false; viewModel.jumpTo(b, c) },
            onDismiss = { showPicker = false },
        )
    }
    footnote?.let { (marker, text) ->
        ModalBottomSheet(onDismissRequest = { footnote = null }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).navigationBarsPadding()) {
                Text("Footnote $marker", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
    state.crossRefs?.let { cr ->
        CrossRefSheet(
            cr,
            onDismiss = viewModel::dismissCrossRefs,
            onClick = { id ->
                viewModel.dismissCrossRefs()
                viewModel.jumpTo(id.book, id.chapter, id.verse)
            },
        )
    }
    LexiconSheet(
        viewModel = lexiconViewModel,
        onOccurrenceClick = { id ->
            lexiconViewModel.close()
            viewModel.jumpTo(id.book, id.chapter, id.verse)
        },
    )
}

@Composable
private fun ReaderList(
    state: ReaderUiState,
    settings: ReaderSettings,
    viewModel: ReaderViewModel,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onFootnote: (String, String) -> Unit,
    lexicon: LexiconViewModel,
) {
    val textStyle = remember(settings.fontSizeSp, settings.lineHeightMultiplier) {
        scriptureTextStyle(settings.fontSizeSp, settings.lineHeightMultiplier)
    }
    val actions = remember(viewModel, lexicon) {
        ParagraphActions(
            onWord = { strongs, _ -> lexicon.open(strongs) },
            onFootnote = onFootnote,
            onToggleVerse = viewModel::toggleVerse,
            onLongPressVerse = viewModel::longPressVerse,
        )
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        items(state.items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is ReaderItem.ChapterHeader -> ChapterHeaderRow(item)
                is ReaderItem.HeadingItem -> if (settings.showHeadings) HeadingRow(item, settings)
                is ReaderItem.Paragraph -> ParagraphText(
                    item = item,
                    settings = settings,
                    textStyle = textStyle,
                    selection = state.selection,
                    flash = state.flashVerse,
                    actions = actions,
                    modifier = Modifier.fillMaxWidth().padding(
                        top = when {
                            item.blankBefore -> 20.dp
                            else -> 8.dp
                        },
                        bottom = 4.dp,
                    ),
                )
            }
        }
        item(key = "end") { Box(Modifier.height(120.dp)) }
    }
}

@Composable
private fun ChapterHeaderRow(item: ReaderItem.ChapterHeader) {
    Column(
        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (item.isFirstChapter) {
            Text(
                item.bookName,
                style = MaterialTheme.typography.displaySmall.copy(fontFamily = ScriptureFontFamily),
                textAlign = TextAlign.Center,
            )
        }
        Text(
            if (item.bookName == "Psalms") "Psalm ${item.chapter}" else "Chapter ${item.chapter}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider(Modifier.padding(top = 12.dp, start = 64.dp, end = 64.dp))
    }
}

@Composable
private fun HeadingRow(item: ReaderItem.HeadingItem, settings: ReaderSettings) {
    val base = settings.fontSizeSp
    val scheme = MaterialTheme.colorScheme
    when (item.level) {
        1 -> Text(
            item.text.uppercase(),
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = ScriptureFontFamily, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold,
            ),
            color = scheme.tertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 8.dp),
        )
        2 -> Text(
            item.text,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = ScriptureFontFamily, fontWeight = FontWeight.SemiBold, fontSize = (base * 1.15f).sp,
                lineHeight = (base * 1.5f).sp,
            ),
            color = scheme.onSurface,
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 4.dp),
        )
        3 -> Text(
            item.text,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = ScriptureFontFamily, fontStyle = FontStyle.Italic, fontSize = (base * 0.95f).sp,
            ),
            color = scheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp),
        )
        else -> Text(
            item.text.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold),
            color = scheme.tertiary,
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 0.dp),
        )
    }
}

@Composable
private fun SelectionToolbar(
    count: Int,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onCrossRefs: () -> Unit,
    onListen: () -> Unit,
    onClose: () -> Unit,
) {
    HorizontalFloatingToolbar(
        expanded = true,
        floatingActionButton = {
            FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear selection ($count)")
            }
        },
        content = {
            IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy") }
            IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, contentDescription = "Share") }
            IconButton(onClick = onCrossRefs) { Icon(Icons.Outlined.Link, contentDescription = "Cross-references") }
            IconButton(onClick = onListen) { Icon(Icons.Outlined.Headphones, contentDescription = "Listen from here (approximate)") }
            // Phase 4 (annotations): highlight, note and bookmark are shown disabled for now.
            IconButton(onClick = {}, enabled = false) { Icon(Icons.Outlined.Edit, contentDescription = "Highlight (coming soon)") }
            IconButton(onClick = {}, enabled = false) { Icon(Icons.AutoMirrored.Outlined.Notes, contentDescription = "Note (coming soon)") }
            IconButton(onClick = {}, enabled = false) { Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Bookmark (coming soon)") }
        },
    )
}

@Composable
private fun CrossRefSheet(
    state: CrossRefState,
    onDismiss: () -> Unit,
    onClick: (VerseId) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding()) {
            Text(
                "Cross-references for ${state.label}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            HorizontalDivider()
            when {
                state.loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
                state.refs.isEmpty() -> Text(
                    "No cross-references for this verse.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                else -> LazyColumn {
                    items(state.refs, key = { "${it.target.start.value}-${it.target.end.value}" }) { ref ->
                        CrossRefRow(ref, onClick = { onClick(ref.target.start) })
                    }
                }
            }
        }
    }
}

@Composable
private fun CrossRefRow(ref: CrossRefPreview, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()) {
            Text(ref.target.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("${ref.votes}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            ref.target.text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ScriptureFontFamily, fontSize = 16.sp),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
