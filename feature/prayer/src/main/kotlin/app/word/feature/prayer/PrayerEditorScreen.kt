@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.prayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.Prayer
import app.word.core.data.PrayerPassage
import app.word.core.data.PrayerReminder
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.Switch
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidSharedBounds
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.glassColors
import app.word.core.model.VerseId
import app.word.core.model.prayer.PrayerSchedule
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.material3.IconButtonDefaults

/**
 * One prayer: what it's for and who it's for, linked passages, reminders, and whether and how it was answered.
 * Changes save as the user types; an untitled new prayer is never stored.
 */
@Composable
fun PrayerEditorScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PrayerEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flush() }
    val leave = { viewModel.flush(); onBack() }
    BackHandler { leave() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val glassButton = IconButtonDefaults.iconButtonColors(containerColor = glassColors(GlassLevel.Thin).fill)
    var confirmDelete by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val shareTargets by viewModel.shareTargets.collectAsStateWithLifecycle()

    FluidScaffold(
        modifier = modifier.fluidSharedBounds("prayer-${viewModel.id}").fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FluidTopBar(scrollBehavior) {
                TopAppBar(
                    title = {
                        Text(
                            if (state.saved == null) "New prayer" else if (state.saved?.answered == true) "Answered prayer" else "Prayer",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = leave, colors = glassButton) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                    },
                    actions = {
                        if (state.saved != null && shareTargets.isNotEmpty()) {
                            IconButton(onClick = { sharing = true }, colors = glassButton) { Icon(Icons.Outlined.Groups, "Share to circle") }
                        }
                        if (state.saved != null) {
                            IconButton(onClick = { confirmDelete = true }, colors = glassButton) { Icon(Icons.Outlined.Delete, "Delete prayer") }
                        }
                    },
                    colors = fluidTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        when {
            !state.loaded -> Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
            }
            state.missing -> Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("This prayer no longer exists.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onBack) { Text("Back") }
            }
            else -> EditorBody(state, viewModel, onOpenReader = { b, c, v -> viewModel.flush(); onOpenReader(b, c, v) }, Modifier.padding(padding))
        }
    }

    if (sharing) {
        AlertDialog(
            onDismissRequest = { sharing = false },
            title = { Text("Share to circle") },
            text = {
                Column {
                    Text("A copy goes to the circle's prayer list. Your own prayer stays private and separate.", style = MaterialTheme.typography.bodySmall)
                    shareTargets.forEach { c ->
                        TextButton(onClick = { sharing = false; viewModel.shareToCircle(c) }) { Text(c.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { sharing = false }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this prayer?") },
            text = { Text("Its passages, reminders and answer are deleted with it.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(); onBack() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditorBody(
    state: PrayerEditorState,
    viewModel: PrayerEditorViewModel,
    onOpenReader: (Int, Int, Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val form = state.form
    val saved = state.saved
    var pickWho by rememberSaveable { mutableStateOf(false) }
    var answering by rememberSaveable { mutableStateOf(false) }
    var editingReminder by remember { mutableStateOf<PrayerReminder?>(null) }
    var addingReminder by rememberSaveable { mutableStateOf(false) }
    var addingPerson by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WhoRow(state.who, onClick = { pickWho = true })
        OutlinedTextField(
            value = form.title,
            onValueChange = viewModel::setTitle,
            label = { Text("What are you praying for?") },
            textStyle = MaterialTheme.typography.titleMedium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.details,
            onValueChange = viewModel::setDetails,
            label = { Text("Details (optional)") },
            minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )

        AnswerSection(saved, onPrayed = viewModel::prayed, onAnswer = { answering = true }, onReopen = viewModel::reopen)

        SectionTitle("Scripture")
        saved?.passages?.forEach { p -> PassageCard(p, viewModel, onOpenReader) }
        AddPassageRow(viewModel)

        SectionTitle("Reminders")
        saved?.reminders?.forEach { r ->
            ReminderRow(r, onClick = { editingReminder = r }, onToggle = { viewModel.setReminderEnabled(r, it) }, onDelete = { viewModel.deleteReminder(r) })
        }
        if (saved?.answered == true && saved.reminders.isNotEmpty()) {
            Text(
                "Reminders are paused while this prayer is marked answered.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val askPermission = rememberNotificationPermission()
        OutlinedButton(onClick = { askPermission(); addingReminder = true }) {
            Icon(Icons.Outlined.AddAlert, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add reminder")
        }

        if (saved != null) {
            HorizontalDivider(Modifier.padding(top = 8.dp))
            Text(
                "Added ${saved.created.mediumDate()}" + if (saved.prayedCount > 0) " · ${prayedText(saved)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (pickWho) {
        WhoSheet(
            state = state,
            onMe = { viewModel.setForMe(); pickWho = false },
            onPerson = { viewModel.setPerson(it); pickWho = false },
            onGroup = { viewModel.setGroup(it); pickWho = false },
            onNewPerson = { pickWho = false; addingPerson = true },
            onDismiss = { pickWho = false },
        )
    }
    if (addingPerson) {
        PersonDialog(
            initial = null,
            groups = state.groups,
            onAddGroup = { name, then -> viewModel.addGroupThen(name, then) },
            onSave = { name, note, ids -> viewModel.addPerson(name, note, ids) },
            onDismiss = { addingPerson = false },
        )
    }
    if (answering) {
        AnswerDialog(
            initialNote = saved?.answerNote.orEmpty(),
            initialDate = saved?.answeredAt?.localDate() ?: LocalDate.now(),
            editing = saved?.answered == true,
            onSave = viewModel::markAnswered,
            onDismiss = { answering = false },
        )
    }
    if (addingReminder || editingReminder != null) {
        val r = editingReminder
        ReminderDialog(
            initial = r?.rule,
            onSave = { viewModel.saveReminder(it, r) },
            onDismiss = { addingReminder = false; editingReminder = null },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun WhoRow(who: PrayerFor, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = scheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(who.icon(), null, tint = scheme.onSecondaryContainer)
            Column(Modifier.weight(1f)) {
                Text("For", style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
                Text(
                    when (who) {
                        PrayerFor.Me -> "My own prayer life"
                        is PrayerFor.Person -> who.person.name
                        is PrayerFor.Group -> "${who.group.name} (whole group)"
                        PrayerFor.Unknown -> "Someone no longer on your list"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSecondaryContainer,
                )
            }
            Icon(Icons.Outlined.UnfoldMore, "Change who it's for", tint = scheme.onSecondaryContainer)
        }
    }
}

/** Picks who a prayer is for: the user, a person (or a new one), or a whole group. */
@Composable
private fun WhoSheet(
    state: PrayerEditorState,
    onMe: () -> Unit,
    onPerson: (String) -> Unit,
    onGroup: (String) -> Unit,
    onNewPerson: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SheetRow(Icons.Outlined.SelfImprovement, "My own prayer life", state.who == PrayerFor.Me, onMe)
            SheetRow(Icons.Outlined.PersonAdd, "Add a person…", false, onNewPerson)
            if (state.people.isNotEmpty()) {
                SheetHeader("People")
                state.people.forEach { p ->
                    val groups = p.groupIds.mapNotNull { id -> state.groups.firstOrNull { it.id == id }?.name }.joinToString(" · ")
                    SheetRow(Icons.Outlined.Person, p.name, state.form.personId == p.id, { onPerson(p.id) }, groups.ifEmpty { null })
                }
            }
            if (state.groups.isNotEmpty()) {
                SheetHeader("A whole group")
                state.groups.forEach { g ->
                    SheetRow(Icons.Outlined.Groups, g.name, state.form.personId == null && state.form.groupId == g.id, { onGroup(g.id) })
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, selected: Boolean, onClick: () -> Unit, subtitle: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = if (selected) scheme.primary else scheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (selected) scheme.primary else scheme.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun AnswerSection(saved: Prayer?, onPrayed: () -> Unit, onAnswer: () -> Unit, onReopen: () -> Unit) {
    if (saved?.answered == true) {
        AnsweredBox(saved)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onAnswer) { Text("Edit answer") }
            TextButton(onClick = onReopen) { Text("Still praying") }
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onPrayed) {
            Icon(Icons.Outlined.VolunteerActivism, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Prayed")
        }
        OutlinedButton(onClick = onAnswer) {
            Icon(Icons.Outlined.TaskAlt, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Mark answered")
        }
    }
}

@Composable
private fun PassageCard(p: PrayerPassage, viewModel: PrayerEditorViewModel, onOpenReader: (Int, Int, Int?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val id = VerseId(p.start)
    Surface(
        onClick = { onOpenReader(id.book, id.chapter, id.verse.takeIf { it > 0 }) },
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.MenuBook, null, Modifier.size(18.dp), tint = scheme.primary)
                    Text(viewModel.passageLabel(p), style = MaterialTheme.typography.titleSmall, color = scheme.primary)
                }
                val text by produceState("", p) { value = viewModel.snippet(p) }
                if (text.isNotBlank()) {
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { viewModel.removePassage(p) }) { Icon(Icons.Outlined.Close, "Remove ${viewModel.passageLabel(p)}") }
        }
    }
}

@Composable
private fun AddPassageRow(viewModel: PrayerEditorViewModel) {
    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val add = {
        if (input.isNotBlank()) scope.launch {
            error = viewModel.addPassage(input)
            if (error == null) input = ""
        }
    }
    OutlinedTextField(
        value = input,
        onValueChange = { input = it; error = null },
        placeholder = { Text("Link a passage, e.g. Philippians 4:6-7") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
        trailingIcon = { IconButton(onClick = { add() }, enabled = input.isNotBlank()) { Icon(Icons.Outlined.Add, "Link passage") } },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ReminderRow(r: PrayerReminder, onClick: () -> Unit, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    val format = rememberTimeFormat()
    val past = r.rule.once && PrayerSchedule.next(r.rule, System.currentTimeMillis(), java.time.ZoneId.systemDefault()) == null
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(PrayerSchedule.describe(r.rule, format), style = MaterialTheme.typography.bodyLarge)
                if (past) Text("Already went off", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = r.enabled && !past, onCheckedChange = onToggle, enabled = !past)
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, "Delete reminder") }
        }
    }
}

/** Asks for the notification permission on Android 13+ (reminders still save if the user says no). */
@Composable
private fun rememberNotificationPermission(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
