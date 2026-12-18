package app.word.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.memory.ProgressiveCloze
import app.word.core.model.memory.ReviewRating

/**
 * The review queue: one verse at a time with blanks for how well it is known. Tap a blank (or "Show all") to check
 * yourself, then grade how it went; each button shows when the verse would come back.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MemoryReviewScreen(
    onBack: () -> Unit,
    onOpenDeck: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MemoryReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text(if (state.remaining > 0) "Review · ${state.remaining} left" else "Review") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    },
                    actions = {
                        if (canUndo) TextButton(onClick = viewModel::undo) { Text("Undo") }
                        IconButton(onClick = onOpenDeck) { Icon(Icons.Outlined.Style, contentDescription = "Deck") }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
    ) { inner ->
        val card = state.card
        // With catechism cards in the deck, a row of chips picks the whole queue or one catechism.
        Column(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding())) {
        val content = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)
        if (state.filters.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = state.filterId == null, onClick = { viewModel.setFilter(null) }, label = { Text("All") })
                state.filters.forEach { (id, title) ->
                    FilterChip(selected = state.filterId == id, onClick = { viewModel.setFilter(id) }, label = { Text(title, maxLines = 1) })
                }
            }
        }
        when {
            state.loading -> Box(content, contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
            card != null -> CardPage(
                card, state.remaining, content.padding(bottom = inner.calculateBottomPadding() + 12.dp),
                onSnooze = viewModel::snooze, onReveal = viewModel::reveal, onRevealAll = viewModel::revealAll, onGrade = viewModel::grade,
                onOpenReader = { onOpenReader(card.card.verseStart / 1_000_000, card.card.verseStart / 1_000 % 1_000, card.card.verseStart % 1_000) },
            )
            state.summary != null -> SummaryPage(state.summary!!, content, onDone = onBack, onOpenDeck = onOpenDeck, onAgain = viewModel::start)
            else -> NothingDuePage(state, content, onOpenDeck)
        }
        }
    }
}

@Composable
private fun CardPage(
    card: ReviewCardUi,
    remaining: Int,
    modifier: Modifier,
    onSnooze: () -> Unit,
    onReveal: (Int) -> Unit,
    onRevealAll: () -> Unit,
    onGrade: (ReviewRating) -> Unit,
    onOpenReader: () -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            card.reference, Modifier.weight(1f, fill = false),
                            style = if (card.isCatechism) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        )
                        Text(
                            if (card.card.isNew) "New" else ProgressiveCloze.stageLabel(card.card.clozeStage),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // A catechism card: the question is the front, the answer below is what you recite.
                    card.front?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                    androidx.compose.runtime.key(card.card.id, card.card.updated) {
                        var mode by remember { mutableStateOf("Review") }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (option in listOf("Review", "Initials", "Type")) {
                                FilterChip(selected = mode == option, onClick = { mode = option }, label = { Text(option) })
                            }
                            TextButton(onClick = onSnooze) { Text("Later · 1 hr") }
                        }
                        val answer = card.parts.joinToString("") { it.text }
                        when (mode) {
                            "Initials" -> {
                                var show by remember { mutableStateOf(false) }
                                Text(if (show) answer else initials(answer))
                                TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Reveal") }
                            }
                            "Type" -> TypedRecall(answer)
                            else -> ClozeText(card, onReveal)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (card.hasBlanks && !card.allRevealed) {
                    OutlinedButton(onClick = onRevealAll) { Text("Show all") }
                    Text("Tap a blank to reveal it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (!card.isCatechism) {
                    TextButton(onClick = onOpenReader) { Text("Read in context") }
                }
            }
        }
        Text(
            "How well did you know it?", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val scheme = MaterialTheme.colorScheme
            for (rating in ReviewRating.entries) {
                val container = when (rating) {
                    ReviewRating.AGAIN -> scheme.errorContainer
                    ReviewRating.HARD -> scheme.secondaryContainer
                    ReviewRating.GOOD -> scheme.primaryContainer
                    ReviewRating.EASY -> scheme.tertiaryContainer
                }
                FilledTonalButton(
                    onClick = { onGrade(rating) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = container),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(rating.label(), style = MaterialTheme.typography.labelLarge)
                        Text(card.intervals[rating].orEmpty(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun ReviewRating.label() = when (this) {
    ReviewRating.AGAIN -> "Again"
    ReviewRating.HARD -> "Hard"
    ReviewRating.GOOD -> "Good"
    ReviewRating.EASY -> "Easy"
}

@Composable
private fun SummaryPage(summary: SessionSummary, modifier: Modifier, onDone: () -> Unit, onOpenDeck: () -> Unit, onAgain: () -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Session complete", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${summary.reviewed} ${if (summary.reviewed == 1) "review" else "reviews"} · ${(summary.recalled * 100).toInt()}% recalled",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (rating in ReviewRating.entries) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(rating.label(), style = MaterialTheme.typography.bodyLarge)
                        Text((summary.byRating[rating] ?: 0).toString(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (summary.newCards > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("New cards started", style = MaterialTheme.typography.bodyLarge)
                        Text(summary.newCards.toString(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Time", style = MaterialTheme.typography.bodyLarge)
                    Text(if (summary.minutes < 1) "under a minute" else "${summary.minutes} min", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Button(onClick = onDone, Modifier.fillMaxWidth()) { Text("Done") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAgain, Modifier.weight(1f)) { Text("Check for more") }
            OutlinedButton(onClick = onOpenDeck, Modifier.weight(1f)) { Text("Open deck") }
        }
    }
}

@Composable
private fun NothingDuePage(state: ReviewUiState, modifier: Modifier, onOpenDeck: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        val empty = state.deckSize == 0
        Text(if (empty) "Nothing to memorize yet" else "All caught up", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            when {
                empty && state.filterId != null -> "This catechism has no cards yet. Open it and choose Memorize all."
                empty -> "Select a verse in the reader, open the ⋮ menu and choose Memorize, or memorize a catechism."
                state.nextDueIn != null -> "The next review is in ${state.nextDueIn}."
                else -> "Today's new verses are done."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        OutlinedButton(onClick = onOpenDeck) { Text(if (empty) "Open deck" else "See all cards") }
    }
}
