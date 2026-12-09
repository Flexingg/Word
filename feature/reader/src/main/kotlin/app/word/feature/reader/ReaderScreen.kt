@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.reader

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import dev.chrisbanes.haze.rememberHazeState
import app.word.core.designsystem.glassSource
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalHazeState
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.GlassSurface
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.material3.ScaffoldDefaults
import app.word.core.designsystem.LocalBottomChromePadding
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.FormatColorReset
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import app.word.core.designsystem.fluid.AssistChip
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Visibility
import app.word.core.media.VerseLoopState
import kotlinx.coroutines.delay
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.CrossRefPreview
import app.word.core.data.ReaderSettings
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.scriptureTextStyle
import app.word.core.designsystem.container
import app.word.core.markdown.MarkdownDoc
import app.word.core.model.HighlightColor
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import app.word.feature.library.LibraryChapterMenuItem
import app.word.feature.library.LibrarySheet
import app.word.feature.library.LibrarySheetHost
import app.word.feature.library.LibraryVerseMenuItems
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.ui.graphics.Color
import app.word.core.data.Note
import app.word.core.model.CrossLink
import app.word.core.model.LinkEndpointKind
import app.word.core.modules.BookBibleRef
import app.word.feature.library.CrossLinkDialog

/**
 * Slots through which the app adds Circles to the reader without this module knowing the Circles screens: [menu] adds
 * items to the selection's "more" menu, [overlay] is drawn over the page (follow banner, circle layer, dialogs).
 */
class ReaderCircles(
    val menu: @Composable ColumnScope.(bridge: app.word.core.circles.ReaderBridge, range: app.word.core.circles.VerseRange, dismiss: () -> Unit) -> Unit,
    val overlay: @Composable BoxScope.(bridge: app.word.core.circles.ReaderBridge) -> Unit,
)

/**
 * The reader tab / route. [onOpenSearch] and [onOpenSettings] are top-bar actions wired by navigation.
 */
