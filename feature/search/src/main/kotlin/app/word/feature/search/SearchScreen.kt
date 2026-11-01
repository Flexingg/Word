@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.search

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.glassColors
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.FluidSpring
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import app.word.core.designsystem.fluid.Surface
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.ScriptureFontFamily

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onGoToPassage: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenLexicon: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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
                    onSearch = { keyboard?.hide() },
                    expanded = false,
                    onExpandedChange = {},
                    placeholder = { Text("Search words, John 3:16, G26") },
                    leadingIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Clear")
                            }
                        } else {
                            Icon(Icons.Outlined.Search, contentDescription = null)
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

        FilterRow(state, viewModel)

        Box(Modifier.fillMaxSize()) {
            val appear = rememberAppearState()
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                state.reference?.let { r ->
                    item(key = "ref") {
                        Box(Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, "ref-" + r.label, 0)) {
                            ReferenceCard(r.label) { onGoToPassage(r.ref.book, r.ref.chapter, r.ref.verseStart) }
                        }
                    }
                }
                state.strongs?.let { h ->
                    item(key = "strongs") {
                        StrongsCard(h) { onOpenLexicon(h.code) }
                    }
                }
                // Results rise in as they arrive and glide into place as the query narrows.
                itemsIndexed(state.results, key = { _, it -> it.verseId.value }) { i, row ->
                    Column(
                        Modifier
                            .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                            .fluidAppear(appear, row.verseId.value, i),
                    ) {
                        ResultItem(row, onClick = { onGoToPassage(row.verseId.book, row.verseId.chapter, row.verseId.verse) })
                        HorizontalDivider(Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
                if (state.searched && !state.loading && state.results.isEmpty() && state.reference == null) {
                    item(key = "empty") {
                        Text(
                            "No verses match “${state.query.trim()}”.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                if (state.query.isBlank()) {
                    item(key = "hint") { Hints() }
                }
            }
            if (state.loading) {
                LoadingIndicator(Modifier.align(Alignment.BottomCenter).padding(16.dp).size(48.dp))
            }
        }
    }
}

@Composable
private fun FilterRow(state: SearchUiState, vm: SearchViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(state.filter == ScopeFilter.ALL, { vm.setFilter(ScopeFilter.ALL) }, label = { Text("All") })
        FilterChip(state.filter == ScopeFilter.OT, { vm.setFilter(ScopeFilter.OT) }, label = { Text("Old Testament") })
        FilterChip(state.filter == ScopeFilter.NT, { vm.setFilter(ScopeFilter.NT) }, label = { Text("New Testament") })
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

