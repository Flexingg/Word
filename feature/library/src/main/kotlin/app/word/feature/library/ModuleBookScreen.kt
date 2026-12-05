@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.modules.BookSection
import kotlinx.coroutines.launch

/** A book module (a creed, a document) as one scrolling page of its sections, with a table of contents. */
@Composable
fun ModuleBookScreen(
    moduleId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val toc by produceState<List<BookSection>?>(null, moduleId) { value = viewModel.tableOfContents(moduleId) }
    val title = remember(moduleId) { viewModel.module(moduleId)?.name.orEmpty() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showToc by remember { mutableStateOf(false) }

    val topBarScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(title, maxLines = 1) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                    actions = {
                        IconButton(onClick = { showToc = true }) {
                            Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "Table of contents")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { padding ->
        val sections = toc
        if (sections == null) return@FluidScaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        ) {
            items(sections, key = { it.index }) { s -> SectionView(moduleId, s, viewModel) }
            item { androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding().padding(bottom = 32.dp)) }
        }
        if (showToc) {
            ModalBottomSheet(onDismissRequest = { showToc = false }) {
                LazyColumn(Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    itemsIndexed(sections) { i, s ->
                        Text(
                            s.title,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { showToc = false; scope.launch { listState.animateScrollToItem(i) } }
                                .padding(start = (24 + (s.level - 1).coerceIn(0, 4) * 16).dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionView(moduleId: String, s: BookSection, viewModel: LibraryViewModel) {
    val body by produceState<BookSection?>(null, moduleId, s.index) { value = viewModel.section(moduleId, s.index) }
    Column(Modifier.fillMaxWidth().padding(top = if (s.level <= 1) 24.dp else 16.dp, bottom = 4.dp)) {
        Text(
            s.title,
            style = if (s.level <= 1) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        body?.let { ModuleText(it.text) }
    }
}