@Composable
fun ReaderScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onNewNote: (kind: NoteKind, anchorStart: Int, anchorEnd: Int) -> Unit,
    onAskDonkey: ((passageContext: String) -> Unit)? = null,
    circles: ReaderCircles? = null,
    onOpenBook: (moduleId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    onOpenLibrary: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
    lexiconViewModel: LexiconViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val importedBooks by viewModel.importedBooks.collectAsStateWithLifecycle()
    val follow by viewModel.followVerse.collectAsStateWithLifecycle()
    val loop by viewModel.loop.collectAsStateWithLifecycle()
    val hiddenMarginNotes by viewModel.hiddenNoteCount.collectAsStateWithLifecycle()
    val followScroll = remember { FollowScroll() }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    var showPicker by remember { mutableStateOf(false) }
    var showBookNotes by remember { mutableStateOf(false) }
    val passage by viewModel.passage.collectAsStateWithLifecycle()
    var footnote by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showColors by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var librarySheet by remember { mutableStateOf<LibrarySheet?>(null) }
    LaunchedEffect(state.selection.isEmpty()) { if (state.selection.isEmpty()) showColors = false }

    BackHandler(enabled = state.selection.isNotEmpty()) { viewModel.clearSelection() }

    // Reading time only runs while the reader is resumed, the screen is on, and the user scrolls or touches.
    var screenOn by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { screenOn = i?.action != Intent.ACTION_SCREEN_OFF }
        }
        val filter = android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) }
        context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(resumed, screenOn) { viewModel.setActive(resumed && screenOn) }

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
                is ReaderEvent.Message -> snackbar.showSnackbar(e.text)
                is ReaderEvent.OpenNote -> onOpenNote(e.id)
                is ReaderEvent.NewNote -> onNewNote(e.kind, e.start, e.end)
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

    FluidScaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            FluidTopBar(scrollBehavior) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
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
                        // Quick way to the notes that reach the book being read (attached to it or mentioning it).
                        val bookNoteCount = passage.countIn(state.currentBook)
                        IconButton(onClick = { showBookNotes = true }) {
                            BadgedBox(badge = { if (bookNoteCount > 0) Badge { Text(bookNoteCount.toString()) } }) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Notes,
                                    contentDescription = if (bookNoteCount > 0) "Notes in this book ($bookNoteCount)" else "Notes in this book",
                                )
                            }
                        }
                        IconButton(onClick = viewModel::listenToCurrentChapter) {
                            Icon(Icons.Outlined.Headphones, contentDescription = "Listen to this chapter")
                        }
                        IconButton(onClick = onOpenSearch) { Icon(Icons.Outlined.Search, contentDescription = "Search") }
                        Box {
                            IconButton(onClick = { showMenu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                val chapterNotes = state.annotations.chapterNoteCount(state.currentBook, state.currentChapter)
                                DropdownMenuItem(
                                    text = { Text("Add chapter note") },
                                    leadingIcon = { Icon(Icons.Outlined.NoteAdd, contentDescription = null) },
                                    onClick = { showMenu = false; viewModel.addChapterNote() },
                                )
                                if (chapterNotes > 0) {
                                    DropdownMenuItem(
                                        text = { Text("Chapter notes ($chapterNotes)") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Notes, contentDescription = null) },
                                        onClick = { showMenu = false; viewModel.openChapterNotes() },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Margin notes") },
                                    leadingIcon = { Icon(Icons.Outlined.ViewSidebar, contentDescription = null) },
                                    trailingIcon = { if (settings.marginNotes) Icon(Icons.Outlined.Check, contentDescription = "On") },
                                    onClick = { showMenu = false; viewModel.setMarginNotes(!settings.marginNotes) },
                                )
                                if (hiddenMarginNotes > 0) {
                                    DropdownMenuItem(
                                        text = { Text("Show hidden margin notes ($hiddenMarginNotes)") },
                                        leadingIcon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                                        onClick = { showMenu = false; viewModel.showHiddenMarginNotes() },
                                    )
                                }
                                LibraryChapterMenuItem {
                                    showMenu = false
                                    librarySheet = LibrarySheet.Commentary(VerseId.of(state.currentBook, state.currentChapter, 1), wholeChapter = true)
                                }
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                                    onClick = { showMenu = false; onOpenSettings() },
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = LocalBottomChromePadding.current)) },
        // The floating chrome owns the bottom inset (LocalBottomChromePadding); content runs beneath it.
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
    ) { padding ->
        // The page scrolls beneath the frosted top bar; only the list and the floating chips are inset by it.
        // The verses are also the blur source for the glass selection island and palette.
        val dir = LocalLayoutDirection.current
        val pageGlass = rememberHazeState()
        Box(
            Modifier.fillMaxSize()
                .padding(start = padding.calculateStartPadding(dir), end = padding.calculateEndPadding(dir))
                .pointerInput(Unit) {
                    // Observe every touch without consuming it, to know the reader is being used.
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            viewModel.onInteraction()
                        }
                    }
                },
        ) {
            CompositionLocalProvider(LocalTopChromePadding provides padding.calculateTopPadding()) {
                Box(Modifier.fillMaxSize().glassSource(pageGlass)) {
                ReaderList(
                    state, settings, viewModel, listState, onFootnote = { m, t -> footnote = m to t }, lexiconViewModel,
                    onOpenNote = onOpenNote,
                    follow = follow,
                    autoScroll = settings.followAlong && follow != null && follow!!.book == state.currentBook &&
                        kotlin.math.abs(follow!!.chapter - state.currentChapter) <= 1,
                    followScroll = followScroll,
                )
                }
            }
            CompositionLocalProvider(LocalHazeState provides pageGlass) {
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding() + 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AnimatedVisibility(visible = followScroll.paused && follow != null && settings.followAlong,
                    enter = scaleIn(FluidSpring.release(), initialScale = 0.8f) + fadeIn(FluidSpring.gentle()),
                    exit = scaleOut(FluidSpring.calm(), targetScale = 0.9f) + fadeOut(FluidSpring.calm()),
                ) {
                    AssistChip(
                        onClick = followScroll::resume,
                        label = { Text("Back to current verse") },
                        leadingIcon = { Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
                loop?.let { l ->
                    AssistChip(
                        onClick = viewModel::cancelLoop,
                        label = { Text("Looping ${l.verseLabel} \u00B7 " + if (l.infinite) "until stopped" else "${l.pass} of ${l.repeats}") },
                        leadingIcon = { Icon(Icons.Outlined.Repeat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Stop looping", modifier = Modifier.size(18.dp)) },
                        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    )
                }
            }
            if (state.loading && state.items.isEmpty()) {
                LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
            }
            circles?.overlay?.invoke(this, viewModel)
            AnimatedVisibility(
                visible = state.selection.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomChromePadding.current).padding(16.dp),
                enter = slideInVertically(FluidSpring.morph()) { it / 2 } + scaleIn(FluidSpring.release(), initialScale = 0.85f) + fadeIn(FluidSpring.gentle()),
                exit = slideOutVertically(FluidSpring.morph()) { it / 2 } + scaleOut(FluidSpring.calm(), targetScale = 0.9f) + fadeOut(FluidSpring.calm()),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AnimatedVisibility(
                        visible = showColors,
                        enter = scaleIn(FluidSpring.release(), initialScale = 0.6f) + fadeIn(FluidSpring.gentle()),
                        exit = scaleOut(FluidSpring.calm(), targetScale = 0.8f) + fadeOut(FluidSpring.calm()),
                    ) {
                        HighlightPalette(
                            onPick = { viewModel.highlightSelection(it); showColors = false },
                        )
                    }
                    SelectionToolbar(
                        count = state.selection.size,
                        onLibrary = { compare ->
                            state.selection.minByOrNull { it.value }?.let { librarySheet = if (compare) LibrarySheet.Compare(it) else LibrarySheet.Commentary(it) }
                        },
                        allBookmarked = state.selection.isNotEmpty() &&
                            state.selection.all { it.value in state.annotations.bookmarks },
                        highlightOpen = showColors,
                        onHighlight = { showColors = !showColors },
                        onNote = viewModel::noteFromSelection,
                        onBookmark = viewModel::toggleBookmarkSelection,
                        onCopy = viewModel::copySelection,
                        onShare = viewModel::shareSelection,
                        onMemorize = viewModel::memorizeSelection,
                        onCrossRefs = viewModel::showCrossRefs,
                        onListen = viewModel::listenFromSelection,
                        onLoop = viewModel::loopSelection,
                        onAskDonkey = onAskDonkey?.let { ask ->
                            {
                                val selectedIds = state.selection.sortedBy { it.value }
                                val selectedSet = selectedIds.toSet()
                                val text = if (selectedIds.isNotEmpty()) {
                                    val first = selectedIds.first()
                                    val last = selectedIds.last()
                                    val bookName = state.books.firstOrNull { it.id == first.book }?.name ?: "Book ${first.book}"
                                    val ref = when {
                                        first == last -> "$bookName ${first.chapter}:${first.verse}"
                                        first.book == last.book && first.chapter == last.chapter ->
                                            "$bookName ${first.chapter}:${first.verse}-${last.verse}"
                                        else -> "$bookName ${first.chapter}:${first.verse}–${last.chapter}:${last.verse}"
                                    }
                                    val body = state.items.filterIsInstance<ReaderItem.Paragraph>()
                                        .flatMap { it.lines }
                                        .flatMap { it.runs }
                                        .filterIsInstance<Run.Words>()
                                        .filter { it.verse in selectedSet }
                                        .joinToString("") { it.text }
                                        .trim()
                                    if (body.isNotEmpty()) "$ref (BSB)\n$body" else "$ref (BSB)"
                                } else ""
                                viewModel.clearSelection()
                                ask(text)
                            }
                        },
                        circlesMenu = circles?.let { c ->
                            { dismiss ->
                                val sel = state.selection.sortedBy { it.value }
                                if (sel.isNotEmpty()) c.menu(this, viewModel, app.word.core.circles.VerseRange(sel.first().value, sel.last().value), dismiss)
                            }
                        },
                        onClose = viewModel::clearSelection,
                    )
                }
            }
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
            passage = passage,
            importedBooks = importedBooks,
            onOpenImportedBook = { bookId -> showPicker = false; onOpenBook(bookId, 0, 0) },
            onOpenLibrary = { showPicker = false; onOpenLibrary() },
        )
    }
    if (showBookNotes) {
        BookNotesSheet(
            bookName = state.books.firstOrNull { it.id == state.currentBook }?.name.orEmpty(),
            book = state.currentBook,
            chapter = state.currentChapter,
            index = passage,
            onOpenNote = { id -> showBookNotes = false; onOpenNote(id) },
            onNewChapterNote = { showBookNotes = false; viewModel.addChapterNote() },
            onDismiss = { showBookNotes = false },
        )
    }
    state.notePicker?.let { picker ->
        NotePickerSheet(
            picker,
            onDismiss = viewModel::dismissNotePicker,
            onPick = { id -> viewModel.dismissNotePicker(); onOpenNote(id) },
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
            onOpenBook = { bookId, section, block ->
                viewModel.dismissCrossRefs()
                onOpenBook(bookId, section, block)
            },
            onAddLink = viewModel::openAddCrossLinkDialog,
            onDeleteLink = viewModel::deleteCrossLink,
            onDeleteCircleLink = viewModel::deleteCircleCrossLink,
        )
        if (cr.showAddDialog) {
            CrossLinkDialog(
                sourceLabel = cr.label,
                installedBooks = cr.installedBooks,
                parser = cr.parser,
                bookNames = cr.bibleBookNames,
                loadSections = viewModel::loadSections,
                loadBlocks = viewModel::loadBlocks,
                loadVersePreview = viewModel::loadVersePreview,
                onSave = viewModel::createBibleCrossLink,
                onDismiss = viewModel::dismissAddCrossLinkDialog,
                initialTab = 1,
                circles = cr.circles,
            )
        }
    }
    LibrarySheetHost(librarySheet, onDismiss = { librarySheet = null })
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
    onOpenNote: (noteId: String) -> Unit,
    follow: VerseId?,
    autoScroll: Boolean,
    followScroll: FollowScroll,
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
            onNoteMark = viewModel::openNotesAt,
            onVerseNumber = viewModel::seekToVerse,
        )
    }

    // Margin notes: cards are placed per item by the view model and drawn inside that item's own list slot.
    val marginOn by viewModel.marginEnabled.collectAsStateWithLifecycle()
    val margin by viewModel.margin.collectAsStateWithLifecycle()
    val parser by viewModel.referenceParser.collectAsStateWithLifecycle()
    val wide = isWideMargin()
    val marginActions = remember(viewModel, onOpenNote, parser) {
        MarginActions(
            onOpen = onOpenNote,
            onDelete = viewModel::deleteNote,
            onHide = viewModel::hideFromMargin,
            onRef = { ref -> viewModel.jumpTo(ref.book, ref.chapter, ref.verseStart) },
            parser = parser,
        )
    }
    val addNote = remember(viewModel) { viewModel::noteFromSelection }
    val selectionStart = remember(state.selection) { state.selection.minByOrNull { it.value } }

    // Follow-along: auto-scroll to keep the spoken verse in a comfortable band of the viewport.
    var followPos by remember { mutableStateOf<FollowPos?>(null) }
    var listTop by remember { mutableFloatStateOf(0f) }
    var listHeight by remember { mutableIntStateOf(0) }
    val onFollowPosition = remember { { v: VerseId, y: Float -> followPos = FollowPos(v, y) } }
    LaunchedEffect(follow, followPos, followScroll.paused, autoScroll) {
        val v = follow ?: return@LaunchedEffect
        if (!autoScroll || followScroll.paused) return@LaunchedEffect
        val pos = followPos?.takeIf { it.verse == v }
        if (pos == null) {
            // Not composed yet: bring its paragraph into view; the paragraph then reports its position.
            val idx = state.items.indexOfFirst { it is ReaderItem.Paragraph && v in it.verses }
            if (idx >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == idx }) listState.animateScrollToItem(idx)
            return@LaunchedEffect
        }
        val h = listHeight.toFloat()
        if (h <= 0f) return@LaunchedEffect
        val y = pos.windowY - listTop
        if (y < h * 0.10f || y > h * 0.70f) listState.animateScrollBy(y - h * 0.30f)
    }
    LaunchedEffect(followScroll.paused) {
        if (followScroll.paused) {
            while (followScroll.msSinceUserScroll() < FollowScroll.PAUSE_MS) delay(200)
            followScroll.expire()
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize()
            .onGloballyPositioned { listTop = it.positionInWindow().y; listHeight = it.size.height }
            .nestedScroll(followScroll.connection),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp + LocalTopChromePadding.current, bottom = 12.dp + LocalBottomChromePadding.current),
    ) {
        items(state.items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is ReaderItem.ChapterHeader -> {
                    val header = @Composable {
                        ChapterHeaderRow(
                            item,
                            noteCount = state.annotations.chapterNoteCount(item.book, item.chapter),
                            onNotes = { viewModel.openChapterNotes(item.book, item.chapter) },
                        )
                    }
                    if (marginOn) MarginRow(wide, margin.cardsFor(item.key), marginActions, content = header) else header()
                }
                is ReaderItem.HeadingItem -> if (settings.showHeadings) {
                    if (marginOn) MarginRow(wide, emptyList(), marginActions) { HeadingRow(item, settings) } else HeadingRow(item, settings)
                }
                is ReaderItem.Paragraph -> {
                    val top = if (item.blankBefore) 20.dp else 8.dp
                    val paragraph = @Composable {
                        ParagraphText(
                            item = item,
                            settings = settings,
                            textStyle = textStyle,
                            selection = state.selection,
                            flash = state.flashVerse,
                            actions = actions,
                            annotations = state.annotations,
                            following = follow,
                            onFollowPosition = onFollowPosition,
                            modifier = Modifier.fillMaxWidth().padding(top = top, bottom = 4.dp),
                        )
                    }
                    if (marginOn) {
                        MarginRow(
                            wide, margin.cardsFor(item.key), marginActions,
                            marginTop = top,
                            addNote = addNote.takeIf { selectionStart != null && selectionStart in item.verses },
                            content = paragraph,
                        )
                    } else {
                        paragraph()
                    }
                }
            }
        }
        item(key = "end") { Box(Modifier.height(120.dp)) }
    }
}

