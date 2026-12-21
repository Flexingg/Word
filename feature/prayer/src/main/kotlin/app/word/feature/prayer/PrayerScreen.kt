@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.prayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.PrayerPerson
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.ExtendedFloatingActionButton
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SegmentedButton
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.wordPanel
import androidx.compose.ui.graphics.Color

/**
 * The Prayer tab. Praying lists open requests in sections by person or by group; Answered keeps the answered ones
 * with how they were answered; People lists everyone the user prays for. Group chips filter all three.
 * [onNewPrayer] starts a request, optionally for a person or a group.
 */
@Composable
fun PrayerScreen(
    onOpenPrayer: (String) -> Unit,
    onNewPrayer: (personId: String?, groupId: String?) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PrayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val sectionBy by viewModel.sectionBy.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    var manageGroups by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var addPerson by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = LocalTopChromePadding.current)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { viewModel.query.value = it },
                    placeholder = { Text(if (tab == PrayerTab.PEOPLE) "Search people" else "Search prayers") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.query.value = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf(SectionBy.PERSON to "Group by person", SectionBy.GROUP to "Group by group").forEach { (by, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = {
                                    Icon(if (sectionBy == by) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked, null)
                                },
                                onClick = { menu = false; viewModel.sectionBy.value = by; viewModel.tab.value = PrayerTab.PRAYING },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Manage groups") },
                            leadingIcon = { Icon(Icons.Outlined.Groups, null) },
                            onClick = { menu = false; manageGroups = true },
                        )
                    }
                }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                PrayerTab.entries.forEachIndexed { i, t ->
                    val count = when (t) {
                        PrayerTab.PRAYING -> state.activeCount
                        PrayerTab.ANSWERED -> state.answeredCount
                        PrayerTab.PEOPLE -> state.index.people.size
                    }
                    SegmentedButton(
                        selected = tab == t,
                        onClick = {
                            if (t == PrayerTab.PEOPLE && filter == GroupFilter.Me) viewModel.filter.value = GroupFilter.All
                            viewModel.tab.value = t
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, PrayerTab.entries.size),
                    ) { Text(if (count > 0) "${t.label} $count" else t.label, maxLines = 1) }
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") {
                    FilterChip(selected = filter == GroupFilter.All, onClick = { viewModel.filter.value = GroupFilter.All }, label = { Text("All") })
                }
                if (tab != PrayerTab.PEOPLE) {
                    item(key = "me") {
                        FilterChip(selected = filter == GroupFilter.Me, onClick = { viewModel.filter.value = GroupFilter.Me }, label = { Text("Me") })
                    }
                }
                items(groups, key = { it.id }) { g ->
                    val f = GroupFilter.Group(g.id)
                    FilterChip(
                        selected = filter == f,
                        onClick = { viewModel.filter.value = if (filter == f) GroupFilter.All else f },
                        label = { Text(g.name) },
                    )
                }
                item(key = "manage") {
                    AssistChip(
                        onClick = { manageGroups = true },
                        label = { Text(if (groups.isEmpty()) "Add groups" else "Manage groups") },
                        leadingIcon = { Icon(if (groups.isEmpty()) Icons.Outlined.Add else Icons.Outlined.Groups, null, Modifier.size(18.dp)) },
                    )
                }
            }
            if (!state.loaded) return@Column
            when (tab) {
                PrayerTab.PEOPLE -> PeopleList(state, onOpenPerson) { editId = it }
                else -> SectionList(
                    state = state,
                    tab = tab,
                    sectionBy = sectionBy,
                    query = query,
                    viewModel = viewModel,
                    onOpenPrayer = onOpenPrayer,
                    onOpenPerson = onOpenPerson,
                    onOpenReader = onOpenReader,
                )
            }
        }
        val selectedGroup = (filter as? GroupFilter.Group)?.id
        ExtendedFloatingActionButton(
            onClick = { if (tab == PrayerTab.PEOPLE) addPerson = true else onNewPrayer(null, selectedGroup) },
            icon = { Icon(if (tab == PrayerTab.PEOPLE) Icons.Outlined.PersonAdd else Icons.Outlined.Add, contentDescription = null) },
            text = { Text(if (tab == PrayerTab.PEOPLE) "Add person" else "New prayer") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = LocalBottomChromePadding.current).padding(16.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomChromePadding.current))
    }

    if (manageGroups) {
        GroupsDialog(
            groups = groups,
            people = state.index.people,
            onMembers = viewModel::setMembers,
            onAdd = viewModel::addGroup,
            onRename = viewModel::renameGroup,
            onDelete = viewModel::deleteGroup,
            onDismiss = { manageGroups = false },
        )
    }
    val editing = editId?.let { state.index.peopleById[it] }
    if (addPerson || editing != null) {
        PersonDialog(
            initial = editing,
            onRemove = editing?.let { person -> { viewModel.removePerson(person.id) } },
            groups = groups,
            initialGroupId = (filter as? GroupFilter.Group)?.id,
            onAddGroup = { name, then -> viewModel.addGroupThen(name, then) },
            onSave = { name, note, ids -> viewModel.savePerson(editing?.id, name, note, ids) },
            onDismiss = { addPerson = false; editId = null },
        )
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SectionList(
    state: PrayerUiState,
    tab: PrayerTab,
    sectionBy: SectionBy,
    query: String,
    viewModel: PrayerViewModel,
    onOpenPrayer: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenReader: (Int, Int, Int?) -> Unit,
) {
    if (state.sections.isEmpty()) {
        EmptyState(
            when {
                query.isNotBlank() -> "Nothing matches “$query”."
                tab == PrayerTab.ANSWERED -> "Answered prayers appear here, with how they were answered."
                else -> "Keep track of what you're praying for: your own prayer life, and the people who ask you to pray. Tap New prayer to begin."
            },
        )
        return
    }
    val appear = rememberAppearState()
    val showWhoInCards = tab == PrayerTab.ANSWERED || sectionBy == SectionBy.GROUP
    // Grouped by group, a prayer can show in several sections; only its first card morphs into the editor.
    val firstSection = remember(state.sections) {
        buildMap { state.sections.forEach { s -> s.prayers.forEach { p -> putIfAbsent(p.id, s.key) } } }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp + LocalBottomChromePadding.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.sections.forEach { section ->
            item(key = "h-${section.key}") {
                SectionHeader(
                    section,
                    onClick = section.personId?.let { id -> { onOpenPerson(id) } },
                    modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()),
                )
            }
            items(section.prayers, key = { "${section.key}/${it.id}" }) { p ->
                val who = state.index.forOf(p)
                PrayerCard(
                    prayer = p,
                    who = who,
                    showWho = showWhoInCards,
                    passageLabel = viewModel::passageLabel,
                    onClick = { onOpenPrayer(p.id) },
                    onPrayed = { viewModel.prayed(p, who.label()) },
                    onOpenPassage = onOpenReader,
                    sharedBounds = firstSection[p.id] == section.key,
                    modifier = Modifier
                        .animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())
                        .fluidAppear(appear, "${section.key}/${p.id}"),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(section: PrayerSection, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val content = @Composable {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                section.subtitle?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Open ${section.title}", tint = MaterialTheme.colorScheme.primary)
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.background, modifier = modifier) { content() }
    } else {
        Box(modifier) { content() }
    }
}

@Composable
private fun PeopleList(state: PrayerUiState, onOpenPerson: (String) -> Unit, onEdit: (String) -> Unit) {
    if (state.people.isEmpty()) {
        EmptyState(
            if (state.index.people.isEmpty()) "Add the people in your life you pray for, and the requests they share with you."
            else "No one here yet.",
        )
        return
    }
    val appear = rememberAppearState()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp + LocalBottomChromePadding.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.people, key = { it.id }) { person ->
            PersonRow(
                person, state,
                onClick = { onOpenPerson(person.id) },
                onEdit = { onEdit(person.id) },
                modifier = Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm()).fluidAppear(appear, person.id),
            )
        }
    }
}

@Composable
private fun PersonRow(person: PrayerPerson, state: PrayerUiState, onClick: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (active, answered) = state.index.counts(person.id)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        contentColor = scheme.onSurface,
        modifier = modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = false),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = FlowerShape, color = scheme.secondaryContainer, modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    val initial = person.name.trim().firstOrNull()?.uppercaseChar()
                    if (initial != null) Text(initial.toString(), style = MaterialTheme.typography.titleMedium, color = scheme.onSecondaryContainer)
                    else Icon(Icons.Outlined.Person, null, tint = scheme.onSecondaryContainer)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(person.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val groupNames = person.groupIds.mapNotNull { state.index.groupsById[it]?.name }
                val counts = buildList {
                    if (active > 0) add("$active praying")
                    if (answered > 0) add("$answered answered")
                }
                val line = (groupNames + counts).joinToString(" · ")
                if (line.isNotEmpty()) {
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit ${person.name}") }
        }
    }
}
