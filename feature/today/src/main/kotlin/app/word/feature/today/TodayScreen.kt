package app.word.feature.today

import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.CookieShape
import app.word.core.designsystem.ExpressiveIconBadge
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.WavyLinearProgress
import app.word.core.designsystem.cornerMotif
import app.word.core.designsystem.fluidSharedBounds
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.pressBounce
import app.word.core.designsystem.wordPanel
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.fluidItem
import app.word.core.designsystem.LocalBottomChromePadding
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import app.word.core.designsystem.fluid.Button
import androidx.compose.material3.ButtonDefaults
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedButton
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.Note
import app.word.core.data.PassageIndex
import androidx.compose.material.icons.outlined.EditNote
import app.word.core.data.ContinueTarget
import app.word.core.data.HabitStats
import app.word.core.data.LastMode
import app.word.core.data.TodayPlanReading
import app.word.core.data.AchievedMilestone
import app.word.core.model.ChapterRef

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TodayScreen(
    onContinueReading: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenProgress: () -> Unit,
    onOpenPlans: () -> Unit,
    onOpenPlan: (planId: String) -> Unit,
    /** Opens the memory verse review queue. */
    onOpenMemory: () -> Unit = {},
    /** Opens (or starts) the general note for the given ISO date. */
    onDayNote: (isoDate: String) -> Unit,
    /** Opens (or starts) the note of one plan day. */
    onPlanNote: (planId: String, planName: String, planDay: Int, isoDate: String) -> Unit,
    /** Opens the built-in quick search across verses, notes, marks, and Strong's. */
    onOpenSearch: (() -> Unit)? = null,
    /** Opens Balaam's Donkey directly (null when disabled in settings). */
    onAskDonkey: (() -> Unit)? = null,
    /** The "Your circles" card (supplied by the app, null when Circles is not in this build). */
    circlesCard: (@Composable () -> Unit)? = null,
    readingGoal: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val memoryDue by viewModel.memoryDue.collectAsStateWithLifecycle()
    val stats = state.stats

    if (stats == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator(Modifier.size(56.dp))
        }
        return
    }

    val appear = rememberAppearState()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + LocalTopChromePadding.current, bottom = 16.dp + LocalBottomChromePadding.current),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cards rise in one after another the first time Today opens; n is each card's order on screen.
        var n = 0

        if (onOpenSearch != null) {
            fluidItem(appear, "quick-search", n++) {
                Column {
                    QuickSearchBar(onOpenSearch = onOpenSearch, onAskDonkey = onAskDonkey)
                    readingGoal()
                    val pref = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("navigation", 0)
                    val tip = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(!pref.getBoolean("tip", false)) }
                    if (tip.value) TextButton(onClick = {
                        tip.value = false
                        pref.edit().putBoolean("tip", true).apply()
                    }) { Text("Hold any bottom tab for shortcuts and help. Got it") }
                }
            }
        }

        items(stats.unseenMilestones, key = { "ms-" + it.milestone.id }) { m ->
            MilestoneBanner(m, onDismiss = { viewModel.dismissMilestone(m.milestone.id) })
        }

        state.target?.let { target ->
            fluidItem(appear, "continue", n++) {
                ContinueCard(
                    target = target,
                    bookName = state.bookNames[target.book] ?: "Book ${target.book}",
                    onContinueReading = onContinueReading,
                    onListen = { ref, pos -> viewModel.playChapter(ref, pos) },
                    onRead = { onOpenReader(target.book, target.chapter, null) },
                )
            }
        }

        fluidItem(appear, "goal", n++) { GoalRingCard(stats.goalProgress) }

        fluidItem(appear, "streak", n++) { StreakCard(stats.streak, stats.weekDots) }

        state.verse?.let { verse ->
            fluidItem(appear, "verse", n++) {
                VerseOfDayCard(
                    verse = verse,
                    onReadInContext = { onOpenReader(verse.ref.book, verse.ref.chapter, verse.ref.verseStart) },
                )
            }
        }

        if (memoryDue > 0) {
            fluidItem(appear, "memory", n++) { MemoryDueCard(memoryDue, onOpenMemory) }
        }
        if (circlesCard != null) {
            fluidItem(appear, "circles", n++) { circlesCard() }
        }

        if (state.plans.isNotEmpty()) {
            fluidItem(appear, "plans-title", n++) {
                Text("Today's plan", style = MaterialTheme.typography.titleLarge)
            }
            val first = n
            itemsIndexed(state.plans, key = { _, it -> "plan-" + it.subscribed.plan.id }) { i, reading ->
                PlanCard(
                    reading = reading,
                    note = state.planNotes[reading.subscribed.plan.id],
                    onNote = {
                        val sub = reading.subscribed
                        onPlanNote(
                            sub.plan.id, sub.plan.name, reading.day.day,
                            app.word.core.model.plans.PlanSchedule.dateOf(sub.startDate, reading.day.day).toString(),
                        )
                    },
                    onOpenPlan = { onOpenPlan(reading.subscribed.plan.id) },
                    onRead = { ref -> onOpenReader(ref.book, ref.chapter, null) },
                    onListenAll = { chapters, start -> viewModel.playQueue(chapters, start) },
                    modifier = Modifier.fluidAppear(appear, "plan-" + reading.subscribed.plan.id, first + i),
                )
            }
            n += state.plans.size
        } else if (!state.hasPlanSubscription) {
            fluidItem(appear, "plans-invite", n++) { FollowPlanCard(onOpenPlans) }
        }

        fluidItem(appear, "day-note", n++) {
            DayNoteCard(note = state.dayNote, onClick = { onDayNote(stats.today.toString()) })
        }

        fluidItem(appear, "prompt", n++) {
            NotificationPromptCard(
                enabled = stats.settings.remindersEnabled && !stats.settings.notificationPromptDismissed,
                onDismiss = viewModel::dismissNotificationPrompt,
            )
        }

        fluidItem(appear, "progress", n) { ProgressEntry(stats, onOpenProgress) }
    }
}

