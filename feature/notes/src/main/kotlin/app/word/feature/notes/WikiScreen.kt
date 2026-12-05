@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.glassColors
import app.word.core.markdown.MarkdownDoc
import app.word.core.markdown.WikiIndex
import app.word.core.markdown.WikiSyntax

/**
 * The personal wiki (Labs): [WikiPage.HOME] lists topics, tags and recently linked notes; [WikiPage.TOPIC] and
 * [WikiPage.TAG] are the pages a tapped `[[topic]]` or `#tag` opens; [WikiPage.GRAPH] draws the link graph.
 * [onOpenWiki] navigates to another wiki page; [onNewNote] starts a note titled with a topic's name.
 */
@Composable
fun WikiScreen(
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenWiki: (page: String, arg: String?) -> Unit,
    onNewNote: (title: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WikiViewModel = hiltViewModel(),
) {
    val index by viewModel.index.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val glassButton = IconButtonDefaults.iconButtonColors(containerColor = glassColors(GlassLevel.Thin).fill)
    val page = viewModel.page
    val arg = viewModel.arg
    val title = when (page) {
        WikiPage.HOME -> "Wiki"
        WikiPage.TOPIC -> arg.orEmpty()
        WikiPage.TAG -> "#${arg.orEmpty()}"
        WikiPage.GRAPH -> if (arg == null) "Graph" else "Local graph"
    }
    FluidScaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            FluidTopBar(scrollBehavior) {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = onBack, colors = glassButton) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                    actions = {
                        if (page == WikiPage.HOME) {
                            IconButton(onClick = { onOpenWiki("graph", null) }, colors = glassButton) {
                                Icon(Icons.Outlined.AccountTree, contentDescription = "Graph view")
                            }
                        }
                    },
                    colors = fluidTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        val top = padding.calculateTopPadding()
        when (page) {
            WikiPage.HOME -> WikiHome(viewModel, index, top, onOpenNote, onOpenWiki)
            WikiPage.TOPIC -> TopicPage(arg.orEmpty(), index, top, onOpenNote, onNewNote)
            WikiPage.TAG -> TagPage(arg.orEmpty(), index, top, onOpenNote, onOpenWiki)
            WikiPage.GRAPH -> GraphPage(viewModel, top, onOpenNote, onOpenReader, onOpenWiki)
        }
    }
}

// ----- home ---------------------------------------------------------------------------------------------------

@Composable
private fun WikiHome(
    viewModel: WikiViewModel,
    index: WikiIndex,
    top: androidx.compose.ui.unit.Dp,
    onOpenNote: (String) -> Unit,
    onOpenWiki: (String, String?) -> Unit,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val tab by viewModel.homeTab.collectAsStateWithLifecycle()
    val q = WikiSyntax.key(query).trimStart('#')
    Column(Modifier.fillMaxSize().padding(top = top)) {
        OutlinedTextField(
            value = query,
            onValueChange = { viewModel.query.value = it },
            placeholder = { Text("Search topics, tags and notes") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { viewModel.query.value = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
            },
            singleLine = true,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HomeTab.entries.toList()) { t ->
                FilterChip(selected = tab == t, onClick = { viewModel.homeTab.value = t }, label = { Text(t.label) })
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (tab) {
                HomeTab.TOPICS -> {
                    val topics = index.topics.filter { q.isEmpty() || it.key.contains(q) }
                    if (topics.isEmpty()) item { Empty(if (q.isEmpty()) "No topics yet. Write [[Something]] in a note; if no note has that title, it becomes a topic." else "No topics match.") }
                    items(topics, key = { "t-${it.key}" }) { t ->
                        CountRow(t.name, "${t.noteCount} ${if (t.noteCount == 1) "note" else "notes"}") { onOpenWiki("topic", t.name) }
                    }
                }
                HomeTab.TAGS -> {
                    val tags = index.tags.filter { q.isEmpty() || it.key.contains(q) }
                    if (tags.isEmpty()) item { Empty(if (q.isEmpty()) "No tags yet. Type #grace in a note." else "No tags match.") }
                    items(tags, key = { "g-${it.key}" }) { t ->
                        CountRow("#${t.name}", "${t.count} ${if (t.count == 1) "note" else "notes"}") { onOpenWiki("tag", t.name) }
                    }
                }
                HomeTab.RECENT -> {
                    val recent = index.recentlyLinked(60).filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.body.contains(q, ignoreCase = true) }
                    if (recent.isEmpty()) item { Empty("No linked notes yet.") }
                    items(recent, key = { "n-${it.id}" }) { n ->
                        NoteRow(n.displayTitle(), MarkdownDoc.preview(n.body, 120)) { onOpenNote(n.id) }
                    }
                }
            }
        }
    }
}

// ----- topic and tag pages ---------------------------------------------------------------------------------------

@Composable
private fun TopicPage(
    name: String,
    index: WikiIndex,
    top: androidx.compose.ui.unit.Dp,
    onOpenNote: (String) -> Unit,
    onNewNote: (String) -> Unit,
) {
    val topic = index.topic(name)
    val existing = index.resolve(name) // someone has since written the note this topic stands for
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(topic?.name ?: name, style = MaterialTheme.typography.headlineSmall)
                if (existing != null) {
                    FilledTonalButton(onClick = { onOpenNote(existing.id) }) { Text("Open note") }
                } else {
                    Button(onClick = { onNewNote(topic?.name ?: name) }) {
                        Icon(Icons.Outlined.Add, null)
                        Text("  Create note")
                    }
                }
                val count = topic?.mentions?.size ?: 0
                Text(
                    if (count == 0) "Nothing links here yet." else "Mentioned $count ${if (count == 1) "time" else "times"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(topic?.mentions.orEmpty(), key = { "${it.noteId}-${it.start}" }) { m ->
            val source = index.note(m.noteId)
            NoteRow(source?.displayTitle() ?: "Note", m.snippet) { onOpenNote(m.noteId) }
        }
    }
}

@Composable
private fun TagPage(
    tag: String,
    index: WikiIndex,
    top: androidx.compose.ui.unit.Dp,
    onOpenNote: (String) -> Unit,
    onOpenWiki: (String, String?) -> Unit,
) {
    val notes = index.notesWithTag(tag)
    val children = index.tags.filter { it.key.startsWith(WikiSyntax.key(tag) + "/") }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (children.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(children, key = { it.key }) { c ->
                    FilterChip(selected = false, onClick = { onOpenWiki("tag", c.name) }, label = { Text("#${c.name} ${c.count}") })
                }
            }
        }
        if (notes.isEmpty()) item { Empty("No notes carry this tag.") }
        items(notes, key = { it.id }) { n ->
            NoteRow(n.displayTitle(), MarkdownDoc.preview(n.body, 120)) { onOpenNote(n.id) }
        }
    }
}

// ----- shared rows ------------------------------------------------------------------------------------------------

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CountRow(title: String, detail: String, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun NoteRow(title: String, snippet: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (snippet.isNotBlank()) {
                Text(snippet, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
