@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.notes

import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.fluidSharedBounds
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.wordPanel
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalBottomChromePadding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FormatColorReset
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.FolderZip
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.ExtendedFloatingActionButton
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.word.core.designsystem.fluid.SuggestionChip
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.Bookmark
import app.word.core.data.Highlight
import app.word.core.data.Note
import app.word.core.designsystem.container
import app.word.core.markdown.MarkdownDoc
import androidx.compose.material.icons.outlined.AccountTree
import app.word.core.model.BibleRef
import app.word.core.model.NoteKind
import app.word.core.model.VerseId
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The Notes tab: search, filter chips (All, Verse, Chapter, Free, Bookmarks, Highlights), tag filter and an
 * updated-first list. [onOpenReader] opens a passage; [onOpenNote] edits a note; [onNewNote] starts a free note.
 */
@Composable
fun NotesScreen(
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    /** Opens a wiki page (`home`, `topic`, `tag`, `graph`) with its argument. */
    onOpenWiki: (page: String, arg: String?) -> Unit = { _, _ -> },
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    viewModel: NotesViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val tag by viewModel.tag.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val highlights by viewModel.highlightsByBook.collectAsStateWithLifecycle()
    val parser by viewModel.parser.collectAsStateWithLifecycle()
    val vaultConfigured by viewModel.vaultConfigured.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportZip(uri)
    }
    val openRef: (BibleRef) -> Unit = { r -> onOpenReader(r.book, r.chapter, r.verseStart) }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = LocalTopChromePadding.current)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { viewModel.query.value = it },
                    placeholder = { Text("Search notes") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.query.value = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Export everything (.zip)") },
                            leadingIcon = { Icon(Icons.Outlined.FolderZip, null) },
                            onClick = { menu = false; zipLauncher.launch("word-export.zip") },
                        )
                        if (vaultConfigured) {
                            DropdownMenuItem(
                                text = { Text("Sync vault now") },
                                leadingIcon = { Icon(Icons.Outlined.Sync, null) },
                                onClick = { menu = false; viewModel.syncNow() },
                            )
                        }
                    }
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The personal wiki (topics, tags, graph) is its own page rather than a filter of this list;
                // it leads the row so it is visible without scrolling the chips.
                item {
                    AssistChip(
                        onClick = { onOpenWiki("home", null) },
                        label = { Text("Wiki") },
                        leadingIcon = { Icon(Icons.Outlined.AccountTree, null, Modifier.size(18.dp)) },
                    )
                }
                items(NotesFilter.entries.toList()) { f ->
                    FilterChip(selected = filter == f, onClick = { viewModel.filter.value = f }, label = { Text(f.label) })
                }
            }
            if (filter.showsNotes && tags.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tags, key = { it.tag }) { t ->
                        FilterChip(
                            selected = tag == t.tag,
                            onClick = { viewModel.tag.value = if (tag == t.tag) null else t.tag },
                            label = { Text("#${t.tag} ${t.count}") },
                        )
                    }
                }
            }
            when (filter) {
                NotesFilter.BOOKMARKS -> BookmarksList(bookmarks, viewModel, onOpenReader)
                NotesFilter.HIGHLIGHTS -> HighlightsList(highlights, viewModel, onOpenReader)
                else -> NotesList(notes, query, parser, viewModel, onOpenNote, openRef, onOpenReader, onOpenBook)
            }
        }
        ExtendedFloatingActionButton(
            onClick = onNewNote,
            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
            text = { Text("New note") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = LocalBottomChromePadding.current).padding(16.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomChromePadding.current))
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NotesList(
    notes: List<Note>,
    query: String,
    parser: app.word.core.model.ReferenceParser?,
    viewModel: NotesViewModel,
    onOpenNote: (String) -> Unit,
    onRef: (BibleRef) -> Unit,
    onOpenReader: (Int, Int, Int?) -> Unit,
    onOpenBook: (String, Int, Int) -> Unit,
) {
    if (notes.isEmpty()) {
        EmptyState(if (query.isBlank()) "No notes yet. Select verses in the reader, or tap New note." else "No notes match “$query”.")
        return
    }
    val appear = rememberAppearState()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp + LocalBottomChromePadding.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(notes, key = { _, it -> it.id }) { index, note ->
            val dismiss = rememberSwipeToDismissBoxState(
                confirmValueChange = {
                    if (it == SwipeToDismissBoxValue.EndToStart) { viewModel.deleteNote(note.id); true } else false
                },
            )
            SwipeToDismissBox(
                state = dismiss,
                modifier = Modifier
                    .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                    .fluidAppear(appear, note.id, index),
                enableDismissFromStartToEnd = false,
                backgroundContent = {
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) { Text("Delete", color = MaterialTheme.colorScheme.onErrorContainer) }
                },
            ) {
                NoteCard(note, parser, viewModel, onClick = { onOpenNote(note.id) }, onRef = onRef, onOpenReader = onOpenReader, onOpenBook = onOpenBook)
            }
        }
    }
}

