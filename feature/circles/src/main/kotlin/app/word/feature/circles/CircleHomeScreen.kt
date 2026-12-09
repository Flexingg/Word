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
import androidx.compose.ui.text.font.FontStyle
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
    onOpenNote: (cid: String, nid: String) -> Unit,
    onOpenStudy: (cid: String, sid: String) -> Unit,
    onOpenPlan: (cid: String, planId: String) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    onOpenCatechism: (catechismId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CircleHomeViewModel = hiltViewModel(),
    extras: CircleExtrasViewModel = hiltViewModel(),
    catechisms: CircleCatechismsViewModel = hiltViewModel(),
) {
    val catState by catechisms.state.collectAsStateWithLifecycle()
    var openCatechism by remember { mutableStateOf<String?>(null) }
    val notes by extras.notes.collectAsStateWithLifecycle()
    val studies by extras.studies.collectAsStateWithLifecycle()
    val circlePlans by extras.plansList.collectAsStateWithLifecycle()
    val sharedBooks by extras.books.collectAsStateWithLifecycle()
    val installedBookIds by extras.installedBookIds.collectAsStateWithLifecycle()
    val downloadingBookId by extras.downloadingBookId.collectAsStateWithLifecycle()
    val verseLabel by extras.verseLabel.collectAsStateWithLifecycle()
    var newNote by rememberSaveable { mutableStateOf(false) }
    var newStudy by rememberSaveable { mutableStateOf(false) }
    var newPlan by rememberSaveable { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var answeredTab by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(extras) { extras.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(extras) {
        extras.open.collect { (kind, id) ->
            when (kind) { "note" -> onOpenNote(extras.cid, id); "study" -> onOpenStudy(extras.cid, id); "plan" -> onOpenPlan(extras.cid, id) }
        }
    }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(catechisms) { catechisms.messages.collect { snackbar.showSnackbar(it) } }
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
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Opened from a prayer reminder: members, [verse of the week], [journal button], then the prayer header.
        val prayerIndex = 2 + (if (circle.verseOfWeek != null) 2 else 0) + (if (circle.catechismOfWeek != null) 2 else 0) + (if (circle.kind == app.word.core.circles.CircleKind.COUPLE) 1 else 0)
        LaunchedEffect(viewModel.section, circle.id) { if (viewModel.section == "prayer") listState.scrollToItem(prayerIndex) }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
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

            circle.verseOfWeek?.let { vow ->
                item { FluidSectionHeader("Verse of the week") }
                item {
                    FluidGroup {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(verseLabel ?: "\u2026", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Set by ${names[vow.setBy] ?: "a member"} \u00B7 ${relativeTime(vow.at)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            circle.catechismOfWeek?.let { questionOfWeekItems(it, names) }
            if (circle.kind == app.word.core.circles.CircleKind.COUPLE) {
                item {
                    FilledTonalButton(onClick = extras::openJournal, modifier = Modifier.fillMaxWidth()) { Text("Today's journal") }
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

            item { FluidSectionHeader("Shared notes") }
            item {
                FluidGroup {
                    notes.filter { it.kind != app.word.core.circles.NoteKinds.JOURNAL }.forEachIndexed { i, n ->
                        if (i > 0) FluidGroupDivider()
                        Column(Modifier.fillMaxWidth().clickable { onOpenNote(viewModel.cid, n.id) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(n.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.bodyLarge)
                            Text("Edited ${relativeTime(n.updated)} by ${names[n.updatedBy] ?: "a member"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(onClick = { newNote = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Icon(Icons.Outlined.Add, null); Text(" New note") }
                }
            }

            if (sharedBooks.isNotEmpty()) {
                item { FluidSectionHeader("Shared books") }
                item {
                    FluidGroup {
                        sharedBooks.forEachIndexed { i, b ->
                            if (i > 0) FluidGroupDivider()
                            val installed = b.id in installedBookIds
                            val downloading = downloadingBookId == b.id
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(b.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val meta = listOfNotNull(
                                        b.author.takeIf { it.isNotBlank() },
                                        "${b.sectionCount} ${if (b.sectionCount == 1) "chapter" else "chapters"}",
                                        "shared by ${b.addedByName}".takeIf { b.addedByName.isNotBlank() },
                                    ).joinToString(" · ")
                                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (installed) {
                                    FilledTonalButton(onClick = { onOpenBook(b.id, 0, 0) }) { Text("Read") }
                                } else {
                                    OutlinedButton(onClick = { extras.downloadBook(b) }, enabled = !downloading) {
                                        Text(if (downloading) "Downloading…" else "Download")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { FluidSectionHeader("Studies") }
            item {
                FluidGroup {
                    studies.forEachIndexed { i, st ->
                        if (i > 0) FluidGroupDivider()
                        Column(Modifier.fillMaxWidth().clickable { onOpenStudy(viewModel.cid, st.id) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(st.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            val cur = st.schedule.getOrNull(st.current)
                            Text(if (cur != null) "Week ${cur.week ?: (st.current + 1)}: ${cur.label}" else "No passages yet", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            st.follow?.takeIf { it.uid != state.myUid && app.word.core.circles.Extras.followLive(it, System.currentTimeMillis()) }?.let {
                                Text("${it.name.ifBlank { "Someone" }} is leading now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    TextButton(onClick = { newStudy = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Icon(Icons.Outlined.Add, null); Text(" New study") }
                }
            }

            item { FluidSectionHeader("Plans together") }
            item {
                FluidGroup {
                    circlePlans.forEachIndexed { i, p ->
                        if (i > 0) FluidGroupDivider()
                        Column(Modifier.fillMaxWidth().clickable { onOpenPlan(viewModel.cid, p.id) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            val today = app.word.core.circles.Extras.planDayNumber(p.startDate, LocalDate.now())
                            Text(app.word.core.circles.Extras.standingLabel(app.word.core.circles.Extras.standing(p.progress[state.myUid] ?: 0, today, p.days.size)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TextButton(onClick = { newPlan = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Icon(Icons.Outlined.Add, null); Text(" Start a plan together") }
                }
            }

            catechismItems(
                catState, names, onLearn = catechisms::learn, onApply = catechisms::apply,
                onOpenLocal = onOpenCatechism, onOpen = { openCatechism = it.cat.id },
            )

            item { FluidSectionHeader("Recent activity") }
            if (state.activity.isEmpty()) {
                item { Text("Nothing yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp)) }
            } else {
                item {
                    FluidGroup {
                        state.activity.forEachIndexed { i, a ->
                            if (i > 0) FluidGroupDivider()
                            ActivityRow(a, state.myUid, names.keys, onReact = { viewModel.react(a, it) }, onOpenBook = onOpenBook)
                        }
                    }
                }
            }
        }
    }
    openCatechism?.let { id ->
        val row = catState.rows.firstOrNull { it.cat.id == id }
        if (row == null) openCatechism = null
        else CatechismQuestionsDialog(
            row.cat, canDelete = row.cat.publishedBy == state.myUid || circle?.isOwner(state.myUid) == true,
            onSetQuestion = { catechisms.setQuestionOfWeek(row.cat, it); openCatechism = null },
            onDelete = { catechisms.delete(row.cat); openCatechism = null },
            onDismiss = { openCatechism = null },
        )
    }
    if (newNote) TextPromptDialog("New shared note", "Title", onDismiss = { newNote = false }, onSubmit = { newNote = false; extras.newNote(it) })
    if (newStudy) StudyEditDialog("", "", "", "Create", onDismiss = { newStudy = false }, onSave = { t, d, sch -> newStudy = false; extras.createStudy(t, d, sch) })
    if (newPlan) StartPlanDialog(extras, onDismiss = { newPlan = false })
    if (adding) AddPrayerDialog(onDismiss = { adding = false }, onAdd = { t, w -> adding = false; viewModel.addPrayer(t, w) })
}

@Composable
private fun MemberRow(m: Member, p: app.word.core.circles.MemberProgress?, isMe: Boolean, isOwner: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Initial(m.displayName, photoUrl = m.photoUrl)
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
    // Keys of people who are no longer members are ignored (their uid is not in `names`).
    val todayNames = p.prayedBy.filter { it.value == today && it.key in names }.keys.map { names.getValue(it) }.sorted()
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
private fun ActivityRow(
    a: Activity,
    myUid: String?,
    members: Set<String>,
    onReact: (String) -> Unit,
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit,
) {
    val bookQuote = a.bookQuote
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (a.verse != null) VerseCard(a, onOpen = null)
        else if (bookQuote != null) {
            if (a.summary.isNotBlank()) {
                Text(a.summary, style = MaterialTheme.typography.bodyMedium)
            }
            androidx.compose.material3.Surface(
                onClick = { onOpenBook(bookQuote.bookId, bookQuote.section, bookQuote.start) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${bookQuote.bookTitle} · §${bookQuote.section}, ¶${bookQuote.start}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (bookQuote.quote.isNotBlank()) {
                        Text(
                            "“${bookQuote.quote}”",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                        )
                    }
                    if (bookQuote.comment.isNotBlank()) {
                        Text(bookQuote.comment, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(relativeTime(a.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(a.summary, style = MaterialTheme.typography.bodyMedium)
            Text(relativeTime(a.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ReactionRow(a, myUid, members, onReact)
    }
}

/** The four contract reactions with how many people chose each; the user's own is filled. */
@Composable
internal fun ReactionRow(a: Activity, myUid: String?, members: Set<String>, onReact: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (emoji in REACTIONS) {
            val n = a.reactions.filter { it.key in members }.values.count { it == emoji }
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
