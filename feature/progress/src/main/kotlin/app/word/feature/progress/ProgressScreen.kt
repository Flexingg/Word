package app.word.feature.progress

import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidAppear
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidItem
import app.word.core.designsystem.wordPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Spa
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.AchievedMilestone
import app.word.core.data.HabitStats
import app.word.core.model.habit.Milestone
import app.word.core.model.habit.StreakRun
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProgressScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int) -> Unit,
    onOpenYearInReview: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProgressViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats = state.stats

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Your progress") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { inner ->
        if (stats == null) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(56.dp))
            }
            return@FluidScaffold
        }

        val otBooks = remember(stats.coverage) { stats.coverage.books.filter { !it.book.isNewTestament } }
        val ntBooks = remember(stats.coverage) { stats.coverage.books.filter { it.book.isNewTestament } }

        val appear = rememberAppearState()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = inner.calculateTopPadding() + 8.dp,
                bottom = inner.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            fluidItem(appear, "totals") { TotalsCard(stats) }
            fluidItem(appear, "report") {
                val log by viewModel.log.collectAsStateWithLifecycle()
                StudyReport(stats, state.bookNames, log, onOpenReader)
            }
            fluidItem(appear, "heatmap") { HeatmapCard(stats.heatmap) }
            fluidItem(appear, "year") { YearInReviewEntry(onOpenYearInReview) }

            fluidItem(appear, "coverage-title") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Across the Bible", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Every chapter you have read or heard fills in. Tap one to open it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CoverageLegend()
                }
            }
            fluidItem(appear, "ot-header") { TestamentHeader("Old Testament", stats.coverage.oldTestament) }
            items(otBooks, key = { "b-" + it.book.id }) {
                FluidAppear(appear, "b-" + it.book.id, -1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) { BookCoverageRow(it, onOpenReader) }
            }
            fluidItem(appear, "nt-header") { TestamentHeader("New Testament", stats.coverage.newTestament) }
            items(ntBooks, key = { "b-" + it.book.id }) {
                FluidAppear(appear, "b-" + it.book.id, -1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) { BookCoverageRow(it, onOpenReader) }
            }

            fluidItem(appear, "streaks") { StreakHistoryCard(stats) }
            fluidItem(appear, "milestones") { MilestonesCard(stats.milestones) }
            fluidItem(appear, "week") { WeekCard(stats, state.bookNames) }
        }
    }
}

// ----- totals -----------------------------------------------------------------------------------------------------

private fun duration(minutes: Int): String = when {
    minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
    else -> "$minutes min"
}

private fun dayWord(n: Int) = if (n == 1) "1 day" else "$n days"

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TotalsCard(stats: HabitStats) {
    val total = stats.coverage.whole.chapters.takeIf { it > 0 } ?: 1189
    val covered = stats.coverage.whole.any
    val activeDays = remember(stats.daily) { stats.daily.values.count { it.totalSeconds > 0 || it.chapters > 0 } }
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().wordPanel(scheme.primary, featured = true, motif = BlobShape.SUNNY12),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Time in the Word", style = MaterialTheme.typography.titleMedium, color = scheme.primary)
            Text(duration(stats.totalMinutes), style = MaterialTheme.typography.displaySmall)
            Text(
                "${duration(stats.totalReadMinutes)} reading  -  ${duration(stats.totalListenMinutes)} listening",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("%,d of %,d chapters covered".format(covered, total), style = MaterialTheme.typography.titleSmall)
                LinearWavyProgressIndicator(
                    progress = { if (total == 0) 0f else (covered.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Active days", activeDays.toString(), Modifier.weight(1f))
                Stat("Current streak", dayWord(stats.streak.current), Modifier.weight(1f))
                Stat("Longest streak", dayWord(stats.streak.longest), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun YearInReviewEntry(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.tertiary, featured = true, motif = BlobShape.COOKIE9),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Year in review", style = MaterialTheme.typography.titleMedium, color = scheme.tertiary)
                Text("Look back over your year in the Word.", style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = scheme.tertiary)
        }
    }
}

// ----- streak history ---------------------------------------------------------------------------------------------

@Composable
private fun StreakHistoryCard(stats: HabitStats) {
    val fmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()) }
    val short = remember { DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()) }
    val runs = remember(stats.streak.runs) { stats.streak.runs.sortedByDescending { it.end }.take(8) }
    val maxLen = (runs.maxOfOrNull { it.length } ?: 1).coerceAtLeast(1)
    val today = stats.today

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Your streaks", style = MaterialTheme.typography.titleMedium)
            if (runs.isEmpty()) {
                Text(
                    "Your first streak starts the next time you read or listen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            runs.forEach { run ->
                StreakRunRow(run, maxLen, isCurrent = !run.end.isBefore(today.minusDays(1)) && stats.streak.current > 0, fmt = fmt, short = short)
            }
        }
    }
}

