@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package app.word.feature.plans

import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidItem
import app.word.core.designsystem.fluidSharedBounds
import androidx.compose.runtime.CompositionLocalProvider
import app.word.core.designsystem.LocalTopChromePadding
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import app.word.core.data.Partner
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Remove
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import androidx.compose.material3.ButtonDefaults
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.word.core.designsystem.fluid.SuggestionChip
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.SubscribedPlan
import app.word.core.model.plans.DayStatus
import app.word.core.model.plans.Plan
import app.word.core.model.plans.PlanCompletion
import app.word.core.model.plans.PlanDay
import app.word.core.model.plans.PlanSchedule
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val PREVIEW_DAYS = 14

@Composable
fun PlanDetailScreen(
    planId: String,
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int) -> Unit,
    /** Opens (or starts) the note for one day of this plan. */
    onOpenPlanNote: (planId: String, planName: String, planDay: Int, isoDate: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val noteDays by viewModel.noteDays.collectAsStateWithLifecycle()
    val partners by viewModel.partners.collectAsStateWithLifecycle()
    val myName by viewModel.myName.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var askName by remember { mutableStateOf<ShareKind?>(null) }
    val context = LocalContext.current

    // Invites and check-ins are plain text for the system share sheet; the first one asks for a name.
    LaunchedEffect(viewModel) { viewModel.toShare.collect { shareText(context, it, "Share with") } }
    val requestShare: (ShareKind) -> Unit = { kind ->
        when {
            myName.isBlank() -> askName = kind
            kind == ShareKind.INVITE -> viewModel.invite()
            else -> viewModel.shareProgress()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.fluidSharedBounds("plan-$planId").nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(state.plan?.name ?: "Plan", maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (state.subscribed != null) {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Invite someone to read along") },
                                        onClick = { menuOpen = false; requestShare(ShareKind.INVITE) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share my progress") },
                                        onClick = { menuOpen = false; requestShare(ShareKind.PROGRESS) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Stop following this plan") },
                                        onClick = { menuOpen = false; confirmStop = true },
                                    )
                                }
                            }
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val plan = state.plan
        val subscribed = state.subscribed
        CompositionLocalProvider(LocalTopChromePadding provides padding.calculateTopPadding()) {
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
            when {
                state.loading -> LoadingIndicator(Modifier.align(Alignment.Center))
                plan == null -> Text(
                    "We could not find this plan. It may have been removed.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
                subscribed != null -> SubscribedContent(
                    subscribed = subscribed,
                    noteDays = noteDays,
                    partners = partners,
                    onNote = { day ->
                        onOpenPlanNote(
                            subscribed.plan.id, subscribed.plan.name, day,
                            PlanSchedule.dateOf(subscribed.startDate, day).toString(),
                        )
                    },
                    onInvite = { requestShare(ShareKind.INVITE) },
                    onShareProgress = { requestShare(ShareKind.PROGRESS) },
                    onNudge = viewModel::nudge,
                    onRemovePartner = viewModel::removePartner,
                    onOpenReader = onOpenReader,
                    onListen = viewModel::listen,
                    onToggle = viewModel::toggleDay,
                    onSpread = viewModel::spread,
                    onShift = viewModel::shift,
                )
                else -> PreviewContent(
                    plan = plan,
                    minutesPerDay = state.info?.minutesPerDay,
                    totalChapters = state.info?.totalChapters ?: plan.allChapters.size,
                    onStart = viewModel::subscribe,
                )
            }
        }
        }
    }

    askName?.let { kind ->
        NameDialog(
            onDismiss = { askName = null },
            onConfirm = { name ->
                askName = null
                if (kind == ShareKind.INVITE) viewModel.inviteAs(name) else viewModel.shareProgressAs(name)
            },
        )
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Stop following this plan?") },
            text = { Text("The plan will leave your list. You can start it again whenever you like.") },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; viewModel.unsubscribe() }) { Text("Stop following") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Keep following") } },
        )
    }
}

// ----- preview (not subscribed) ----------------------------------------------------------------------------------

