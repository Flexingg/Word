@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package app.word.feature.prayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.word.core.data.PrayerGroup
import app.word.core.data.PrayerPerson
import app.word.core.data.SUGGESTED_PRAYER_GROUPS
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.DatePickerDialog
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SuggestionChip
import app.word.core.designsystem.fluid.TextButton
import app.word.core.model.prayer.PrayerSchedule
import app.word.core.model.prayer.ReminderRule
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

// ----- person ----------------------------------------------------------------------------------------------------

/**
 * Adds or edits a person: name, the groups they're in (with a quick way to add a new group) and a free note.
 * [onAddGroup] creates a group and hands back its id so it can be ticked straight away.
 */
@Composable
internal fun PersonDialog(
    initial: PrayerPerson?,
    groups: List<PrayerGroup>,
    onAddGroup: (name: String, then: (String) -> Unit) -> Unit,
    onSave: (name: String, note: String, groupIds: List<String>) -> Unit,
    onDismiss: () -> Unit,
    initialGroupId: String? = null,
    onRemove: (() -> Unit)? = null,
) {
    var removing by rememberSaveable { mutableStateOf(false) }
    if (removing && initial != null && onRemove != null) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove ${initial.name}?") },
            text = { Text("Their note and group memberships will be removed. Their prayers, answers and reminders will stay.") },
            confirmButton = { TextButton(onClick = { onRemove(); onDismiss() }) { Text("Delete person") } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
        )
        return
    }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var chosen by rememberSaveable { mutableStateOf(initial?.groupIds ?: listOfNotNull(initialGroupId)) }
    var newGroup by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add a person" else "Edit ${initial.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Groups", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { g ->
                        FilterChip(
                            selected = g.id in chosen,
                            onClick = { chosen = if (g.id in chosen) chosen - g.id else chosen + g.id },
                            label = { Text(g.name) },
                        )
                    }
                    val adding = newGroup
                    if (adding == null) {
                        SuggestionChip(onClick = { newGroup = "" }, label = { Text("New group") }, icon = { Icon(Icons.Outlined.Add, null) })
                    }
                }
                newGroup?.let { text ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { newGroup = it },
                            placeholder = { Text("Family, church, small group…") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            if (text.isNotBlank()) onAddGroup(text) { id -> if (id !in chosen) chosen = chosen + id }
                            newGroup = null
                        }) { Icon(Icons.Outlined.Check, "Add group") }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onRemove != null) {
                    TextButton(onClick = { removing = true }) { Text("Delete person", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, note, chosen.toList()); onDismiss() }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ----- groups ----------------------------------------------------------------------------------------------------

/** Lists the user's groups to rename or delete, adds new ones, and offers common names until they exist. */
@Composable
internal fun GroupsDialog(
    people: List<PrayerPerson>,
    onMembers: (String, Map<String, Boolean>) -> Unit,
    groups: List<PrayerGroup>,
    onAdd: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var editText by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<PrayerGroup?>(null) }
    var managing by rememberSaveable { mutableStateOf<String?>(null) }
    val group = groups.find { it.id == managing }
    if (group != null) {
        MembersDialog(group, people, onSave = { onMembers(group.id, it) }, onDismiss = { managing = null })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Groups") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (groups.isEmpty()) {
                    Text("Groups gather the people you pray for, like family or your church.")
                }
                if (groups.isNotEmpty()) Text("Tap a group to manage its members.")
                groups.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (editing == g.id) {
                            OutlinedTextField(
                                value = editText,
                                onValueChange = { editText = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                enabled = editText.isNotBlank() && groups.none { it.id != g.id && it.name.equals(editText.trim(), true) },
                                onClick = { onRename(g.id, editText); editing = null },
                            ) { Icon(Icons.Outlined.Check, "Save name") }
                        } else {
                            val count = people.count { g.id in it.groupIds }
                            TextButton(onClick = { managing = g.id }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Groups, null)
                                Text("${g.name} ($count)", Modifier.padding(start = 6.dp))
                            }
                            IconButton(onClick = { editing = g.id; editText = g.name }) { Icon(Icons.Outlined.Edit, "Rename ${g.name}") }
                            IconButton(onClick = { confirmDelete = g }) { Icon(Icons.Outlined.Delete, "Delete ${g.name}") }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New group") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onAdd(newName); newName = "" }, enabled = newName.isNotBlank()) {
                        Icon(Icons.Outlined.Add, "Add group")
                    }
                }
                val have = groups.map { it.name.lowercase() }.toSet()
                val suggestions = SUGGESTED_PRAYER_GROUPS.filter { it.lowercase() !in have }
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { s ->
                            SuggestionChip(onClick = { onAdd(s) }, label = { Text(s) }, icon = { Icon(Icons.Outlined.Add, null) })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${g.name}?") },
            text = { Text("The people and prayers in it stay; they just won't be grouped under ${g.name} any more.") },
            confirmButton = { TextButton(onClick = { onDelete(g.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

// ----- answered --------------------------------------------------------------------------------------------------

/** Marks a prayer answered (or edits the answer): the date and a note on how God answered it. */
@Composable
internal fun AnswerDialog(
    initialNote: String,
    initialDate: LocalDate,
    editing: Boolean,
    onSave: (note: String, date: LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var note by rememberSaveable { mutableStateOf(initialNote) }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var pickDate by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "Answered prayer" else "Mark as answered") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("How was it answered?") },
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { pickDate = true }) {
                    Icon(Icons.Outlined.Event, null)
                    Text("  Answered " + MEDIUM_DATE.format(date))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(note, date); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickDate) {
        DayPicker(date, allowPast = true, allowFuture = false, onPick = { date = it }, onDismiss = { pickDate = false })
    }
}

/** A date picker in UTC days (how Material's picker counts), limited to the past or the future. */
@Composable
internal fun DayPicker(initial: LocalDate, allowPast: Boolean, allowFuture: Boolean, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val d = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                return (allowPast || !d.isBefore(today)) && (allowFuture || !d.isAfter(today))
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

// ----- reminders -------------------------------------------------------------------------------------------------

private enum class Repeat(val label: String) { DAILY("Every day"), WEEKDAYS("Weekdays"), DAYS("Choose days"), ONCE("Once") }

/** A reminder's time and how it repeats: every day, weekdays, chosen days, or once on a date. */
@Composable
internal fun ReminderDialog(initial: ReminderRule?, onSave: (ReminderRule) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val start = initial?.time ?: LocalTime.of(8, 0)
    val time = rememberTimePickerState(start.hour, start.minute, android.text.format.DateFormat.is24HourFormat(context))
    var repeat by rememberSaveable {
        mutableStateOf(
            when {
                initial == null -> Repeat.DAILY
                initial.once -> Repeat.ONCE
                initial.days == ReminderRule.EVERY_DAY -> Repeat.DAILY
                initial.days == ReminderRule.WEEKDAYS -> Repeat.WEEKDAYS
                else -> Repeat.DAYS
            },
        )
    }
    var days by rememberSaveable { mutableStateOf(initial?.days?.takeIf { it != 0 } ?: ReminderRule.EVERY_DAY) }
    var date by rememberSaveable { mutableStateOf(initial?.date?.takeIf { !it.isBefore(LocalDate.now()) } ?: LocalDate.now().plusDays(1)) }
    var pickDate by remember { mutableStateOf(false) }
    val rule = ReminderRule(
        time.hour * 60 + time.minute,
        when (repeat) {
            Repeat.DAILY -> ReminderRule.EVERY_DAY
            Repeat.WEEKDAYS -> ReminderRule.WEEKDAYS
            Repeat.DAYS -> days
            Repeat.ONCE -> 0
        },
        date.takeIf { repeat == Repeat.ONCE },
    )
    val valid = if (repeat == Repeat.ONCE) PrayerSchedule.next(rule, System.currentTimeMillis(), ZoneId.systemDefault()) != null
    else rule.days != 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add a reminder" else "Edit reminder") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimePicker(time)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Repeat.entries.forEach { r -> FilterChip(selected = repeat == r, onClick = { repeat = r }, label = { Text(r.label) }) }
                }
                if (repeat == Repeat.DAYS) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayOfWeek.entries.forEach { d ->
                            val bit = ReminderRule.bit(d)
                            FilterChip(
                                selected = days and bit != 0,
                                onClick = { days = days xor bit },
                                label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                            )
                        }
                    }
                }
                if (repeat == Repeat.ONCE) {
                    OutlinedButton(onClick = { pickDate = true }) {
                        Icon(Icons.Outlined.Event, null)
                        Text("  " + MEDIUM_DATE.format(date))
                    }
                    if (!valid) {
                        Text("Pick a time that hasn't passed yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(rule); onDismiss() }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickDate) {
        DayPicker(date, allowPast = false, allowFuture = true, onPick = { date = it }, onDismiss = { pickDate = false })
    }
}

@Composable
private fun MembersDialog(
    group: PrayerGroup,
    people: List<PrayerPerson>,
    onSave: (Map<String, Boolean>) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var changes by rememberSaveable { mutableStateOf(hashMapOf<String, Boolean>()) }
    fun selected(p: PrayerPerson) = changes[p.id] ?: (group.id in p.groupIds)
    val visible = people.filter { it.name.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${group.name} · ${people.count { selected(it) }} selected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Search people") }, modifier = Modifier.fillMaxWidth(),
                )
                if (visible.isEmpty()) Text(if (people.isEmpty()) "Add someone on the People tab first." else "No matching people.")
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    visible.forEach { person ->
                        val checked = selected(person)
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked) { include ->
                                changes = HashMap(changes).apply {
                                    if (include == (group.id in person.groupIds)) remove(person.id) else put(person.id, include)
                                }
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(person.name, Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = changes.isNotEmpty(), onClick = { onSave(changes); onDismiss() }) { Text("Save members") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
