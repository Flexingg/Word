@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.library

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.BookReaderBridge
import app.word.core.circles.Circle
import app.word.core.circles.CircleCrossLink
import app.word.core.data.Note
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.GlassSurface
import app.word.core.designsystem.container
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.markdown.MarkdownDoc
import app.word.core.model.CrossLink
import app.word.core.model.HighlightColor
import app.word.core.model.LinkEndpointKind
import app.word.core.model.VerseId
import app.word.core.modules.BlockKind
import app.word.core.modules.BookBibleRef
import app.word.core.modules.BookBlock
import app.word.core.modules.Style
import kotlinx.coroutines.launch

/**
 * Full study reader for imported EPUB / TXT / Markdown books: paragraph highlights, bookmarks,
 * auto-detected clickable Bible reference previews, manual cross-links, chapter/paragraph notes,
 * and independent section reading progress.
 */
@Composable
fun BookReaderScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenBook: (moduleId: String, section: Int, block: Int) -> Unit,
    onOpenNote: (noteId: String) -> Unit,
    onNewBookNote: (bookId: String, bookTitle: String, section: Int, startBlock: Int, endBlock: Int, quote: String) -> Unit,
    modifier: Modifier = Modifier,
    circles: @Composable BoxScope.(BookReaderBridge) -> Unit = {},
    viewModel: BookReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showToc by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var showColors by remember { mutableStateOf(false) }

    LaunchedEffect(state.selection.isEmpty()) { if (state.selection.isEmpty()) showColors = false }
    BackHandler(enabled = state.selection.isNotEmpty()) { viewModel.clearSelection() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { ev ->
            when (ev) {
                is BookReaderEvent.Message -> snackbar.showSnackbar(ev.text)
                is BookReaderEvent.Copy -> {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Book excerpt", ev.text))
                }
                is BookReaderEvent.Share -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, ev.subject)
                        putExtra(Intent.EXTRA_TEXT, ev.text)
                    }
                    context.startActivity(Intent.createChooser(intent, ev.subject))
                }
            }
        }
    }

    LaunchedEffect(state.scrollTargetBlock, state.blocks) {
        val target = state.scrollTargetBlock ?: return@LaunchedEffect
        val idx = state.blocks.indexOfFirst { it.blockIdx == target }
        if (idx >= 0) {
            listState.scrollToItem(idx + 1) // +1 for section header item
            viewModel.consumeScrollTarget()
        }
    }

    val topBarScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = {
                        Column {
                            Text(state.book?.name ?: "Book", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (state.sectionTitle.isNotBlank()) {
                                Text(
                                    state.sectionTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showNotesSheet = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Notes, contentDescription = "Book notes")
                        }
                        IconButton(onClick = { showToc = true }) {
                            Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "Table of contents")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else {
                val baseTextStyle = TextStyle(
                    fontSize = settings.fontSizeSp.sp,
                    lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                )
                val linkColor = MaterialTheme.colorScheme.primary
                val secLinks = state.crossLinks.filter { linkTouchesSectionRoot(it, state.book?.id.orEmpty(), state.currentSection) }
                val secCircleLinks = state.circleLinks.filter { (_, xl) -> circleLinkTouchesSectionRoot(xl, state.book?.id.orEmpty(), state.currentSection) }
                val secNotes = state.notes.filter { (it.bookStart ?: 0) <= 0 }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "sec-header") {
                        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                state.sectionTitle,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (secNotes.isNotEmpty() || secLinks.isNotEmpty() || secCircleLinks.isNotEmpty()) {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (secNotes.isNotEmpty()) {
                                        AssistChip(
                                            onClick = { showNotesSheet = true },
                                            label = { Text("${secNotes.size} section ${if (secNotes.size == 1) "note" else "notes"}") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Notes, null, Modifier.size(16.dp)) },
                                        )
                                    }
                                    secLinks.forEach { link ->
                                        CrossLinkChip(
                                            link = link,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    }
                                    secCircleLinks.forEach { (circle, link) ->
                                        CircleCrossLinkChip(
                                            circle = circle,
                                            link = link,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }

                    itemsIndexed(state.blocks, key = { _, b -> "${b.sectionIdx}-${b.blockIdx}" }) { _, block ->
                        val isSelected = block.blockIdx in state.selection
                        val isFlashed = state.flashBlock == block.blockIdx
                        val hlColor = state.highlights[block.blockIdx]
                        val layerHl = state.circleLayer.ranges.firstOrNull {
                            it.section == state.currentSection && block.blockIdx in it.blockStart..it.blockEnd
                        }?.color
                        val bg = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            isFlashed -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                            hlColor != null -> hlColor.container().copy(alpha = 0.72f)
                            layerHl != null -> layerHl.container().copy(alpha = 0.28f)
                            else -> Color.Transparent
                        }
                        val blockNotes = state.notes.filter {
                            val s = it.bookStart ?: 0
                            val e = it.bookEnd ?: s
                            s > 0 && block.blockIdx in s..e
                        }
                        val blockLinks = state.crossLinks.filter { linkTouchesBlock(it, viewModel.bookId, state.currentSection, block.blockIdx) }
                        val blockCircleLinks = state.circleLinks.filter { (_, xl) -> circleLinkTouchesBlock(xl, viewModel.bookId, state.currentSection, block.blockIdx) }
                        val isBookmarked = block.blockIdx in state.bookmarks

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .then(
                                    when {
                                        isSelected -> Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary), RoundedCornerShape(10.dp))
                                        layerHl != null -> Modifier.border(BorderStroke(1.dp, layerHl.container().copy(alpha = 0.85f)), RoundedCornerShape(10.dp))
                                        else -> Modifier
                                    },
                                )
                                .clickable { viewModel.toggleSelectBlock(block.blockIdx) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val annotated = remember(block, state.autoRefs[block.blockIdx], linkColor) {
                                buildBlockAnnotated(block, state.autoRefs[block.blockIdx].orEmpty(), linkColor, viewModel::tapInlineBibleRef)
                            }
                            val style = when (block.kind) {
                                BlockKind.HEADING -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                BlockKind.SUBHEADING -> MaterialTheme.typography.titleSmall.copy(
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                BlockKind.POETRY -> baseTextStyle
                                BlockKind.PARAGRAPH -> baseTextStyle
                            }
                            Text(
                                text = annotated,
                                style = style,
                                modifier = if (block.kind == BlockKind.POETRY) Modifier.padding(start = 16.dp) else Modifier.fillMaxWidth(),
                            )

                            if (isBookmarked || blockNotes.isNotEmpty() || blockLinks.isNotEmpty() || blockCircleLinks.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isBookmarked) {
                                        Icon(
                                            Icons.Outlined.Bookmark,
                                            contentDescription = "Bookmarked",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    blockNotes.forEach { n ->
                                        AssistChip(
                                            onClick = { onOpenNote(n.id) },
                                            label = {
                                                Text(
                                                    n.title.ifBlank { MarkdownDoc.preview(n.body, 28).ifBlank { "Note" } },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Notes, null, Modifier.size(14.dp)) },
                                        )
                                    }
                                    blockLinks.forEach { link ->
                                        CrossLinkChip(
                                            link = link,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    }
                                    blockCircleLinks.forEach { (circle, link) ->
                                        CircleCrossLinkChip(
                                            circle = circle,
                                            link = link,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "sec-nav") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch { listState.scrollToItem(0) }
                                    viewModel.goToSection(state.currentSection - 1)
                                },
                                enabled = state.currentSection > 0,
                            ) { Text("Previous") }

                            Text(
                                "${state.currentSection + 1} / ${state.toc.size.coerceAtLeast(1)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            FilledTonalButton(
                                onClick = {
                                    scope.launch { listState.scrollToItem(0) }
                                    viewModel.goToSection(state.currentSection + 1)
                                },
                                enabled = state.currentSection < state.toc.lastIndex,
                            ) { Text("Next") }
                        }
                    }
                }
            }

            // Floating selection toolbar at bottom
            AnimatedVisibility(
                visible = state.selection.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
                enter = slideInVertically(FluidSpring.morph()) { it / 2 } + scaleIn(FluidSpring.release(), initialScale = 0.85f) + fadeIn(FluidSpring.gentle()),
                exit = slideOutVertically(FluidSpring.morph()) { it / 2 } + scaleOut(FluidSpring.calm(), targetScale = 0.9f) + fadeOut(FluidSpring.calm()),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnimatedVisibility(visible = showColors) {
                        BookHighlightPalette(onPick = { viewModel.highlightSelection(it); showColors = false })
                    }
                    BookSelectionToolbar(
                        count = state.selection.size,
                        allBookmarked = state.selection.isNotEmpty() && state.selection.all { it in state.bookmarks },
                        highlightOpen = showColors,
                        hasCircles = state.circles.isNotEmpty(),
                        onHighlight = { showColors = !showColors },
                        onBookmark = viewModel::toggleBookmarkSelection,
                        onNote = {
                            val (range, quote) = viewModel.selectionRangeAndQuote() ?: return@BookSelectionToolbar
                            val bookTitle = state.book?.name.orEmpty()
                            val sec = state.currentSection
                            viewModel.clearSelection()
                            onNewBookNote(viewModel.bookId, bookTitle, sec, range.first, range.last, quote)
                        },
                        onCrossLink = viewModel::openCrossLinkDialog,
                        onCopy = viewModel::copySelection,
                        onShare = viewModel::shareSelection,
                        onShareQuote = viewModel::requestShareQuote,
                        onCircleNote = viewModel::requestCircleNote,
                        onClose = viewModel::clearSelection,
                    )
                }
            }
            circles(viewModel)
        }
    }

    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false }) {
            val readSet = state.progress?.readSections.orEmpty()
            Column(Modifier.navigationBarsPadding()) {
                Text(
                    "Table of Contents",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
                HorizontalDivider()
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.toc, key = { it.index }) { sec ->
                        val current = sec.index == state.currentSection
                        val read = sec.index in readSet
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showToc = false
                                    scope.launch { listState.scrollToItem(0) }
                                    viewModel.goToSection(sec.index)
                                }
                                .padding(
                                    start = (24 + (sec.level - 1).coerceIn(0, 4) * 16).dp,
                                    end = 24.dp,
                                    top = 12.dp,
                                    bottom = 12.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                sec.title.ifBlank { "Section ${sec.index + 1}" },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (read) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = "Read",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNotesSheet) {
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 24.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Notes · ${state.sectionTitle}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        showNotesSheet = false
                        onNewBookNote(viewModel.bookId, state.book?.name.orEmpty(), state.currentSection, 0, 0, "")
                    }) {
                        Text("+ Section note")
                    }
                }
                HorizontalDivider()
                if (state.notes.isEmpty() && state.crossLinks.isEmpty() && state.circleLinks.isEmpty()) {
                    Text(
                        "No notes or links in this section yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                } else {
                    LazyColumn {
                        items(state.notes, key = { "n-${it.id}" }) { n ->
                            Column(
                                Modifier.fillMaxWidth().clickable { showNotesSheet = false; onOpenNote(n.id) }.padding(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                val loc = if ((n.bookStart ?: 0) > 0) "¶${n.bookStart}" else "Section note"
                                Text(loc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(n.title.ifBlank { MarkdownDoc.preview(n.body, 50).ifBlank { "Untitled" } }, style = MaterialTheme.typography.titleSmall)
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                        }
                        items(state.crossLinks, key = { "xl-${it.id}" }) { xl ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    Modifier.weight(1f).clickable {
                                        showNotesSheet = false
                                        openCrossLinkOtherSide(
                                            link = xl,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    },
                                ) {
                                    Text("${xl.sourceLabel} → ${xl.targetLabel}", style = MaterialTheme.typography.titleSmall)
                                    if (xl.note.isNotBlank()) {
                                        Text(xl.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                IconButton(onClick = { viewModel.deleteCrossLink(xl.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete link")
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                        }
                        items(state.circleLinks, key = { "cxl-${it.first.id}-${it.second.id}" }) { (circle, cxl) ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    Modifier.weight(1f).clickable {
                                        showNotesSheet = false
                                        openCircleCrossLinkOtherSide(
                                            link = cxl,
                                            currentBookId = viewModel.bookId,
                                            currentSection = state.currentSection,
                                            onOpenBible = { v -> onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 }) },
                                            onOpenBook = onOpenBook,
                                        )
                                    },
                                ) {
                                    Text(
                                        "${circle.name} · ${cxl.authorName.ifBlank { "Member" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                    Text("${cxl.sourceLabel} → ${cxl.targetLabel}", style = MaterialTheme.typography.titleSmall)
                                    if (cxl.note.isNotBlank()) {
                                        Text(cxl.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                IconButton(onClick = { viewModel.deleteCircleCrossLink(circle.id, cxl.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete circle link")
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                        }
                    }
                }
            }
        }
    }

    state.refPreview?.let { preview ->
        ModalBottomSheet(onDismissRequest = viewModel::dismissRefPreview) {
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(preview.label, style = MaterialTheme.typography.titleLarge)
                if (preview.verseText.isNotBlank()) {
                    Text(
                        preview.verseText,
                        style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { viewModel.saveAutoRefAsCrossLink(preview) }) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save cross-link")
                    }
                    FilledTonalButton(onClick = {
                        val v = VerseId(preview.ref.verseStart)
                        viewModel.dismissRefPreview()
                        onOpenReader(v.book, v.chapter, v.verse.takeIf { it > 0 })
                    }) {
                        Text("Open in Bible")
                    }
                }
            }
        }
    }

    if (state.showCrossLinkDialog) {
        CrossLinkDialog(
            sourceLabel = viewModel.currentSourceAnchorLabel(),
            installedBooks = state.installedBooks,
            parser = state.parser,
            bookNames = state.bibleBookNames,
            loadSections = viewModel::loadSections,
            loadBlocks = viewModel::loadBlocks,
            loadVersePreview = viewModel::loadVersePreview,
            onSave = viewModel::saveCrossLinkDraft,
            onDismiss = viewModel::dismissCrossLinkDialog,
            initialTab = 0,
            circles = state.circles,
        )
    }
}

private fun buildBlockAnnotated(
    block: BookBlock,
    refs: List<BookBibleRef>,
    linkColor: Color,
    onTapRef: (BookBibleRef) -> Unit,
): AnnotatedString = buildAnnotatedString {
    append(block.text)
    for (s in block.spans) {
        val start = s.start.coerceIn(0, block.text.length)
        val end = s.end.coerceIn(start, block.text.length)
        if (end > start) {
            addStyle(
                when (s.style) {
                    Style.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                    Style.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                    Style.SMALL_CAPS -> SpanStyle(fontFeatureSettings = "smcp")
                    Style.SUPER -> SpanStyle(fontSize = 0.7.em, baselineShift = BaselineShift.Superscript)
                },
                start,
                end,
            )
        }
    }
    val linkStyles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
    for (ref in refs) {
        val start = ref.startOffset.coerceIn(0, block.text.length)
        val end = ref.endOffset.coerceIn(start, block.text.length)
        if (end > start) {
            addLink(LinkAnnotation.Clickable("bible-ref", linkStyles) { onTapRef(ref) }, start, end)
        }
    }
}

@Composable
private fun CrossLinkChip(
    link: CrossLink,
    currentBookId: String,
    currentSection: Int,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
) {
    val label = otherEndpointLabel(link, currentBookId, currentSection)
    AssistChip(
        onClick = { openCrossLinkOtherSide(link, currentBookId, currentSection, onOpenBible, onOpenBook) },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Link, null, Modifier.size(14.dp)) },
    )
}

private fun otherEndpointIsTarget(link: CrossLink, currentBookId: String, currentSection: Int): Boolean =
    link.source.kind == LinkEndpointKind.BOOK &&
        link.source.bookId == currentBookId &&
        (link.source.section ?: 0) == currentSection

private fun otherEndpointLabel(link: CrossLink, currentBookId: String, currentSection: Int): String =
    if (otherEndpointIsTarget(link, currentBookId, currentSection)) link.targetLabel.ifBlank { "Link" }
    else link.sourceLabel.ifBlank { "Link" }

private fun openCrossLinkOtherSide(
    link: CrossLink,
    currentBookId: String,
    currentSection: Int,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
) {
    val ep = if (otherEndpointIsTarget(link, currentBookId, currentSection)) link.target else link.source
    if (ep.kind == LinkEndpointKind.BIBLE) onOpenBible(VerseId(ep.start))
    else if (!ep.bookId.isNullOrBlank()) onOpenBook(ep.bookId!!, ep.section ?: 0, ep.start)
}

@Composable
private fun CircleCrossLinkChip(
    circle: Circle,
    link: CircleCrossLink,
    currentBookId: String,
    currentSection: Int,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
) {
    val isSrc = link.sourceKind == "book" && link.sourceBookId == currentBookId && (link.sourceSection ?: 0) == currentSection
    val targetLabel = if (isSrc) link.targetLabel else link.sourceLabel
    AssistChip(
        onClick = { openCircleCrossLinkOtherSide(link, currentBookId, currentSection, onOpenBible, onOpenBook) },
        label = { Text("${circle.name}: ${targetLabel.ifBlank { "Link" }}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Groups, null, Modifier.size(14.dp)) },
    )
}

private fun openCircleCrossLinkOtherSide(
    link: CircleCrossLink,
    currentBookId: String,
    currentSection: Int,
    onOpenBible: (VerseId) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
) {
    val isSrc = link.sourceKind == "book" && link.sourceBookId == currentBookId && (link.sourceSection ?: 0) == currentSection
    val kind = if (isSrc) link.targetKind else link.sourceKind
    val bid = if (isSrc) link.targetBookId else link.sourceBookId
    val sec = if (isSrc) link.targetSection else link.sourceSection
    val start = if (isSrc) link.targetStart else link.sourceStart
    if (kind == "bible") onOpenBible(VerseId(start))
    else if (!bid.isNullOrBlank()) onOpenBook(bid, sec ?: 0, start)
}

private fun circleLinkTouchesSectionRoot(link: CircleCrossLink, bookId: String, section: Int): Boolean {
    val srcMatch = link.sourceKind == "book" && link.sourceBookId == bookId && link.sourceSection == section && link.sourceStart <= 0
    val dstMatch = link.targetKind == "book" && link.targetBookId == bookId && link.targetSection == section && link.targetStart <= 0
    return srcMatch || dstMatch
}

private fun circleLinkTouchesBlock(link: CircleCrossLink, bookId: String, section: Int, blockIdx: Int): Boolean {
    val srcMatch = link.sourceKind == "book" && link.sourceBookId == bookId && link.sourceSection == section &&
        link.sourceStart > 0 && blockIdx in link.sourceStart..link.sourceEnd
    val dstMatch = link.targetKind == "book" && link.targetBookId == bookId && link.targetSection == section &&
        link.targetStart > 0 && blockIdx in link.targetStart..link.targetEnd
    return srcMatch || dstMatch
}

private fun linkTouchesSectionRoot(link: CrossLink, bookId: String, section: Int): Boolean {
    val srcMatch = link.source.kind == LinkEndpointKind.BOOK && link.source.bookId == bookId && link.source.section == section && link.source.start <= 0
    val dstMatch = link.target.kind == LinkEndpointKind.BOOK && link.target.bookId == bookId && link.target.section == section && link.target.start <= 0
    return srcMatch || dstMatch
}

private fun linkTouchesBlock(link: CrossLink, bookId: String, section: Int, blockIdx: Int): Boolean {
    val srcMatch = link.source.kind == LinkEndpointKind.BOOK && link.source.bookId == bookId && link.source.section == section &&
        link.source.start > 0 && blockIdx in link.source.start..link.source.end
    val dstMatch = link.target.kind == LinkEndpointKind.BOOK && link.target.bookId == bookId && link.target.section == section &&
        link.target.start > 0 && blockIdx in link.target.start..link.target.end
    return srcMatch || dstMatch
}

@Composable
private fun BookHighlightPalette(onPick: (HighlightColor?) -> Unit) {
    GlassSurface(shape = CircleShape, elevation = 12.dp) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onPick(null) }) {
                Text("✕", style = MaterialTheme.typography.titleMedium)
            }
            HighlightColor.entries.forEach { c ->
                IconButton(onClick = { onPick(c) }) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .shadow(4.dp, CircleShape)
                            .clip(CircleShape)
                            .background(c.container())
                            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)), CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun BookSelectionToolbar(
    count: Int,
    allBookmarked: Boolean,
    highlightOpen: Boolean,
    hasCircles: Boolean,
    onHighlight: () -> Unit,
    onBookmark: () -> Unit,
    onNote: () -> Unit,
    onCrossLink: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onShareQuote: () -> Unit,
    onCircleNote: () -> Unit,
    onClose: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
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
                IconButton(onClick = onNote) {
                    Icon(Icons.Outlined.NoteAdd, contentDescription = "Add note")
                }
                IconButton(onClick = onCrossLink) {
                    Icon(Icons.Outlined.Link, contentDescription = "Add cross-link")
                }
                IconButton(onClick = onBookmark) {
                    Icon(
                        if (allBookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (allBookmarked) "Remove bookmark" else "Bookmark",
                    )
                }
                Box {
                    IconButton(onClick = { more = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More actions")
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        if (hasCircles) {
                            DropdownMenuItem(
                                text = { Text("Share quote to Circle") },
                                leadingIcon = { Icon(Icons.Outlined.FormatQuote, null) },
                                onClick = { more = false; onShareQuote() },
                            )
                            DropdownMenuItem(
                                text = { Text("Circle note") },
                                leadingIcon = { Icon(Icons.Outlined.Groups, null) },
                                onClick = { more = false; onCircleNote() },
                            )
                            HorizontalDivider()
                        }
                        DropdownMenuItem(
                            text = { Text("Copy") },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = { more = false; onCopy() },
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Outlined.Share, null) },
                            onClick = { more = false; onShare() },
                        )
                    }
                }
            }
        }
        GlassSurface(shape = CircleShape, level = GlassLevel.Thick, elevation = 16.dp) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear selection ($count)")
            }
        }
    }
}