@Composable
private fun PreviewContent(
    plan: Plan,
    minutesPerDay: Int?,
    totalChapters: Int,
    onStart: (LocalDate) -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    var showStartSheet by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val days = if (showAll) plan.days else plan.days.take(PREVIEW_DAYS)

    val appear = rememberAppearState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp + LocalTopChromePadding.current, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        fluidItem(appear, "intro") {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(56.dp),
                ) { Box(contentAlignment = Alignment.Center) { Icon(planIcon(plan.icon), contentDescription = null) } }
                Spacer(Modifier.width(12.dp))
                Text(
                    plan.description.ifBlank { "A steady path through the Bible, one day at a time." },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        fluidItem(appear, "stats") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(lengthLabelShort(plan), "length", Modifier.weight(1f))
                StatTile("$totalChapters", "chapters", Modifier.weight(1f))
                StatTile(minutesPerDay?.let { "$it min" } ?: "-", "a day", Modifier.weight(1f))
            }
        }
        fluidItem(appear, "start") {
            Button(onClick = { showStartSheet = true }, modifier = Modifier.fillMaxWidth()) { Text("Start this plan") }
        }
        fluidItem(appear, "daysTitle") {
            Text("What you will read", style = MaterialTheme.typography.titleMedium)
        }
        items(days, key = { "preview-" + it.day }) { d ->
            Column {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Day ${d.day}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(64.dp),
                    )
                    Text(
                        if (d.isEmpty) "Rest" else dayReferenceText(d),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (d.isEmpty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
                HorizontalDivider()
            }
        }
        if (plan.days.size > PREVIEW_DAYS) {
            fluidItem(appear, "more") {
                TextButton(onClick = { showAll = !showAll }) {
                    Icon(
                        if (showAll) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(if (showAll) "Show fewer days" else "Show all days")
                }
            }
        }
    }

    if (showStartSheet) {
        ModalBottomSheet(onDismissRequest = { showStartSheet = false }, sheetState = rememberModalBottomSheetState()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("When would you like to begin?", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Already part-way through? Pick the date you started and your plan will line up with today.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { showStartSheet = false; onStart(LocalDate.now()) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start today") }
                OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("Pick a start date") }
            }
        }
    }
    if (showPicker) {
        PlanDatePickerDialog(
            initial = LocalDate.now(),
            onConfirm = { showPicker = false; showStartSheet = false; onStart(it) },
            onDismiss = { showPicker = false },
        )
    }
}

private fun lengthLabelShort(plan: Plan): String {
    val readings = readingDays(plan)
    return if (readings in 1 until plan.totalDays) "$readings readings" else "${plan.totalDays} days"
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ----- subscribed ------------------------------------------------------------------------------------------------

@Composable
private fun SubscribedContent(
    subscribed: SubscribedPlan,
    noteDays: Set<Int>,
    partners: List<Partner>,
    onNote: (day: Int) -> Unit,
    onInvite: () -> Unit,
    onShareProgress: () -> Unit,
    onNudge: (Partner) -> Unit,
    onRemovePartner: (Partner) -> Unit,
    onOpenReader: (book: Int, chapter: Int) -> Unit,
    onListen: (List<app.word.core.model.ChapterRef>) -> Unit,
    onToggle: (Int) -> Unit,
    onSpread: () -> Unit,
    onShift: () -> Unit,
) {
    val plan = subscribed.plan
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var selectedDay by rememberSaveable { mutableStateOf<Int?>(null) }
    val total = plan.totalDays.coerceAtLeast(1)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(48.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp + LocalTopChromePadding.current, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item("header", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val dayNow = subscribed.todayDay.coerceIn(1, total)
                val summary = if (subscribed.started) {
                    "Day $dayNow of $total, ends ${formatDate(subscribed.endDate)}"
                } else {
                    "Starts ${formatDate(subscribed.startDate)}, ends ${formatDate(subscribed.endDate)}"
                }
                Text(summary, style = MaterialTheme.typography.titleMedium)
                val percent = (subscribed.progress * 100).toInt()
                LinearWavyProgressIndicator(
                    progress = { subscribed.progress },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$percent percent complete" },
                )
                if (subscribed.isBehind) {
                    CatchUpBanner(subscribed, onSpread = onSpread, onShift = onShift)
                }
                when {
                    subscribed.isFinished -> FinishedCard()
                    !subscribed.started -> InfoCard(
                        "Your plan begins on ${formatDate(subscribed.startDate)}. Nothing to do until then.",
                    )
                    else -> {
                        val today = plan.day(subscribed.todayDay)?.takeIf { !it.isEmpty }
                        if (today != null) {
                            TodayCard(
                                day = today,
                                via = subscribed.completed[today.day],
                                hasNote = today.day in noteDays,
                                onNote = { onNote(today.day) },
                                onOpenReader = onOpenReader,
                                onListen = { onListen(today.chapters) },
                                onToggle = { onToggle(today.day) },
                            )
                        } else {
                            InfoCard("Nothing is scheduled today. Pick any day below to read or listen whenever you like.")
                        }
                    }
                }
                PartnersCard(subscribed, partners, onInvite, onShareProgress, onNudge, onRemovePartner)
            }
        }
        item("gridTitle", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("All days", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val todayIndex = plan.days.indexOfFirst { it.day == subscribed.todayDay }
                if (subscribed.started && todayIndex >= 0) {
                    TextButton(onClick = { scope.launch { gridState.animateScrollToItem(2 + todayIndex) } }) {
                        Text("Go to today")
                    }
                }
            }
        }
        items(plan.days, key = { "day-" + it.day }) { d ->
            DayCell(
                day = d.day,
                status = subscribed.status(d.day),
                hasNote = d.day in noteDays,
                onClick = { selectedDay = d.day },
            )
        }
    }

    val sel = selectedDay
    val selDay = sel?.let { plan.day(it) }
    if (sel != null && selDay != null && !selDay.isEmpty) {
        ModalBottomSheet(onDismissRequest = { selectedDay = null }, sheetState = rememberModalBottomSheetState()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Day ${selDay.day}", style = MaterialTheme.typography.titleLarge)
                Text(
                    formatDate(PlanSchedule.dateOf(subscribed.startDate, selDay.day)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                selDay.sections.forEach { s ->
                    Column {
                        if (s.label.isNotBlank()) {
                            Text(s.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(s.reference, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                DayActions(
                    day = selDay,
                    via = subscribed.completed[selDay.day],
                    hasNote = selDay.day in noteDays,
                    onNote = { selectedDay = null; onNote(selDay.day) },
                    onOpenReader = { b, c -> selectedDay = null; onOpenReader(b, c) },
                    onListen = { selectedDay = null; onListen(selDay.chapters) },
                    onToggle = { onToggle(selDay.day) },
                    showChips = false,
                )
            }
        }
    }
}

@Composable
private fun FinishedCard() {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Celebration, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("You finished this plan", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                "What a steady journey. Every day you spent in the Word mattered. Rest in that, and begin another whenever you feel ready.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun InfoCard(text: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TodayCard(
    day: PlanDay,
    via: String?,
    hasNote: Boolean,
    onNote: () -> Unit,
    onOpenReader: (book: Int, chapter: Int) -> Unit,
    onListen: () -> Unit,
    onToggle: () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Today - Day ${day.day}", style = MaterialTheme.typography.titleMedium)
            DayActions(day, via, hasNote, onNote, onOpenReader, onListen, onToggle, showChips = true)
        }
    }
}

/** Chips for the readings plus Read / Listen / Mark done buttons for one plan day. */
@Composable
private fun DayActions(
    day: PlanDay,
    via: String?,
    hasNote: Boolean,
    onNote: () -> Unit,
    onOpenReader: (book: Int, chapter: Int) -> Unit,
    onListen: () -> Unit,
    onToggle: () -> Unit,
    showChips: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showChips) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                day.sections.forEach { s ->
                    val first = s.chapters.firstOrNull()
                    SuggestionChip(
                        onClick = { if (first != null) onOpenReader(first.book, first.chapter) },
                        label = { Text(s.reference) },
                    )
                }
            }
        }
        val first = day.chapters.firstOrNull()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (first != null) onOpenReader(first.book, first.chapter) }, enabled = first != null) {
                Text("Read")
            }
            FilledTonalButton(onClick = onListen, enabled = first != null) {
                Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text("Listen to the day")
            }
            when (via) {
                null -> OutlinedButton(onClick = onToggle) { Text("Mark done") }
                PlanCompletion.VIA_MANUAL -> FilledTonalButton(onClick = onToggle) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Done")
                }
                PlanCompletion.VIA_LISTEN -> OutlinedButton(onClick = {}, enabled = false) { Text("Done - listened") }
                else -> OutlinedButton(onClick = {}, enabled = false) { Text("Done - read") }
            }
            TextButton(onClick = onNote) {
                Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(if (hasNote) "Open note" else "Add a note")
            }
        }
    }
}