@Composable
private fun StreakRunRow(run: StreakRun, maxLen: Int, isCurrent: Boolean, fmt: DateTimeFormatter, short: DateTimeFormatter) {
    val range = if (run.start == run.end) run.start.format(fmt) else "${run.start.format(short)} - ${run.end.format(fmt)}"
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (isCurrent) "Now: " else "") + dayWord(run.length),
                style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(range, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp)),
        ) {
            Box(
                Modifier.fillMaxWidth((run.length.toFloat() / maxLen).coerceIn(0.03f, 1f)).fillMaxHeight()
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        RoundedCornerShape(4.dp),
                    ),
            )
        }
    }
}

// ----- milestones -------------------------------------------------------------------------------------------------

@Composable
private fun MilestonesCard(achieved: List<AchievedMilestone>) {
    val byId = remember(achieved) { achieved.associateBy { it.milestone.id } }
    val fmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Milestones", style = MaterialTheme.typography.headlineSmall)
        Milestone.ALL.forEach { m ->
            val got = byId[m.id]
            val scheme = MaterialTheme.colorScheme
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (got != null) scheme.primaryContainer else scheme.surfaceContainerLow,
                    contentColor = if (got != null) scheme.onPrimaryContainer else scheme.onSurface,
                ),
                shape = MaterialTheme.shapes.large,
            ) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        if (got != null) Icons.Outlined.Eco else Icons.Outlined.Spa,
                        contentDescription = if (got != null) "Reached" else "Ahead of you",
                        tint = if (got != null) scheme.primary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(m.title, style = MaterialTheme.typography.titleSmall)
                        Text(m.message, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (got != null) {
                                val d = Instant.ofEpochMilli(got.achievedAt).atZone(ZoneId.systemDefault()).toLocalDate()
                                "Reached on ${d.format(fmt)}"
                            } else "Ahead of you",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (got != null) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

// ----- this week --------------------------------------------------------------------------------------------------

@Composable
private fun WeekCard(stats: HabitStats, names: Map<Int, String>) {
    val w = stats.weekly
    val text = if (w.totalMinutes <= 0 && w.chaptersCompleted <= 0) {
        "A fresh week is open to you. A few quiet minutes is plenty."
    } else {
        val minutes = if (w.totalMinutes == 1) "1 minute" else "${w.totalMinutes} minutes"
        val chapters = when (w.chaptersCompleted) {
            0 -> ""
            1 -> ", finishing 1 chapter"
            else -> ", finishing ${w.chaptersCompleted} chapters"
        }
        val top = w.topBook?.let { names[it] }
        val topPart = if (top != null && w.topBookChapters > 0) " Most of your time was in $top." else ""
        "This week you spent $minutes in the Word on ${dayWord(w.activeDays)}$chapters.$topPart"
    }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("This week", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            if (w.totalMinutes > 0) {
                Text(
                    "${w.readMinutes} min reading  -  ${w.listenMinutes} min listening",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
