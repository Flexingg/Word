package app.word.feature.progress

import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidItem
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.wordPanel
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.fluidTopAppBarColors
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilterChip
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.model.habit.YearSummary
import java.time.format.TextStyle
import java.util.Locale

/** A calm look back over one calendar year. Reached from the Progress screen; `word://year`. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YearInReviewScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: YearInReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val summary = state.summary

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Year in review") },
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
        if (state.loading || summary == null) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                if (state.loading) LoadingIndicator(Modifier.size(56.dp))
                else Text("Nothing to look back on yet.", style = MaterialTheme.typography.bodyLarge)
            }
            return@FluidScaffold
        }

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
            if (state.years.size > 1) {
                fluidItem(appear, "years") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.years, key = { it }) { y ->
                            FilterChip(selected = y == state.selectedYear, onClick = { viewModel.selectYear(y) }, label = { Text(y.toString()) })
                        }
                    }
                }
            }
            if (summary.isEmpty) {
                fluidItem(appear, "empty") {
                    Text(
                        "${summary.year} is open to you. Whatever you read or hear will gather here.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                fluidItem(appear, "hero") { HeroCard(summary) }
                fluidItem(appear, "chapters") {
                    StatCard(
                        "Chapters and verses",
                        listOf(
                            "Read" to "${summary.chaptersRead} chapters, ${"%,d".format(summary.versesRead)} verses",
                            "Listened" to "${summary.chaptersListened} chapters, ${"%,d".format(summary.versesListened)} verses",
                        ),
                    )
                }
                fluidItem(appear, "highlights") {
                    val book = summary.topBook?.let { state.bookNames[it] }
                    StatCard(
                        "Highlights",
                        listOfNotNull(
                            "Longest streak" to if (summary.longestStreak == 1) "1 day" else "${summary.longestStreak} days",
                            book?.let { "Most-read book" to "$it (${summary.topBookChapters} ${if (summary.topBookChapters == 1) "chapter" else "chapters"})" },
                            summary.busiestMonth?.let {
                                "Busiest month" to "${it.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())} (${duration(summary.busiestMonthMinutes)})"
                            },
                        ),
                    )
                }
            }
        }
    }
}

private fun duration(minutes: Int): String = when {
    minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
    else -> "$minutes min"
}

@Composable
private fun HeroCard(s: YearSummary) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().wordPanel(scheme.primary, featured = true, motif = app.word.core.designsystem.BlobShape.SUNNY12),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${s.year} in the Word", style = MaterialTheme.typography.titleMedium, color = scheme.primary)
            Text(duration(s.totalMinutes), style = MaterialTheme.typography.displaySmall, color = scheme.onSurface)
            Text(
                "${duration(s.readMinutes)} reading  -  ${duration(s.listenMinutes)} listening, over ${if (s.activeDays == 1) "1 day" else "${s.activeDays} days"}.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatCard(title: String, rows: List<Pair<String, String>>) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = false),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.primary)
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                    Text(value, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(0.6f))
                }
            }
        }
    }
}
