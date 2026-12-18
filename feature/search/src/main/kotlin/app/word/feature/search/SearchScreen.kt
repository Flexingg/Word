@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.LexiconHit
import app.word.core.data.MarkHit
import app.word.core.data.MarkKind
import app.word.core.data.Note
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.container
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.glassColors
import app.word.core.designsystem.rememberAppearState
import app.word.core.model.BookAnchor
import app.word.core.model.NoteKind
import app.word.core.modules.BookSearchHit

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onGoToPassage: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenLexicon: (String) -> Unit,
    onOpenNote: (noteId: String) -> Unit = {},
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    onAskDonkey: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("search_tools", 0) }
    var saved by remember { mutableStateOf(prefs.getStringSet("queries", null).orEmpty().toSet()) }
    val term = state.query.trim()
    var passages by remember { mutableStateOf(prefs.getString("passages", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }) }
    fun visit(book: Int, chapter: Int, verse: Int?) {
        val id = book * 1000000 + chapter * 1000 + (verse ?: 0)
        passages = (listOf(id) + passages).distinct().take(8)
        prefs.edit().putString("passages", passages.joinToString(",")).apply()
        onGoToPassage(book, chapter, verse)
    }
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 5 && info.totalItemsCount > 0
        }.collect { if (it) viewModel.loadMore() }
    }

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        SearchBar(
            inputField = {
                SearchBarDefaults.InputField(
                    query = state.query,
                    onQueryChange = viewModel::onQueryChange,
                    onSearch = {
                        viewModel.recordSearch(state.query)
                        keyboard?.hide()
                    },
                    expanded = false,
                    onExpandedChange = {},
                    placeholder = { Text("Search verses, books, notes, marks, words") },
                    leadingIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChange("") }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Clear")
                                }
                            }
                            if (onAskDonkey != null) {
                                IconButton(onClick = {
                                    keyboard?.hide()
                                    onAskDonkey(state.query)
                                }) {
                                    Icon(
                                        com.cor925.donkey.ui.DonkeyIcons.Donkey,
                                        contentDescription = "Ask Balaam's Donkey",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else if (state.query.isEmpty()) {
                                Icon(Icons.Outlined.Search, contentDescription = null)
                            }
                        }
                    },
                    modifier = Modifier.focusRequester(focus),
                )
            },
            expanded = false,
            onExpandedChange = {},
            shape = CircleShape,
            colors = SearchBarDefaults.colors(containerColor = glassColors(GlassLevel.Thin).fill),
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 12.dp),
        ) {}

        DomainAndScopeFilterRow(state, viewModel)
        if (term.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(term in saved, {
                    saved = if (term in saved) saved - term else saved + term
                    prefs.edit().putStringSet("queries", saved).apply()
                }, label = { Text(if (term in saved) "Saved ✓" else "Save search") })
                val kinds = when (state.domain) {
                    SearchDomain.NOTES -> app.word.core.model.NoteKind.entries.map { it.name }
                    SearchDomain.MARKS -> listOf("BOOKMARK", "HIGHLIGHT")
                    else -> emptyList()
                }
                for (kind in kinds) FilterChip(state.detail == kind, {
                    viewModel.setDetail(if (state.detail == kind) "" else kind)
                }, label = { Text(kind.lowercase().replaceFirstChar { it.uppercase() }) })
                (saved + state.recentSearches).filter { it.startsWith(term, true) && it != term }.take(3).forEach { suggestion ->
                    FilterChip(false, { viewModel.onQueryChange(suggestion) }, label = { Text(suggestion) })
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            val appear = rememberAppearState()
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                if (state.query.isBlank()) {
                    item {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Text("""Verse search · use "exact phrase" or grace OR mercy""", style = MaterialTheme.typography.bodySmall)
                            if (saved.isNotEmpty()) {
                                Text("Saved searches", style = MaterialTheme.typography.titleSmall)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    saved.sorted().forEach { label ->
                                        FilterChip(false, { viewModel.onQueryChange(label) }, label = { Text(label) })
                                    }
                                }
                            }
                            if (passages.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Recent passages", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    androidx.compose.material3.TextButton(onClick = { prefs.edit().remove("passages").apply(); passages = emptyList() }) { Text("Clear") }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    passages.forEach { id ->
                                        val b = id / 1000000
                                        val c = id / 1000 % 1000
                                        val v = id % 1000
                                        val label = state.books.find { it.id == b }?.name ?: b.toString()
                                        FilterChip(false, { visit(b, c, v.takeIf { it > 0 }) }, label = { Text("$label $c" + if (v > 0) ":$v" else "") })
                                    }
                                }
                            }
                        }
                    }
                    if (state.recentSearches.isNotEmpty()) {
                        item(key = "recent_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Recent searches",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "Clear all",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { viewModel.clearRecentSearches() }
                                        .padding(4.dp),
                                )
                            }
                        }
                        items(state.recentSearches, key = { "recent-$it" }) { q ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.onRecentSelected(q) }
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    q,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    Icons.AutoMirrored.Outlined.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                            )
                        }
                        item(key = "hints_spacing") {
                            Box(Modifier.padding(top = 12.dp))
                        }
                    }
                    item(key = "hint") { Hints() }
                } else {
                    when (state.domain) {
                        SearchDomain.ALL -> {
                            state.reference?.let { r ->
                                item(key = "ref") {
                                    Box(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "ref-" + r.label, 0),
                                    ) {
                                        ReferenceCard(r.label) {
                                            viewModel.recordSearch(state.query)
                                            visit(r.ref.book, r.ref.chapter, r.ref.verseStart)
                                        }
                                    }
                                }
                            }
                            state.strongs?.let { h ->
                                item(key = "strongs") {
                                    StrongsCard(h) {
                                        viewModel.recordSearch(state.query)
                                        onOpenLexicon(h.code)
                                    }
                                }
                            }
                            if (state.lexiconHits.isNotEmpty()) {
                                item(key = "hdr_words") {
                                    SectionHeader(
                                        title = "Words",
                                        onSeeAll = { viewModel.setDomain(SearchDomain.WORDS) },
                                    )
                                }
                                itemsIndexed(state.lexiconHits, key = { i, it -> "word-${it.strongs}-$i" }) { i, hit ->
                                    Column(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "word-${hit.strongs}", i),
                                    ) {
                                        LexiconItem(hit, onClick = {
                                            viewModel.recordSearch(state.query)
                                            onOpenLexicon(hit.strongs)
                                        })
                                        HorizontalDivider(
                                            Modifier.padding(horizontal = 24.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                            if (state.noteHits.isNotEmpty()) {
                                item(key = "hdr_notes") {
                                    SectionHeader(
                                        title = "Notes",
                                        onSeeAll = { viewModel.setDomain(SearchDomain.NOTES) },
                                    )
                                }
                                itemsIndexed(state.noteHits, key = { _, it -> "note-${it.id}" }) { i, note ->
                                    Column(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "note-${note.id}", i),
                                    ) {
                                        NoteItem(note, term, onClick = {
                                            viewModel.recordSearch(state.query)
                                            onOpenNote(note.id)
                                        })
                                        HorizontalDivider(
                                            Modifier.padding(horizontal = 24.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                            if (state.markHits.isNotEmpty()) {
                                item(key = "hdr_marks") {
                                    SectionHeader(
                                        title = "Highlights & Bookmarks",
                                        onSeeAll = { viewModel.setDomain(SearchDomain.MARKS) },
                                    )
                                }
                                itemsIndexed(state.markHits, key = { i, it -> "mark-${it.kind}-${it.verseStart.value}-$i" }) { i, hit ->
                                    Column(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "mark-${hit.verseStart.value}-$i", i),
                                    ) {
                                        MarkItem(
                                            hit = hit,
                                            refLabel = viewModel.refLabel(hit.verseStart, hit.verseEnd),
                                            onClick = {
                                                viewModel.recordSearch(state.query)
                                                visit(hit.verseStart.book, hit.verseStart.chapter, hit.verseStart.verse)
                                            },
                                        )
                                        HorizontalDivider(
                                            Modifier.padding(horizontal = 24.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                            if (state.bookHits.isNotEmpty()) {
                                item(key = "hdr_books") {
                                    SectionHeader(
                                        title = "Books",
                                        onSeeAll = { viewModel.setDomain(SearchDomain.BOOKS) },
                                    )
                                }
                                itemsIndexed(state.bookHits, key = { i, it -> "book-${it.bookId}-${it.sectionIdx}-${it.blockIdx}-$i" }) { i, hit ->
                                    Column(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "book-${hit.bookId}-${hit.sectionIdx}-${hit.blockIdx}", i),
                                    ) {
                                        BookHitItem(hit, onClick = {
                                            viewModel.recordSearch(state.query)
                                            onOpenBook(hit.bookId, hit.sectionIdx, hit.blockIdx)
                                        })
                                        HorizontalDivider(
                                            Modifier.padding(horizontal = 24.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                            if (state.results.isNotEmpty()) {
                                item(key = "hdr_verses") {
                                    SectionHeader("Verses")
                                }
                                itemsIndexed(state.results, key = { _, it -> it.verseId.value }) { i, row ->
                                    Column(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, row.verseId.value, i),
                                    ) {
                                        ResultItem(row, onClick = {
                                            viewModel.recordSearch(state.query)
                                            visit(row.verseId.book, row.verseId.chapter, row.verseId.verse)
                                        })
                                        HorizontalDivider(
                                            Modifier.padding(horizontal = 24.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                            if (state.searched && !state.loading && state.results.isEmpty() &&
                                state.lexiconHits.isEmpty() && state.noteHits.isEmpty() && state.markHits.isEmpty() &&
                                state.bookHits.isEmpty() && state.reference == null && state.strongs == null
                            ) {
                                item(key = "empty_all") {
                                    Text(
                                        "No results match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                        SearchDomain.VERSES -> {
                            state.reference?.let { r ->
                                item(key = "ref") {
                                    Box(
                                        Modifier
                                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                            .fluidAppear(appear, "ref-" + r.label, 0),
                                    ) {
                                        ReferenceCard(r.label) {
                                            viewModel.recordSearch(state.query)
                                            visit(r.ref.book, r.ref.chapter, r.ref.verseStart)
                                        }
                                    }
                                }
                            }
                            state.strongs?.let { h ->
                                item(key = "strongs") {
                                    StrongsCard(h) {
                                        viewModel.recordSearch(state.query)
                                        onOpenLexicon(h.code)
                                    }
                                }
                            }
                            itemsIndexed(state.results, key = { _, it -> it.verseId.value }) { i, row ->
                                Column(
                                    Modifier
                                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                        .fluidAppear(appear, row.verseId.value, i),
                                ) {
                                    ResultItem(row, onClick = {
                                        viewModel.recordSearch(state.query)
                                        visit(row.verseId.book, row.verseId.chapter, row.verseId.verse)
                                    })
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 24.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                            if (state.searched && !state.loading && state.results.isEmpty() && state.reference == null && state.strongs == null) {
                                item(key = "empty_verses") {
                                    Text(
                                        "No verses match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                        SearchDomain.WORDS -> {
                            state.strongs?.let { h ->
                                item(key = "strongs") {
                                    StrongsCard(h) {
                                        viewModel.recordSearch(state.query)
                                        onOpenLexicon(h.code)
                                    }
                                }
                            }
                            itemsIndexed(state.lexiconHits, key = { i, it -> "word-${it.strongs}-$i" }) { i, hit ->
                                Column(
                                    Modifier
                                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                        .fluidAppear(appear, "word-${hit.strongs}", i),
                                ) {
                                    LexiconItem(hit, onClick = {
                                        viewModel.recordSearch(state.query)
                                        onOpenLexicon(hit.strongs)
                                    })
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 24.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                            if (state.searched && !state.loading && state.lexiconHits.isEmpty() && state.strongs == null) {
                                item(key = "empty_words") {
                                    Text(
                                        "No words match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                        SearchDomain.NOTES -> {
                            itemsIndexed(state.noteHits, key = { _, it -> "note-${it.id}" }) { i, note ->
                                Column(
                                    Modifier
                                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                        .fluidAppear(appear, "note-${note.id}", i),
                                ) {
                                    NoteItem(note, term, onClick = {
                                        viewModel.recordSearch(state.query)
                                        onOpenNote(note.id)
                                    })
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 24.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                            if (state.searched && !state.loading && state.noteHits.isEmpty()) {
                                item(key = "empty_notes") {
                                    Text(
                                        "No notes match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                        SearchDomain.MARKS -> {
                            itemsIndexed(state.markHits, key = { i, it -> "mark-${it.kind}-${it.verseStart.value}-$i" }) { i, hit ->
                                Column(
                                    Modifier
                                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                        .fluidAppear(appear, "mark-${hit.verseStart.value}-$i", i),
                                ) {
                                    MarkItem(
                                        hit = hit,
                                        refLabel = viewModel.refLabel(hit.verseStart, hit.verseEnd),
                                        onClick = {
                                            viewModel.recordSearch(state.query)
                                            visit(hit.verseStart.book, hit.verseStart.chapter, hit.verseStart.verse)
                                        },
                                    )
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 24.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                            if (state.searched && !state.loading && state.markHits.isEmpty()) {
                                item(key = "empty_marks") {
                                    Text(
                                        "No highlights or bookmarks match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                        SearchDomain.BOOKS -> {
                            itemsIndexed(state.bookHits, key = { i, it -> "books-${it.bookId}-${it.sectionIdx}-${it.blockIdx}-$i" }) { i, hit ->
                                Column(
                                    Modifier
                                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                                        .fluidAppear(appear, "books-${hit.bookId}-${hit.sectionIdx}-${hit.blockIdx}", i),
                                ) {
                                    BookHitItem(hit, onClick = {
                                        viewModel.recordSearch(state.query)
                                        onOpenBook(hit.bookId, hit.sectionIdx, hit.blockIdx)
                                    })
                                    HorizontalDivider(
                                        Modifier.padding(horizontal = 24.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                            }
                            if (state.searched && !state.loading && state.bookHits.isEmpty()) {
                                item(key = "empty_books") {
                                    Text(
                                        "No imported books match “${state.query.trim()}”.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (state.loading) {
                LoadingIndicator(Modifier.align(Alignment.BottomCenter).padding(16.dp).size(48.dp))
            }
        }
    }
}

@Composable
private fun DomainAndScopeFilterRow(state: SearchUiState, vm: SearchViewModel) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchDomain.entries.forEach { d ->
                FilterChip(
                    selected = state.domain == d,
                    onClick = { vm.setDomain(d) },
                    label = { Text(d.label) },
                )
            }
        }

        if (state.domain == SearchDomain.ALL || state.domain == SearchDomain.VERSES || state.domain == SearchDomain.MARKS) {
            ScopeFilterRow(state, vm)
        }
    }
}

@Composable
private fun ScopeFilterRow(state: SearchUiState, vm: SearchViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(state.filter == ScopeFilter.ALL, { vm.setFilter(ScopeFilter.ALL) }, label = { Text("All") })
        FilterChip(state.filter == ScopeFilter.OT, { vm.setFilter(ScopeFilter.OT) }, label = { Text("OT") })
        FilterChip(state.filter == ScopeFilter.NT, { vm.setFilter(ScopeFilter.NT) }, label = { Text("NT") })
        for (filter in ScopeFilter.entries.drop(4)) {
            FilterChip(state.filter == filter, { vm.setFilter(filter) }, label = { Text(filter.name.lowercase().replaceFirstChar { it.uppercase() }) })
        }
        Box {
            FilterChip(
                selected = state.filter == ScopeFilter.BOOK,
                onClick = { menu = true },
                label = { Text(state.book?.name ?: "Book") },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, Modifier.size(18.dp)) },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.padding(0.dp)) {
                state.books.forEach { b ->
                    DropdownMenuItem(text = { Text(b.name) }, onClick = { menu = false; vm.setFilter(ScopeFilter.BOOK, b) })
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    onSeeAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onSeeAll != null) {
            Surface(
                onClick = onSeeAll,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("See all", style = MaterialTheme.typography.labelSmall)
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LexiconItem(
    hit: LexiconHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ) {
                Text(
                    hit.strongs,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    hit.lemma,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = ScriptureFontFamily),
                )
                if (hit.translit.isNotBlank()) {
                    Text(
                        hit.translit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun NoteItem(
    note: Note,
    term: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    val kindLabel = when (note.kind) {
                        NoteKind.VERSE -> "Verse"
                        NoteKind.CHAPTER -> "Chapter"
                        NoteKind.BOOK -> "Book"
                        NoteKind.FREE -> "Note"
                        NoteKind.DAY -> "Daily"
                        NoteKind.PLAN -> "Plan"
                    }
                    Text(
                        kindLabel,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    emphasize(note.title.ifBlank { "Untitled note" }, term),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            val snippet = remember(note.body, term) {
                val from = (note.body.indexOf(term, ignoreCase = true) - 45).coerceAtLeast(0)
                (if (from > 0) "…" else "") + note.body.drop(from).take(150).replace('\n', ' ')
            }
            if (snippet.isNotBlank()) {
                Text(
                    emphasize(snippet, term),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BookHitItem(
    hit: BookSearchHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val highlight = remember(primary) { SpanStyle(fontWeight = FontWeight.Bold, color = primary) }
    val excerpt = remember(hit, highlight) {
        buildAnnotatedString {
            append(hit.text)
            for (r in hit.ranges) {
                val start = r.first.coerceIn(0, hit.text.length)
                val end = (r.last + 1).coerceIn(start, hit.text.length)
                if (end > start) addStyle(highlight, start, end)
            }
        }
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val header = BookAnchor(
                bookId = hit.bookId,
                bookTitle = hit.bookTitle,
                section = hit.sectionIdx,
                sectionTitle = hit.sectionTitle,
                start = hit.blockIdx,
                end = hit.blockIdx,
            ).formatLabel()
            Text(
                header,
                style = MaterialTheme.typography.labelLarge,
                color = primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                excerpt,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MarkItem(
    hit: MarkHit,
    refLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val highlight = remember(primary) {
        SpanStyle(fontWeight = FontWeight.Bold, color = primary)
    }
    val text = remember(hit, highlight) {
        buildAnnotatedString {
            append(hit.text)
            for (r in hit.matches) {
                val s = r.first.coerceIn(0, hit.text.length)
                val e = (r.last + 1).coerceIn(s, hit.text.length)
                if (e > s) addStyle(highlight, s, e)
            }
        }
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val color = hit.color
                if (hit.kind == MarkKind.HIGHLIGHT && color != null) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(color.container()),
                    )
                } else {
                    Icon(
                        Icons.Outlined.Bookmark,
                        contentDescription = "Bookmark",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    refLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = primary,
                )
                if (!hit.label.isNullOrBlank()) {
                    Text(
                        "· ${hit.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hit.text.isNotBlank()) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = ScriptureFontFamily,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ReferenceCard(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null)
        }
    }
}

@Composable
private fun StrongsCard(h: StrongsHeader, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${h.code}  ${h.lemma}",
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = ScriptureFontFamily),
                )
                Text(
                    listOf(h.translit.takeIf { it.isNotBlank() }, "${h.count} verses").filterNotNull().joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Open entry")
        }
    }
}

@Composable
private fun ResultItem(row: ResultRow, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val highlight = remember(primary) {
        SpanStyle(fontWeight = FontWeight.Bold, color = primary)
    }
    val text = remember(row, highlight) {
        buildAnnotatedString {
            append(row.text)
            for (r in row.matches) {
                val s = r.first.coerceIn(0, row.text.length)
                val e = (r.last + 1).coerceIn(s, row.text.length)
                if (e > s) addStyle(highlight, s, e)
            }
        }
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(row.label, style = MaterialTheme.typography.labelLarge, color = primary)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ScriptureFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
        )
    }
}

@Composable
private fun Hints() {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Try", style = MaterialTheme.typography.titleSmall)
        listOf(
            "“shepherd” – words (loved matches love)",
            "“jn 3:16”, “1co13”, “rom 8 28” – jump to a passage",
            "“G26”, “H2617” – every verse using a Strong’s number",
            "“\"so loved\"” – exact phrase",
        ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun emphasize(text: String, term: String): androidx.compose.ui.text.AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        if (term.isNotEmpty()) Regex(Regex.escape(term), RegexOption.IGNORE_CASE).findAll(text).forEach {
            addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1)
        }
    }
}
