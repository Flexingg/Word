package app.word.feature.circles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Extras
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.TextButton

/** A plan the circle reads together: everyone's day with "caught up" badges, today's reading, and a reflection per day. */
@Composable
fun CirclePlanScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CirclePlanViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var reflecting by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.gone.collect { onBack() } }
    val plan = ui.plan

    CirclesPage(
        title = plan?.name ?: "Plan", onBack = onBack, modifier = modifier, snackbar = snackbar,
        actions = { if (plan != null && plan.createdBy == ui.myUid) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete plan") } },
    ) { padding ->
        if (plan == null) {
            Text(if (ui.loaded) "This plan no longer exists." else "Loading…", Modifier.padding(padding).padding(24.dp))
            return@CirclesPage
        }
        val total = plan.days.size
        val shownDay = (if (day >= 1) day else ui.today).coerceIn(1, maxOf(1, total))
        val mine = plan.progress[ui.myUid] ?: 0
        val name = { b: Int -> ui.bookNames[b] ?: "Book $b" }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp + LocalBottomChromePadding.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { FluidSectionHeader("Everyone") }
            item {
                FluidGroup {
                    ui.members.sortedBy { if (it.uid == ui.myUid) "" else it.displayName.lowercase() }.forEachIndexed { i, m ->
                        if (i > 0) FluidGroupDivider()
                        val done = plan.progress[m.uid] ?: 0
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Initial(m.displayName, 36.dp, m.photoUrl)
                            Column(Modifier.weight(1f)) {
                                Text(m.displayName + if (m.uid == ui.myUid) " (you)" else "", style = MaterialTheme.typography.bodyLarge)
                                Text("Day $done of $total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val st = Extras.standing(done, ui.today, total)
                            Text(
                                Extras.standingLabel(st), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                                color = if (st is Extras.Standing.Behind) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            item { FluidSectionHeader("Day $shownDay") }
            item {
                FluidGroup {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dayStr = plan.days.getOrNull(shownDay - 1).orEmpty()
                        Text(Extras.dayLabel(dayStr, name).ifBlank { "Rest day" }, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Extras.dayChapters(dayStr).firstOrNull()?.let { c -> FilledTonalButton(onClick = { onOpenReader(c.book, c.chapter, null) }) { Text("Read") } }
                            if (shownDay > mine) Button(onClick = { viewModel.markDone(shownDay) }) { Text("Mark day $shownDay done") }
                            else Text("You've finished this day", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.CenterVertically))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { day = (shownDay - 1).coerceAtLeast(1) }, enabled = shownDay > 1) { Text("Previous day") }
                            OutlinedButton(onClick = { day = (shownDay + 1).coerceAtMost(total) }, enabled = shownDay < total) { Text("Next day") }
                        }
                    }
                }
            }

            item { FluidSectionHeader("Reflections on day $shownDay") }
            val today = ui.reflections.filter { it.day == shownDay }
            item {
                FluidGroup {
                    today.forEachIndexed { i, r ->
                        if (i > 0) FluidGroupDivider()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.text, style = MaterialTheme.typography.bodyMedium)
                            Text(r.authorName.ifBlank { "Former member" } + " · " + relativeTime(r.created), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (today.isNotEmpty()) FluidGroupDivider()
                    val has = today.any { it.author == ui.myUid }
                    TextButton(onClick = { reflecting = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(if (has) "Edit my reflection" else "Add a reflection") }
                }
            }
        }
        if (reflecting) {
            val mineText = ui.reflections.firstOrNull { it.day == shownDay && it.author == ui.myUid }?.text.orEmpty()
            TextPromptDialog("Reflection on day $shownDay", "What stood out?", initial = mineText, onDismiss = { reflecting = false }, onSubmit = { reflecting = false; viewModel.reflect(shownDay, it) })
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this plan?") },
            text = { Text("Everyone's progress and reflections are deleted.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