// ----- milestones -------------------------------------------------------------------------------------------------

@Composable
private fun MilestoneBanner(m: AchievedMilestone, onDismiss: () -> Unit) {
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(visibleState = visible, enter = fadeIn(FluidSpring.gentle()) + expandVertically(FluidSpring.morph())) {
        Card(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
                .cornerMotif(MaterialTheme.colorScheme.tertiary, BlobShape.SUNNY12, alpha = 0.14f),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveIconBadge(
                    icon = Icons.Outlined.Eco,
                    tint = MaterialTheme.colorScheme.onTertiary,
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    shape = FlowerShape,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        m.milestone.title, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        m.milestone.message, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Thanks") }
                }
            }
        }
    }
}

// ----- continue ---------------------------------------------------------------------------------------------------

private fun formatPosition(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

@Composable
private fun ContinueCard(
    target: ContinueTarget,
    bookName: String,
    onContinueReading: () -> Unit,
    onListen: (ChapterRef, Long) -> Unit,
    onRead: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val title: String
    val detail: String
    when {
        target.fresh -> {
            title = "Start with the Gospel of John"
            detail = "A gentle place to begin"
        }
        target.mode == LastMode.LISTEN -> {
            title = "Continue listening"
            detail = if (target.positionMs >= 1000) "$bookName ${target.chapter} - ${formatPosition(target.positionMs)} in"
            else "$bookName ${target.chapter}"
        }
        else -> {
            title = "Continue reading"
            // Verse 0 is the chapter heading (the reader saves it when you stop at the top of a chapter).
            detail = if (target.verse > 0) "$bookName ${target.chapter}:${target.verse}" else "$bookName ${target.chapter}"
        }
    }

    Card(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .cornerMotif(scheme.primary, BlobShape.FLOWER8, alpha = 0.14f),
        colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveIconBadge(
                    icon = if (target.mode == LastMode.LISTEN && !target.fresh) Icons.Outlined.Headphones else Icons.Outlined.AutoStories,
                    tint = scheme.onPrimary,
                    containerColor = scheme.primary,
                    shape = FlowerShape,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    Text(detail, style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(
                Modifier.padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val listening = target.mode == LastMode.LISTEN && !target.fresh
                Button(
                    onClick = {
                        when {
                            target.fresh -> onRead()
                            listening -> onListen(target.ref, target.positionMs)
                            else -> onContinueReading()
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                ) {
                    Icon(
                        if (listening) Icons.Outlined.PlayArrow else Icons.Outlined.AutoStories,
                        contentDescription = null, modifier = Modifier.size(20.dp),
                    )
                    Text(
                        if (listening) "Resume" else if (target.fresh) "Begin" else "Continue",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                TextButton(
                    onClick = { if (listening) onRead() else onListen(target.ref, 0L) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        if (listening) Icons.Outlined.AutoStories else Icons.Outlined.Headphones,
                        contentDescription = null, modifier = Modifier.size(18.dp),
                    )
                    Text(if (listening) "Read instead" else "Listen instead", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

// ----- plans ------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanCard(
    reading: TodayPlanReading,
    note: Note?,
    onNote: () -> Unit,
    onOpenPlan: () -> Unit,
    onRead: (ChapterRef) -> Unit,
    onListenAll: (List<ChapterRef>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val plan = reading.subscribed.plan
    val complete = reading.dayComplete
    val chapters = reading.chapters
    val next = reading.nextUndone ?: chapters.firstOrNull()

    val totalChapters = chapters.size.coerceAtLeast(1)
    val doneCount = if (complete) chapters.size else chapters.count { it in reading.doneChapters }
    val dayFraction = if (chapters.isEmpty()) (if (complete) 1f else 0f) else doneCount.toFloat() / totalChapters
    Card(
        modifier.fluidSharedBounds("plan-${plan.id}").fillMaxWidth()
            .wordPanel(MaterialTheme.colorScheme.primary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onOpenPlan),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(plan.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Day ${reading.day.day} of ${plan.totalDays}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Open plan")
            }

            WavyLinearProgress(
                progress = dayFraction,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                reading.day.sections.forEach { section ->
                    val done = complete || (section.chapters.isNotEmpty() && section.chapters.all { it in reading.doneChapters })
                    FilterChip(
                        selected = done,
                        onClick = { section.chapters.firstOrNull()?.let(onRead) },
                        label = { Text(section.label) },
                        leadingIcon = if (done) {
                            { Icon(Icons.Outlined.Check, contentDescription = "Done", modifier = Modifier.size(18.dp)) }
                        } else null,
                    )
                }
            }

            if (complete) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Eco, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Today's reading is complete",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (next != null) {
                    FilledTonalButton(onClick = { onRead(next) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(if (complete) "Read again" else "Read", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (chapters.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            val start = if (complete) 0 else reading.nextUndone?.let { chapters.indexOf(it) }?.coerceAtLeast(0) ?: 0
                            onListenAll(chapters, start)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Listen to all", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                TextButton(onClick = onNote, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (note != null) "Day ${reading.day.day} note" else "Add a note", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun FollowPlanCard(onOpenPlans: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .cornerMotif(scheme.secondary, BlobShape.CLOVER4, alpha = 0.14f),
        colors = CardDefaults.cardColors(containerColor = scheme.secondaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Follow a reading plan", style = MaterialTheme.typography.titleMedium,
                color = scheme.onSecondaryContainer,
            )
            Text(
                "A small daily portion, picked for you. Start whenever you like.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSecondaryContainer,
            )
            FilledTonalButton(onClick = onOpenPlans, modifier = Modifier.heightIn(min = 48.dp)) { Text("Browse plans") }
        }
    }
}

// ----- notification prompt ------------------------------------------------------------------------------------

@Composable
private fun NotificationPromptCard(enabled: Boolean, onDismiss: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33 || !enabled) return
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    if (granted) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) granted = true else onDismiss()
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Want a gentle daily reminder?", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "A quiet nudge at a time that suits you. You can change or turn it off any time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Turn on") }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not now") }
            }
        }
    }
}

// ----- progress entry -----------------------------------------------------------------------------------------

@Composable
private fun ProgressEntry(stats: HabitStats, onOpenProgress: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val total = stats.coverage.whole.chapters.takeIf { it > 0 } ?: 1189
    val covered = stats.coverage.whole.any
    val minutes = stats.totalMinutes
    val time = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
    Card(
        onClick = onOpenProgress,
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.tertiary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.padding(20.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ExpressiveIconBadge(
                icon = Icons.Outlined.Eco,
                tint = scheme.onTertiaryContainer,
                containerColor = scheme.tertiaryContainer,
                shape = CookieShape,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Column(Modifier.weight(1f)) {
                Text("Your progress", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$time in the Word  -  $covered of $total chapters",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** Today's general note: a prompt to write, or a glance at what is already there. */
@Composable
private fun DayNoteCard(note: Note?, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val preview = note?.let { PassageIndex.snippet(it, max = 140) }.orEmpty()
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ExpressiveIconBadge(
                icon = Icons.Outlined.EditNote,
                tint = scheme.onSecondaryContainer,
                containerColor = scheme.secondaryContainer,
                shape = CircleShape,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Today's note", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        note == null -> "What stood out today? A thought, a prayer, something you are thankful for."
                        preview.isNotBlank() -> preview
                        else -> note.title.ifBlank { "Open today's note" }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = if (note == null) "Write today's note" else "Open today's note")
        }
    }
}

@Composable
private fun QuickSearchBar(
    onOpenSearch: () -> Unit,
    onAskDonkey: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        shape = CircleShape,
        color = lerp(scheme.surfaceContainerHigh, scheme.primary, 0.08f),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .pressBounce(0.97f)
            .clickable(role = Role.Button, onClick = onOpenSearch),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = if (onAskDonkey != null) 6.dp else 18.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = "Search",
                tint = scheme.primary,
            )
            Text(
                text = "Search verses, notes, Strong's…",
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onAskDonkey != null) {
                app.word.core.designsystem.fluid.IconButton(onClick = onAskDonkey) {
                    Icon(
                        com.cor925.donkey.ui.DonkeyIcons.Donkey,
                        contentDescription = "Ask Balaam's Donkey",
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
