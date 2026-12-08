package app.word.feature.circles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Activity
import app.word.core.circles.CirclePrayer
import app.word.core.circles.Member
import app.word.core.circles.REACTIONS
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton
import java.time.LocalDate

/** The circle's home: who is in it and how they are doing, the prayer list, and the latest activity with reactions. */
@Composable
fun CircleHomeScreen(
    onBack: () -> Unit,
    onOpenSettings: (String) -> Unit,
    onOpenPrayer: (cid: String, pid: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CircleHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var answeredTab by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    val circle = state.circle
    // Removed from the circle (or it was deleted): nothing to show here any more.
    LaunchedEffect(state.loaded, circle) { if (state.loaded && circle == null && viewModel.state.value.members.isEmpty()) { /* shown below */ } }

    CirclesPage(
        title = circle?.name ?: "Circle", onBack = onBack, modifier = modifier, snackbar = snackbar,
        actions = { IconButton(onClick = { onOpenSettings(viewModel.cid) }) { Icon(Icons.Outlined.Settings, "Circle settings") } },
    ) { padding ->
        if (circle == null || state.myUid !in circle.members) {
            Text(
                if (state.loaded) "You're not in this circle (it may have been deleted, or you were removed)." else "Loading…",
                Modifier.padding(padding).padding(24.dp), style = MaterialTheme.typography.bodyLarge,
            )
            return@CirclesPage
        }
        val names = state.members.associate { it.uid to it.displayName }
        val today = remember { LocalDate.now().toString() }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp + LocalBottomChromePadding.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { FluidSectionHeader("Members") }
            item {
                FluidGroup {
                    state.members.sortedBy { if (it.uid == state.myUid) "" else it.displayName.lowercase() }.forEachIndexed { i, m ->
                        if (i > 0) FluidGroupDivider()
                        MemberRow(m, state.progress[m.uid], isMe = m.uid == state.myUid, isOwner = circle.isOwner(m.uid))
                    }
                }
            }

            item { FluidSectionHeader("Prayer") }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val open = state.prayers.count { !it.isAnswered }
                    val done = state.prayers.count { it.isAnswered }
                    FilterChip(selected = !answeredTab, onClick = { answeredTab = false }, label = { Text("Praying ($open)") })
                    FilterChip(selected = answeredTab, onClick = { answeredTab = true }, label = { Text("Answered ($done)") })
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { adding = true }) { Icon(Icons.Outlined.Add, null); Text(" Add request") }
                    }
                }
            }
            val shown = state.prayers.filter { it.isAnswered == answeredTab }.let { l -> if (answeredTab) l.sortedByDescending { it.answered } else l }
            if (shown.isEmpty()) {
                item {
                    Text(
                        if (answeredTab) "Answered prayers will be kept here." else "No prayer requests yet. Add one, or share one of your own from the prayer screen.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            } else {
                item {
                    FluidGroup {
                        shown.forEachIndexed { i, p ->
                            if (i > 0) FluidGroupDivider()
                            PrayerRow(
                                p, names, today, myUid = state.myUid,
                                onOpen = { onOpenPrayer(viewModel.cid, p.id) }, onPrayed = { viewModel.iPrayed(p) },
                            )
                        }
                    }
                }
            }

            item { FluidSectionHeader("Recent activity") }
            if (state.activity.isEmpty()) {
                item { Text("Nothing yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp)) }
            } else {
                item {
                    FluidGroup {
                        state.activity.forEachIndexed { i, a ->
                            if (i > 0) FluidGroupDivider()
                            ActivityRow(a, state.myUid, onReact = { viewModel.react(a, it) })
                        }
                    }
                }
            }
        }
    }
    if (adding) AddPrayerDialog(onDismiss = { adding = false }, onAdd = { t, w -> adding = false; viewModel.addPrayer(t, w) })
}

@Composable
private fun MemberRow(m: Member, p: app.word.core.circles.MemberProgress?, isMe: Boolean, isOwner: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Initial(m.displayName)
        Column(Modifier.weight(1f)) {
            Text(
                m.displayName + (if (isMe) " (you)" else "") + (if (isOwner) " · owner" else ""),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val line = when {
                p != null -> progressLine(p.streak, p.todayDone, p.todayLabel) + (p.planName?.let { " · $it, day ${p.planDay}" } ?: "")
                isMe -> "You aren't sharing progress with this circle"
                else -> "Not sharing progress"
            }
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (p?.todayDone == true) Icon(Icons.Outlined.Check, "Read today", tint = MaterialTheme.colorScheme.primary)
    }
}

/** Who prayed today, and how many times in all. */
internal fun prayedSummary(p: CirclePrayer, names: Map<String, String>, today: String): String {
    val todayNames = p.prayedBy.filter { it.value == today }.keys.map { names[it] ?: "Former member" }.sorted()
    return buildList {
        if (todayNames.isNotEmpty()) add("Prayed today by " + todayNames.joinToString(", "))
        if (p.prayedCount > 0) add(if (p.prayedCount == 1) "1 prayer" else "${p.prayedCount} prayers")
    }.joinToString(" · ")
}

@Composable
private fun PrayerRow(p: CirclePrayer, names: Map<String, String>, today: String, myUid: String?, onOpen: () -> Unit, onPrayed: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(p.text, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        val who = listOfNotNull(p.forWhom?.let { "For $it" }, "from " + (names[p.author] ?: p.authorName.ifBlank { "Former member" }))
        Text(who.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (p.isAnswered && !p.praise.isNullOrBlank()) {
            Text("Answered: ${p.praise}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        val summary = prayedSummary(p, names, today)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!p.isAnswered) {
                val prayedToday = myUid != null && p.prayedBy[myUid] == today
                FilledTonalButton(onClick = onPrayed, enabled = !prayedToday) { Text(if (prayedToday) "Prayed" else "I prayed") }
            }
        }
    }
}

@Composable
private fun ActivityRow(a: Activity, myUid: String?, onReact: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(a.summary, style = MaterialTheme.typography.bodyMedium)
        Text(relativeTime(a.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ReactionRow(a, myUid, onReact)
    }
}

/** The four contract reactions with how many people chose each; the user's own is filled. */
@Composable
internal fun ReactionRow(a: Activity, myUid: String?, onReact: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (emoji in REACTIONS) {
            val n = a.reactions.values.count { it == emoji }
            FilterChip(
                selected = myUid != null && a.reactions[myUid] == emoji,
                onClick = { onReact(emoji) },
                label = { Text(if (emoji == "amen") "Amen" else emoji + (if (n > 0) " $n" else "") + "") },
            )
        }
    }
}

@Composable
private fun AddPrayerDialog(onDismiss: () -> Unit, onAdd: (String, String?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var forWhom by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New prayer request") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(2000) }, label = { Text("Request") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = forWhom, onValueChange = { forWhom = it.take(80) }, label = { Text("For (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text, forWhom.ifBlank { null }) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
