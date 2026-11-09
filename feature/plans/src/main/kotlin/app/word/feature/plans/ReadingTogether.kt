package app.word.feature.plans

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.word.core.data.Partner
import app.word.core.data.SubscribedPlan
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton

/** Hands [text] to the system share sheet, so it can go by whatever the two people already use. */
fun shareText(context: Context, text: String, chooserTitle: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}

/** What the share is for; chosen before the first share so the user can be asked for a name once. */
enum class ShareKind { INVITE, PROGRESS }

/**
 * "Reading together": the people following this plan with the user and how they are getting on, from the check-ins
 * they shared. There is no server, so each person sends a check-in whenever they like; the card says how old each is.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartnersCard(
    subscribed: SubscribedPlan,
    partners: List<Partner>,
    onInvite: () -> Unit,
    onShareProgress: () -> Unit,
    onNudge: (Partner) -> Unit,
    onRemove: (Partner) -> Unit,
    modifier: Modifier = Modifier,
) {
    var removing by remember { mutableStateOf<Partner?>(null) }
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Reading together", style = MaterialTheme.typography.titleMedium)
            }
            if (partners.isEmpty()) {
                Text(
                    "Read this plan alongside a friend. You each follow it on your own phone and share a quick check-in " +
                        "whenever you like, so you can encourage each other.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = onInvite) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Invite a friend", Modifier.padding(start = 8.dp))
                }
            } else {
                partners.forEach { p ->
                    PartnerRow(p, subscribed, onNudge = { onNudge(p) }, onRemove = { removing = p })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onShareProgress) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Share my progress", Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton(onClick = onInvite) { Text("Invite another") }
                }
            }
        }
    }

    removing?.let { p ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop reading with ${p.name}?") },
            text = { Text("Their check-ins for this plan will be removed from your phone. You can add them again if they invite you.") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(p) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun PartnerRow(partner: Partner, mine: SubscribedPlan, onNudge: () -> Unit, onRemove: () -> Unit) {
    val standing = partner.standing(mine.today)
    val scheme = MaterialTheme.colorScheme
    val (status, behind) = when {
        !partner.hasCheckIn -> "No check-in yet" to false
        standing.finished -> "Finished" to false
        !standing.started -> "Starts ${formatDate(partner.startDate)}" to false
        standing.behind -> "${standing.missed} days behind" to true
        standing.missed == 1 -> "1 day behind" to false
        else -> "On track" to false
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                partner.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(status, style = MaterialTheme.typography.labelLarge, color = if (behind) scheme.tertiary else scheme.primary)
        }
        if (partner.hasCheckIn) {
            val percent = (standing.progress * 100).toInt()
            LinearProgressIndicator(
                progress = { standing.progress },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "${partner.name}: $percent percent complete" },
            )
            Text(
                "${standing.done} of ${standing.total} days done · you ${mine.completedDays.size}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Text(
                "Checked in " + DateUtils.getRelativeTimeSpanString(partner.asOf, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    .toString().replaceFirstChar { it.lowercase() },
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Text(
                "They have joined. Their progress shows here once they share a check-in.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Row {
            TextButton(onClick = onNudge) { Text("Send a nudge") }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}

/** Asks for the name partners will see, once, the first time the user shares. */
@Composable
fun NameDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This is the name your reading partners will see next to your progress.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
