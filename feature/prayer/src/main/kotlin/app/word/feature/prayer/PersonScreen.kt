@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.word.feature.prayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.ExtendedFloatingActionButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.SuggestionChip
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.glassColors
import app.word.core.designsystem.rememberAppearState

/** Everyone's page: their groups and note, what the user is praying for them, and the prayers that were answered. */
@Composable
fun PersonScreen(
    onBack: () -> Unit,
    onOpenPrayer: (String) -> Unit,
    onNewPrayer: (personId: String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PersonViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val glassButton = IconButtonDefaults.iconButtonColors(containerColor = glassColors(GlassLevel.Thin).fill)
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val person = state.person

    FluidScaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (person != null) {
                ExtendedFloatingActionButton(
                    onClick = { onNewPrayer(person.id) },
                    icon = { Icon(Icons.Outlined.Add, null) },
                    text = { Text("New prayer") },
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        },
        topBar = {
            FluidTopBar(scrollBehavior) {
                TopAppBar(
                    title = { Text(person?.name.orEmpty()) },
                    navigationIcon = { IconButton(onClick = onBack, colors = glassButton) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                    actions = {
                        if (person != null) {
                            IconButton(onClick = { editing = true }, colors = glassButton) { Icon(Icons.Outlined.Edit, "Edit ${person.name}") }
                            IconButton(onClick = { confirmDelete = true }, colors = glassButton) { Icon(Icons.Outlined.Delete, "Delete ${person.name}") }
                        }
                    },
                    colors = fluidTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        if (!state.loaded) return@FluidScaffold
        if (person == null) {
            Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("This person is no longer on your list.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onBack) { Text("Back") }
            }
            return@FluidScaffold
        }
        val appear = rememberAppearState()
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "about") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val groupNames = person.groupIds.mapNotNull { id -> state.groups.firstOrNull { it.id == id }?.name }
                    if (groupNames.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            groupNames.forEach { SuggestionChip(onClick = { editing = true }, label = { Text(it) }) }
                        }
                    }
                    if (person.note.isNotBlank()) {
                        Text(person.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (state.praying.isEmpty() && state.answered.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "When ${person.name} asks you to pray for something, add it here.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.praying.isNotEmpty()) item(key = "h-praying") { Header("Praying") }
            items(state.praying, key = { it.id }) { p ->
                PrayerCard(
                    p, PrayerFor.Person(person), showWho = false, passageLabel = viewModel::passageLabel,
                    onClick = { onOpenPrayer(p.id) }, onPrayed = { viewModel.prayed(p) }, onOpenPassage = onOpenReader,
                    modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, p.id),
                )
            }
            if (state.answered.isNotEmpty()) item(key = "h-answered") { Header("Answered") }
            items(state.answered, key = { it.id }) { p ->
                PrayerCard(
                    p, PrayerFor.Person(person), showWho = false, passageLabel = viewModel::passageLabel,
                    onClick = { onOpenPrayer(p.id) }, onPrayed = {}, onOpenPassage = onOpenReader,
                    modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, p.id),
                )
            }
        }
    }

    if (editing && person != null) {
        PersonDialog(
            initial = person,
            groups = state.groups,
            onAddGroup = { name, then -> viewModel.addGroupThen(name, then) },
            onSave = viewModel::save,
            onDismiss = { editing = false },
        )
    }
    if (confirmDelete && person != null) {
        val count = state.praying.size + state.answered.size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove ${person.name}?") },
            text = {
                Text(
                    if (count == 0) "${person.name} will be removed from your prayer list."
                    else "${person.name} will be removed. All linked prayers ($count), answers and reminders will stay in your prayer list.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(); onBack() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}
