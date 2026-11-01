@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.word.feature.plans

import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidItem
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import app.word.core.designsystem.fluid.Button
import androidx.compose.material3.ButtonDefaults
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.model.Book
import app.word.core.model.Testament
import app.word.core.model.plans.Balance
import java.time.LocalDate

@Composable
fun PlanBuilderScreen(
    onBack: () -> Unit,
    onSaved: (planId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanBuilderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnSaved by rememberUpdatedState(onSaved)
    LaunchedEffect(viewModel) {
        viewModel.saved.collect { currentOnSaved(it) }
    }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val input = state.input
    val preview = state.preview

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Build your own plan") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { padding ->
        val appear = rememberAppearState()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 16.dp,
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            fluidItem(appear, "name") {
                Section("Name") {
                    OutlinedTextField(
                        value = input.name,
                        onValueChange = viewModel::setName,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Plan name") },
                    )
                }
            }
            fluidItem(appear, "what") {
                Section("What to read") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("Books" to SourceMode.BOOKS, "Range" to SourceMode.RANGE).forEachIndexed { i, (label, mode) ->
                            SegmentedButton(
                                selected = input.source == mode,
                                onClick = { viewModel.setSource(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(label) }
                        }
                    }
                    if (input.source == SourceMode.BOOKS) {
                        BookSelection(state.books, input.selected, viewModel)
                    } else {
                        RangeSelection(state.books, input, viewModel)
                    }
                    val minutes = preview.totalMinutes
                    Text(
                        if (preview.chapterCount == 0) "Nothing chosen yet"
                        else "${preview.chapterCount} chapters" + (minutes?.let { ", about ${durationText(it)} of listening" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            fluidItem(appear, "pace") {
                Section("How to spread it") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("Finish by a date" to PaceMode.DATE, "Chapters per day" to PaceMode.PER_DAY).forEachIndexed { i, (label, mode) ->
                            SegmentedButton(
                                selected = input.pace == mode,
                                onClick = { viewModel.setPace(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(label) }
                        }
                    }
                    if (input.pace == PaceMode.DATE) {
                        OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(input.endDate?.let { "Finish by ${formatDate(it)}" } ?: "Choose a finish date")
                        }
                        Text(
                            "The plan starts today.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { viewModel.setPerDay(input.perDay - 1) }, enabled = input.perDay > 1) {
                                Icon(Icons.Outlined.Remove, contentDescription = "Fewer chapters per day")
                            }
                            Text(
                                if (input.perDay == 1) "1 chapter a day" else "${input.perDay} chapters a day",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(160.dp),
                            )
                            IconButton(onClick = { viewModel.setPerDay(input.perDay + 1) }, enabled = input.perDay < 10) {
                                Icon(Icons.Outlined.Add, contentDescription = "More chapters per day")
                            }
                        }
                    }
                }
            }
            fluidItem(appear, "balance") {
                Section("Balance by") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("Verse count" to Balance.VERSES, "Audio minutes" to Balance.MINUTES).forEachIndexed { i, (label, b) ->
                            SegmentedButton(
                                selected = input.balance == b,
                                onClick = { viewModel.setBalance(b) },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(label) }
                        }
                    }
                    Text(
                        if (input.balance == Balance.MINUTES) "Audio minutes: so each day takes about the same time."
                        else "Verse count: so each day has about the same amount of text.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            fluidItem(appear, "preview") {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Preview", style = MaterialTheme.typography.titleMedium)
                        val plan = preview.plan
                        if (plan == null) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(preview.issue ?: "Choose what to read and your plan will appear here.", style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            val perDay = preview.minutesPerDay?.let { ", about $it min a day" } ?: ""
                            Text("${plan.totalDays} days$perDay", style = MaterialTheme.typography.titleSmall)
                            preview.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            plan.days.take(5).forEach { d ->
                                Row {
                                    Text("Day ${d.day}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp))
                                    Text(dayReferenceText(d), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (plan.days.size > 5) Text("and ${plan.days.size - 5} more days", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            fluidItem(appear, "save") {
                Button(
                    onClick = viewModel::save,
                    enabled = preview.plan != null && !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save plan") }
            }
        }
    }

    if (showDatePicker) {
        PlanDatePickerDialog(
            initial = input.endDate ?: LocalDate.now().plusDays(30),
            onConfirm = { viewModel.setEndDate(it); showDatePicker = false },
            onDismiss = { showDatePicker = false },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun BookSelection(books: List<Book>, selected: Set<Int>, vm: PlanBuilderViewModel) {
    val ot = books.filter { it.testament == Testament.OT }.map { it.id }.toSet()
    val nt = books.filter { it.testament == Testament.NT }.map { it.id }.toSet()
    fun full(ids: Set<Int>) = ids.isNotEmpty() && selected.containsAll(ids)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickChip("Whole Old Testament", full(ot)) { vm.toggleGroup(ot) }
        QuickChip("Whole New Testament", full(nt)) { vm.toggleGroup(nt) }
        QuickChip("Gospels", full(BookGroups.GOSPELS)) { vm.toggleGroup(BookGroups.GOSPELS) }
        QuickChip("Psalms", full(BookGroups.PSALMS)) { vm.toggleGroup(BookGroups.PSALMS) }
        QuickChip("Wisdom", full(BookGroups.WISDOM)) { vm.toggleGroup(BookGroups.WISDOM) }
    }
    listOf("Old Testament" to Testament.OT, "New Testament" to Testament.NT).forEach { (label, t) ->
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            books.filter { it.testament == t }.forEach { b ->
                FilterChip(selected = b.id in selected, onClick = { vm.toggleBook(b.id) }, label = { Text(b.name) })
            }
        }
    }
}

@Composable
private fun QuickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun RangeSelection(books: List<Book>, input: BuilderInput, vm: PlanBuilderViewModel) {
    val names = books.map { it.name }
    val startBook = books.firstOrNull { it.id == input.startBook }
    val endBook = books.firstOrNull { it.id == input.endBook }
    Text("From", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerButton(startBook?.name ?: "Book", names, { vm.setStartBook(books[it].id) }, Modifier.weight(2f))
        PickerButton(
            "Chapter ${input.startChapter}",
            (1..(startBook?.chapterCount ?: 1)).map { "Chapter $it" },
            { vm.setStartChapter(it + 1) },
            Modifier.weight(1f),
        )
    }
    Text("To", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerButton(endBook?.name ?: "Book", names, { vm.setEndBook(books[it].id) }, Modifier.weight(2f))
        PickerButton(
            "Chapter ${input.endChapter}",
            (1..(endBook?.chapterCount ?: 1)).map { "Chapter $it" },
            { vm.setEndChapter(it + 1) },
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun PickerButton(text: String, options: List<String>, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o ->
                DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onSelect(i) })
            }
        }
    }
}

internal fun durationText(minutes: Int): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