private val DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
private fun NoteCard(
    note: Note,
    parser: app.word.core.model.ReferenceParser?,
    viewModel: NotesViewModel,
    onClick: () -> Unit,
    onRef: (BibleRef) -> Unit,
    onOpenReader: (Int, Int, Int?) -> Unit,
    onOpenBook: (String, Int, Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = when {
        note.kind.isDated -> scheme.secondary
        note.kind == NoteKind.BOOK -> scheme.tertiary
        else -> scheme.primary
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        contentColor = scheme.onSurface,
        // The card grows into the editor when opened and shrinks back on return.
        modifier = Modifier.fluidSharedBounds("note-${note.id}").fillMaxWidth().wordPanel(accent, featured = false),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val start = note.anchorStart
                if (note.kind.isDated) {
                    // Daily and plan-day notes are filed by date, not by passage.
                    DatedLabel(note)
                } else if (note.kind == NoteKind.BOOK && !note.bookId.isNullOrBlank()) {
                    val bookId = note.bookId!!
                    val sec = note.bookSection ?: 0
                    val blk = note.bookStart ?: 0
                    val base = note.bookTitle?.takeIf { it.isNotBlank() } ?: bookId
                    val suffix = buildString {
                        append(" · §").append(sec + 1)
                        if (blk > 0) append(" ¶").append(blk)
                    }
                    AssistChip(
                        onClick = { onOpenBook(bookId, sec, blk) },
                        label = { Text("$base$suffix") },
                        leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(18.dp)) },
                    )
                } else if (note.kind != NoteKind.FREE && start != null) {
                    val id = VerseId(start)
                    AssistChip(
                        onClick = { onOpenReader(id.book, id.chapter, id.verse.takeIf { it > 0 }) },
                        label = { Text(viewModel.refLabel(start, note.anchorEnd)) },
                        leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(18.dp)) },
                    )
                } else {
                    Icon(Icons.AutoMirrored.Outlined.Notes, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                Text(
                    DATE.format(Instant.ofEpochMilli(note.updated).atZone(ZoneId.systemDefault())),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            if (note.title.isNotBlank()) {
                Text(note.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val preview = remember(note.body, parser) { MarkdownDoc.preview(note.body, 220) }
            if (preview.isNotBlank()) {
                val link = scheme.primary
                val text = remember(preview, parser) {
                    val spans = MarkdownDoc.spans(preview, parser)
                    spansToAnnotated(
                        spans,
                        link,
                        scheme.surfaceContainerHighest,
                        onRef,
                        onBookLink = { b -> onOpenBook(b.bookId, b.section, b.start) },
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (note.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    note.tags.take(4).forEach { SuggestionChip(onClick = { viewModel.tag.value = it }, label = { Text("#$it") }) }
                }
            }
        }
    }
}

@Composable
private fun BookmarksList(bookmarks: List<Bookmark>, viewModel: NotesViewModel, onOpenReader: (Int, Int, Int?) -> Unit) {
    if (bookmarks.isEmpty()) {
        EmptyState("No bookmarks yet. Select a verse in the reader and tap the bookmark button.")
        return
    }
    val appear = rememberAppearState()
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp + LocalBottomChromePadding.current)) {
        items(bookmarks, key = { it.id }) { b ->
            val id = VerseId(b.verseId)
            Column(Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, "bm-${b.id}")) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f).clickableRow { onOpenReader(id.book, id.chapter, id.verse) },
                ) {
                    Text(viewModel.refLabel(b.verseId, null), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (b.label.isNotBlank()) Text(b.label, style = MaterialTheme.typography.labelLarge)
                    val text by produceState("", b.verseId) { value = viewModel.snippet(b.verseId, b.verseId) }
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { viewModel.removeBookmark(b) }) {
                    Icon(Icons.Outlined.Bookmark, contentDescription = "Remove bookmark", tint = MaterialTheme.colorScheme.tertiary)
                }
            }
            HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
    }
}

@Composable
private fun HighlightsList(groups: List<BookHighlights>, viewModel: NotesViewModel, onOpenReader: (Int, Int, Int?) -> Unit) {
    if (groups.isEmpty()) {
        EmptyState("No highlights yet. Select verses in the reader and pick a colour.")
        return
    }
    val appear = rememberAppearState()
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp + LocalBottomChromePadding.current)) {
        groups.forEach { g ->
            item(key = "book-${g.book}") {
                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "${g.name} · ${g.items.size}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            items(g.items, key = { "hl-${it.id}" }) { h ->
                Box(Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, "hl-${h.id}")) {
                    HighlightRow(h, viewModel, onOpenReader)
                }
            }
        }
    }
}

@Composable
private fun HighlightRow(h: Highlight, viewModel: NotesViewModel, onOpenReader: (Int, Int, Int?) -> Unit) {
    val id = VerseId(h.start)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(8.dp).fillMaxHeight().clip(CircleShape).background(h.color.container()))
        Column(
            Modifier.weight(1f).padding(start = 12.dp).clickableRow { onOpenReader(id.book, id.chapter, id.verse) },
        ) {
            Text(
                viewModel.refLabel(h.start, h.end) + " · " + h.color.label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            val text by produceState("", h.start, h.end) { value = viewModel.snippet(h.start, h.end) }
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { viewModel.clearHighlight(h) }) {
            Icon(Icons.Outlined.FormatColorReset, contentDescription = "Clear highlight")
        }
    }
}

/** "Monday, Nov 9" for a daily note, "Plan day 5 · Nov 9" for a plan-day note. */
@Composable
private fun DatedLabel(note: Note) {
    val date = note.date?.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d"))
    val text = when {
        note.kind == NoteKind.PLAN && note.planDay != null -> "Plan day ${note.planDay}" + (date?.let { " · $it" } ?: "")
        else -> date ?: "Daily note"
    }
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
