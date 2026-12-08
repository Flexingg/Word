@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.circles

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.CircleKind
import app.word.core.circles.Member
import app.word.core.circles.Shares
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.Switch
import app.word.core.designsystem.fluid.TextButton

/** Circle settings: what I share, members (owners can remove), invites (owners), rename and leave. */
@Composable
fun CircleSettingsScreen(
    onBack: () -> Unit,
    onLeft: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CircleSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val link by viewModel.newLink.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Member?>(null) }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.left.collect { onLeft() } }
    val circle = state.circle

    CirclesPage("Circle settings", onBack, modifier, snackbar) { padding ->
        if (circle == null) {
            Text(if (state.loaded) "This circle is no longer available." else "Loading…", Modifier.padding(padding).padding(24.dp))
            return@CirclesPage
        }
        val me = state.me
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp + LocalBottomChromePadding.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FluidGroup {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(circle.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(if (circle.kind == CircleKind.COUPLE) "Couple" else "Group", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.isOwner) TextButton(onClick = { renaming = true }) { Text("Rename") }
                }
            }

            FluidSectionHeader("What I share with this circle")
            FluidGroup {
                val mine = me?.shares ?: Shares()
                val ready = me != null
                if (circle.kind == CircleKind.COUPLE) {
                    ShareRow("Share everything", "Progress, highlights and memory verses", mine == Shares.EVERYTHING, ready) { on ->
                        viewModel.setShares(mine, if (on) Shares.EVERYTHING else Shares(false, false, false))
                    }
                    FluidGroupDivider()
                }
                ShareRow("Reading progress", "Your streak, today's reading and plan day", mine.progress, ready) { viewModel.setShares(mine, mine.copy(progress = it)) }
                FluidGroupDivider()
                ShareRow("Highlights", "Show your highlights in this circle's reader layer", mine.highlights, ready) { viewModel.setShares(mine, mine.copy(highlights = it)) }
                FluidGroupDivider()
                ShareRow("Memory verses", "Your memory-verse activity", mine.memory, ready) { viewModel.setShares(mine, mine.copy(memory = it)) }
            }
            Text(
                "Notes and prayers are never shared automatically. Share a prayer from its own screen with \"Share to circle\".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
            )

            FluidSectionHeader("Notifications")
            FluidGroup {
                val notify by viewModel.notify.collectAsStateWithLifecycle()
                val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
                ShareRow(
                    "Notify me about this circle", "New prayer requests, answered prayers, shared verses, edited notes and Follow-me. Checked about every 30 minutes.",
                    notify, true,
                ) { on ->
                    viewModel.setNotify(on)
                    if (on && android.os.Build.VERSION.SDK_INT >= 33) askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            FluidSectionHeader("Prayer reminders")
            val reminders by viewModel.reminders.collectAsStateWithLifecycle()
            var addingReminder by rememberSaveable { mutableStateOf(false) }
            val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
            FluidGroup {
                reminders.forEachIndexed { i, r ->
                    if (i > 0) FluidGroupDivider()
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Pray for this list: " + r.label(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = r.enabled, onCheckedChange = { viewModel.setReminder(r, it) })
                        TextButton(onClick = { viewModel.removeReminder(r) }) { Text("Delete") }
                    }
                }
                if (reminders.isNotEmpty()) FluidGroupDivider()
                TextButton(onClick = { addingReminder = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Add a reminder to pray for this list") }
            }
            if (addingReminder) ReminderDialog(circleName = circle.name, onDismiss = { addingReminder = false }) { minute, days ->
                addingReminder = false
                viewModel.addReminder(minute, days)
                if (android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }

            FluidSectionHeader("Members")
            FluidGroup {
                state.members.sortedBy { it.displayName.lowercase() }.forEachIndexed { i, m ->
                    if (i > 0) FluidGroupDivider()
                    MemberManageRow(
                        m, isMe = m.uid == state.myUid, isOwner = circle.isOwner(m.uid), iAmOwner = state.isOwner,
                        onRemove = { removing = m }, onSetOwner = { viewModel.setOwner(m.uid, it) },
                    )
                }
            }

            if (state.isOwner) {
                FluidSectionHeader("Invites")
                FluidGroup {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "An invite link lasts 7 days. Anyone who opens it and signs in can join, so send it only to people you trust.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = viewModel::createInvite) { Text("Create invite link") }
                    }
                    val now = System.currentTimeMillis()
                    state.invites.sortedByDescending { it.created ?: 0L }.forEach { inv ->
                        FluidGroupDivider()
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Link …${inv.token.takeLast(6)}", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (inv.isExpired(now)) "Expired" else "Expires " + relativeFuture(inv.expires, now),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { viewModel.revoke(inv.token) }) { Text("Revoke") }
                        }
                    }
                }
            }

            FluidSectionHeader("Leave")
            OutlinedButton(onClick = { confirmLeave = true }) { Text(if (circle.members.size <= 1) "Delete this circle" else "Leave this circle") }
        }
    }

    val circleName = circle?.name.orEmpty()
    if (renaming) {
        var name by rememberSaveable { mutableStateOf(circleName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename circle") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { renaming = false; viewModel.rename(name) }, enabled = name.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (confirmLeave) {
        val last = (circle?.members?.size ?: 0) <= 1
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(if (last) "Delete this circle?" else "Leave $circleName?") },
            text = {
                Text(
                    if (last) "You are the only member, so the circle and everything in it will be deleted. This can't be undone."
                    else "Your progress is removed from the circle. Requests you wrote stay, shown as written by \"Former member\". You'll need a new invite to come back.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmLeave = false; viewModel.leave() }) { Text(if (last) "Delete" else "Leave") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
    removing?.let { m ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${m.displayName}?") },
            text = { Text("They lose access to this circle. They can only return with a new invite.") },
            confirmButton = { TextButton(onClick = { removing = null; viewModel.removeMember(m.uid) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    link?.let { InviteSheet(it, circleName, onDismiss = { viewModel.newLink.value = null }) }
}

@Composable
private fun ShareRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun MemberManageRow(m: Member, isMe: Boolean, isOwner: Boolean, iAmOwner: Boolean, onRemove: () -> Unit, onSetOwner: (Boolean) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Initial(m.displayName, 36.dp, m.photoUrl)
        Column(Modifier.weight(1f)) {
            Text(m.displayName + if (isMe) " (you)" else "", style = MaterialTheme.typography.bodyLarge)
            Text(if (isOwner) "Owner" else "Member", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (iAmOwner && !isMe) {
            androidx.compose.foundation.layout.Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Manage ${m.displayName}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (isOwner) "Make member" else "Make owner") }, onClick = { menu = false; onSetOwner(!isOwner) })
                    DropdownMenuItem(text = { Text("Remove from circle") }, onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}

private fun relativeFuture(ms: Long?, now: Long): String {
    if (ms == null) return ""
    val days = ((ms - now) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "today"
        days == 1 -> "tomorrow"
        else -> "in $days days"
    }
}

/** The new invite: the link to copy or send to any app, and a QR code for someone next to you. */
@Composable
private fun InviteSheet(link: String, circleName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Invite to $circleName", style = MaterialTheme.typography.titleLarge)
            QrCode(link)
            Text(link, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { copyText(context, link); copied = true }) { Text(if (copied) "Copied" else "Copy link") }
                Button(onClick = { shareText(context, "Join \"$circleName\" on Word: $link") }) { Text("Share…") }
            }
            Text("Valid for 7 days. You can revoke it any time in Circle settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun copyText(context: Context, text: String) {
    runCatching { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Circle invite", text)) }
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Invite").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Pick a time and which days; the reminder opens this circle's prayer list. */
@Composable
private fun ReminderDialog(circleName: String, onDismiss: () -> Unit, onSave: (minuteOfDay: Int, days: Int) -> Unit) {
    val time = androidx.compose.material3.rememberTimePickerState(initialHour = 21, initialMinute = 0, is24Hour = false)
    var weekdays by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pray for the $circleName list") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.TimePicker(state = time)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    app.word.core.designsystem.fluid.FilterChip(selected = !weekdays, onClick = { weekdays = false }, label = { Text("Every day") })
                    app.word.core.designsystem.fluid.FilterChip(selected = weekdays, onClick = { weekdays = true }, label = { Text("Weekdays") })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(time.hour * 60 + time.minute, if (weekdays) app.word.core.model.prayer.ReminderRule.WEEKDAYS else app.word.core.model.prayer.ReminderRule.EVERY_DAY) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