@Composable
private fun ChapterHeaderRow(item: ReaderItem.ChapterHeader, noteCount: Int, onNotes: () -> Unit) {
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
        if (noteCount > 0) {
            AssistChip(
                onClick = onNotes,
                label = { Text(if (noteCount == 1) "Chapter note" else "$noteCount chapter notes") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Notes, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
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
    onLibrary: (compare: Boolean) -> Unit,
    allBookmarked: Boolean,
    highlightOpen: Boolean,
    onHighlight: () -> Unit,
    onNote: () -> Unit,
    onBookmark: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onMemorize: () -> Unit,
    onCrossRefs: () -> Unit,
    onListen: () -> Unit,
    onLoop: (repeats: Int) -> Unit,
    onAskDonkey: (() -> Unit)? = null,
    circlesMenu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? = null,
    onClose: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    var loopChoices by remember { mutableStateOf(false) }
    // A glass island of actions with the close button floating beside it, like the nav island.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassSurface(shape = CircleShape, elevation = 16.dp) {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onHighlight) {
                    Icon(
                        Icons.Outlined.Brush,
                        contentDescription = "Highlight",
                        tint = if (highlightOpen) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                IconButton(onClick = onNote) { Icon(Icons.Outlined.NoteAdd, contentDescription = "Add note") }
                IconButton(onClick = onBookmark) {
                    Icon(
                        if (allBookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (allBookmarked) "Remove bookmark" else "Bookmark",
                    )
                }
                Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More actions") }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false; loopChoices = false }) {
                        if (loopChoices) {
                            Text(
                                "Loop these verses",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                            VerseLoopState.CHOICES.forEach { n ->
                                DropdownMenuItem(
                                    text = { Text(if (n == 0) "Until stopped (\u221E)" else "$n times") },
                                    leadingIcon = { Icon(Icons.Outlined.Repeat, null) },
                                    onClick = { more = false; loopChoices = false; onLoop(n) },
                                )
                            }
                            return@DropdownMenu
                        }
                        if (onAskDonkey != null) {
                            DropdownMenuItem(
                                text = { Text("Ask Balaam's Donkey") },
                                leadingIcon = {
                                    Icon(
                                        com.cor925.donkey.ui.DonkeyIcons.Donkey,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = { more = false; onAskDonkey() },
                            )
                        }
                        LibraryVerseMenuItems { compare -> more = false; onLibrary(compare) }
                        DropdownMenuItem(
                            text = { Text("Copy") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = { more = false; onCopy() },
                        )
                        DropdownMenuItem(
                            text = { Text("Share") }, leadingIcon = { Icon(Icons.Outlined.Share, null) },
                            onClick = { more = false; onShare() },
                        )
                        DropdownMenuItem(
                            text = { Text("Memorize") }, leadingIcon = { Icon(Icons.Outlined.Style, null) },
                            onClick = { more = false; onMemorize() },
                        )
                        DropdownMenuItem(
                            text = { Text("Cross-references") }, leadingIcon = { Icon(Icons.Outlined.Link, null) },
                            onClick = { more = false; onCrossRefs() },
                        )
                        DropdownMenuItem(
                            text = { Text("Listen from here") }, leadingIcon = { Icon(Icons.Outlined.Headphones, null) },
                            onClick = { more = false; onListen() },
                        )
                        DropdownMenuItem(
                            text = { Text("Loop these verses") }, leadingIcon = { Icon(Icons.Outlined.Repeat, null) },
                            onClick = { loopChoices = true },
                        )
                        circlesMenu?.invoke(this, { more = false })
                    }
                }
            }
        }
        GlassSurface(shape = CircleShape, level = GlassLevel.Thick, elevation = 16.dp) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Clear selection ($count)") }
        }
    }
}

/** Colour row shown above the toolbar: clear, then the six highlight colours. */
@Composable
private fun HighlightPalette(onPick: (HighlightColor?) -> Unit) {
    GlassSurface(shape = CircleShape, elevation = 12.dp) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onPick(null) }) {
                Icon(Icons.Outlined.FormatColorReset, contentDescription = "Clear highlight")
            }
            HighlightColor.entries.forEachIndexed { i, c ->
                // Swatches pop in one after another, each with a small overshoot.
                val pop = remember { Animatable(0f) }
                LaunchedEffect(Unit) { delay(i * 28L); pop.animateTo(1f, FluidSpring.release()) }
                IconButton(onClick = { onPick(c) }, modifier = Modifier.semantics { contentDescription = "${c.label} highlight" }) {
                    Box(
                        Modifier.size(28.dp)
                            .graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = pop.value.coerceIn(0f, 1f) }
                            .shadow(6.dp, CircleShape, ambientColor = c.container(), spotColor = c.container())
                            .clip(CircleShape).background(c.container())
                            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)), CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun NotePickerSheet(state: NotePickerState, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                "Notes on ${state.title}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            HorizontalDivider()
            LazyColumn {
                items(state.notes, key = { it.id }) { n ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(n.id) }.padding(horizontal = 24.dp, vertical = 12.dp)) {
                        Text(
                            n.title.ifBlank { MarkdownDoc.preview(n.body, 40).ifBlank { "Untitled note" } },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val preview = MarkdownDoc.preview(n.body, 120)
                        if (preview.isNotBlank() && n.title.isNotBlank()) {
                            Text(
                                preview,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CrossRefSheet(
    state: CrossRefState,
    onDismiss: () -> Unit,
    onClick: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
    onAddLink: () -> Unit,
    onDeleteLink: (String) -> Unit,
    onDeleteCircleLink: (cid: String, xrefId: String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Cross-references for ${state.label}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onAddLink) { Text("+ Add link") }
            }
            HorizontalDivider()
            val nothing = state.myLinks.isEmpty() && state.circleLinks.isEmpty() && state.bookBacklinks.isEmpty() && state.refs.isEmpty()
            when {
                state.loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
                nothing -> Text(
                    "No cross-references, links, or book citations for this verse.",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (state.myLinks.isNotEmpty()) {
                        item(key = "hdr-my-links") { CrossRefSectionLabel("My links") }
                        items(state.myLinks, key = { "my-${it.id}" }) { link ->
                            MyBibleLinkRow(
                                link = link,
                                verseStart = state.verseStart,
                                verseEnd = state.verseEnd,
                                bookTitles = state.bookTitles,
                                onOpenBible = onClick,
                                onOpenBook = onOpenBook,
                                onDelete = { onDeleteLink(link.id) },
                            )
                        }
                    }
                    if (state.circleLinks.isNotEmpty()) {
                        item(key = "hdr-circle-links") { CrossRefSectionLabel("Circle links") }
                        items(state.circleLinks, key = { "cxl-${it.first}-${it.third.id}" }) { (cid, circleName, link) ->
                            CircleBibleLinkRow(
                                circleName = circleName,
                                link = link,
                                verseStart = state.verseStart,
                                verseEnd = state.verseEnd,
                                bookTitles = state.bookTitles,
                                onOpenBible = onClick,
                                onOpenBook = onOpenBook,
                                onDelete = { onDeleteCircleLink(cid, link.id) },
                            )
                        }
                    }
                    if (state.bookBacklinks.isNotEmpty()) {
                        item(key = "hdr-book-cites") { CrossRefSectionLabel("Cited in your books") }
                        itemsIndexed(state.bookBacklinks, key = { i, r -> "cite-${r.bookId}-${r.sectionIdx}-${r.blockIdx}-$i" }) { _, ref ->
                            BookCitationRow(
                                ref = ref,
                                title = state.bookTitles[ref.bookId] ?: ref.bookTitle.ifBlank { ref.bookId },
                                onClick = { onOpenBook(ref.bookId, ref.sectionIdx, ref.blockIdx) },
                            )
                        }
                    }
                    if (state.refs.isNotEmpty()) {
                        item(key = "hdr-bible-refs") { CrossRefSectionLabel("Scripture cross-references") }
                        items(state.refs, key = { "bible-${it.target.start.value}-${it.target.end.value}" }) { ref ->
                            CrossRefRow(ref, onClick = { onClick(ref.target.start) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleBibleLinkRow(
    circleName: String,
    link: app.word.core.circles.CircleCrossLink,
    verseStart: Int,
    verseEnd: Int,
    bookTitles: Map<String, String>,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
    onDelete: () -> Unit,
) {
    val srcIsThisBible = link.sourceKind == "bible" && link.sourceStart <= verseEnd && link.sourceEnd >= verseStart
    val tgtKind = if (srcIsThisBible) link.targetKind else link.sourceKind
    val tgtBookId = if (srcIsThisBible) link.targetBookId else link.sourceBookId
    val tgtSection = if (srcIsThisBible) link.targetSection else link.sourceSection
    val tgtStart = if (srcIsThisBible) link.targetStart else link.sourceStart
    val rawLabel = if (srcIsThisBible) link.targetLabel else link.sourceLabel
    val label = rawLabel.ifBlank {
        if (tgtKind == "book") {
            val title = bookTitles[tgtBookId] ?: tgtBookId.orEmpty()
            "$title · §${(tgtSection ?: 0) + 1}" + if (tgtStart > 0) " ¶$tgtStart" else ""
        } else {
            "Verse $tgtStart"
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                if (tgtKind == "book" && !tgtBookId.isNullOrBlank()) {
                    onOpenBook(tgtBookId, tgtSection ?: 0, tgtStart)
                } else {
                    onOpenBible(VerseId(tgtStart))
                }
            }
            .padding(start = 24.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "$circleName · ${link.authorName.ifBlank { "Member" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (link.note.isNotBlank()) {
                Text(
                    link.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete circle link")
        }
    }
}

@Composable
private fun CrossRefSectionLabel(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun MyBibleLinkRow(
    link: CrossLink,
    verseStart: Int,
    verseEnd: Int,
    bookTitles: Map<String, String>,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
    onDelete: () -> Unit,
) {
    val srcIsThisBible = link.source.kind == LinkEndpointKind.BIBLE &&
        link.source.start <= verseEnd && link.source.end >= verseStart
    val other = if (srcIsThisBible) link.target else link.source
    val rawLabel = if (srcIsThisBible) link.targetLabel else link.sourceLabel
    val label = rawLabel.ifBlank {
        if (other.kind == LinkEndpointKind.BOOK) {
            val title = bookTitles[other.bookId] ?: other.bookId.orEmpty()
            "$title · §${(other.section ?: 0) + 1}" + if (other.start > 0) " ¶${other.start}" else ""
        } else {
            "Verse ${other.start}"
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                if (other.kind == LinkEndpointKind.BOOK && !other.bookId.isNullOrBlank()) {
                    onOpenBook(other.bookId!!, other.section ?: 0, other.start)
                } else {
                    onOpenBible(VerseId(other.start))
                }
            }
            .padding(start = 24.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (link.note.isNotBlank()) {
                Text(
                    link.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete link")
        }
    }
}

@Composable
private fun BookCitationRow(ref: BookBibleRef, title: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp)) {
        val loc = listOfNotNull(
            title,
            ref.sectionTitle.ifBlank { "Section ${ref.sectionIdx + 1}" },
            "¶${ref.blockIdx}".takeIf { ref.blockIdx > 0 },
        ).joinToString(" · ")
        Text(loc, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        if (ref.excerpt.isNotBlank()) {
            Text(
                ref.excerpt,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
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

/** Where the followed verse currently is on screen. A class (not data) so each report re-triggers the scroll effect. */
@Stable
class FollowPos(val verse: VerseId, val windowY: Float)

/**
 * Pause state for follow-along auto-scroll: a manual scroll (drag or fling, never our own animated scrolls)
 * pauses it for [PAUSE_MS]; [resume] ends the pause early ("Back to current verse").
 */
@Stable
class FollowScroll {
    var paused by mutableStateOf(false)
        private set
    private var lastUserScroll = 0L

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            lastUserScroll = android.os.SystemClock.uptimeMillis()
            if (!paused) paused = true
            return Offset.Zero
        }
    }

    fun msSinceUserScroll(): Long = android.os.SystemClock.uptimeMillis() - lastUserScroll
    fun expire() { paused = false }
    fun resume() { paused = false }

    companion object { const val PAUSE_MS = 5_000L }
}