@Composable
private fun DayCell(day: Int, status: DayStatus, hasNote: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    val border: BorderStroke?
    when (status) {
        DayStatus.DONE -> { container = scheme.primaryContainer; content = scheme.onPrimaryContainer; border = null }
        DayStatus.TODAY -> { container = scheme.primaryContainer; content = scheme.onPrimaryContainer; border = BorderStroke(3.dp, scheme.primary) }
        DayStatus.MISSED -> { container = scheme.tertiaryContainer.copy(alpha = 0.6f); content = scheme.onTertiaryContainer; border = null }
        DayStatus.UPCOMING -> { container = Color.Transparent; content = scheme.onSurface; border = BorderStroke(1.dp, scheme.outlineVariant) }
        DayStatus.MOVED -> { container = scheme.surfaceVariant.copy(alpha = 0.4f); content = scheme.onSurfaceVariant.copy(alpha = 0.6f); border = null }
    }
    val statusText = when (status) {
        DayStatus.DONE -> "done"
        DayStatus.TODAY -> "today"
        DayStatus.MISSED -> "waiting"
        DayStatus.UPCOMING -> "upcoming"
        DayStatus.MOVED -> "rest day"
    }
    Surface(
        onClick = onClick,
        enabled = status != DayStatus.MOVED,
        shape = RoundedCornerShape(10.dp),
        color = container,
        contentColor = content,
        border = border,
        modifier = Modifier
            .aspectRatio(1f)
            .semantics { contentDescription = "Day $day, $statusText" + if (hasNote) ", has a note" else "" },
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (status) {
                DayStatus.DONE -> Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                DayStatus.MOVED -> Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                else -> Text("$day", style = MaterialTheme.typography.labelLarge)
            }
            if (hasNote) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(6.dp)
                        .background(scheme.tertiary, androidx.compose.foundation.shape.CircleShape),
                )
            }
        }
    }
}
