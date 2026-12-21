@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.plans

import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.FlowerShape
import app.word.core.designsystem.fluidSharedBounds
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.wordPanel
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.FluidAppear
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.LocalBottomChromePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Headphones
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import androidx.compose.material3.ButtonDefaults
import app.word.core.designsystem.fluid.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import app.word.core.designsystem.fluid.FilledTonalButton
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import app.word.core.designsystem.fluid.SingleChoiceSegmentedButtonRow
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Text
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.material.icons.outlined.Groups
import app.word.core.model.plans.PlanShare
import app.word.core.designsystem.fluid.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.SubscribedPlan

@Composable
fun PlansScreen(
    onOpenPlan: (planId: String) -> Unit,
    onNewPlan: () -> Unit,
    /** Opens the confirmation for an invite or check-in code pasted by the user. */
    onJoinWithCode: (code: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlansViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tabChoice by rememberSaveable { mutableStateOf<Int?>(null) }
    val tab = tabChoice ?: if (state.subscribed.isEmpty()) 1 else 0
    var deleting by remember { mutableStateOf<BrowsePlan?>(null) }
    var pasting by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val appear = rememberAppearState()
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + LocalTopChromePadding.current, bottom = 16.dp + LocalBottomChromePadding.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("tabs") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Your plans", "Browse").forEachIndexed { i, label ->
                        SegmentedButton(
                            selected = tab == i,
                            onClick = { tabChoice = i },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
            }
            item("join") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { pasting = true }) {
                        Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Join with a code", Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (tab == 0) {
                if (state.subscribed.isEmpty()) {
                    item("empty") {
                        EmptyYourPlans(onBrowse = { tabChoice = 1 })
                    }
                }
                itemsIndexed(state.subscribed, key = { _, it -> "sub-" + it.plan.id }) { i, sp ->
                    FluidAppear(appear, "sub-" + sp.plan.id, i + 1, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) {
                    SubscribedPlanCard(
                        subscribed = sp,
                        onOpen = { onOpenPlan(sp.plan.id) },
                        onListen = { viewModel.listenToToday(sp) },
                        onSpread = { viewModel.spread(sp.plan.id) },
                        onShift = { viewModel.shift(sp.plan.id) },
                    )
                    }
                }
            } else {
                item("build") { BuildOwnCard(onNewPlan) }
                itemsIndexed(state.browse, key = { _, it -> "browse-" + it.plan.id }) { i, item ->
                    FluidAppear(appear, "browse-" + item.plan.id, i + 2, Modifier.animateItem(FluidSpring.gentle(), FluidSpring.morph(), FluidSpring.calm())) {
                    BrowsePlanCard(
                        item = item,
                        onOpen = { onOpenPlan(item.plan.id) },
                        onDelete = { deleting = item },
                    )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalBottomChromePadding.current))
    }

    if (pasting) {
        JoinCodeDialog(
            onDismiss = { pasting = false },
            onContinue = { code -> pasting = false; onJoinWithCode(code) },
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this plan?") },
            text = { Text("\"${target.plan.name}\" will be removed from your list of plans.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCustom(target.plan.id)
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun EmptyYourPlans(onBrowse: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().wordPanel(scheme.primary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("No plan yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "A reading plan gives each day a gentle, small step. Pick one whenever you are ready - you can always change your mind.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onBrowse) { Text("Browse plans") }
        }
    }
}

@Composable
private fun PlanIconBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Surface(
        shape = FlowerShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.size(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null) }
    }
}

@Composable
private fun SubscribedPlanCard(
    subscribed: SubscribedPlan,
    onOpen: () -> Unit,
    onListen: () -> Unit,
    onSpread: () -> Unit,
    onShift: () -> Unit,
) {
    val plan = subscribed.plan
    val total = plan.totalDays.coerceAtLeast(1)
    val dayNow = subscribed.todayDay.coerceIn(1, total)
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onOpen,
        modifier = Modifier.fluidSharedBounds("plan-${subscribed.plan.id}").fillMaxWidth()
            .wordPanel(scheme.primary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlanIconBadge(planIcon(plan.icon))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(plan.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val sub = when {
                        subscribed.isFinished -> "Completed - well done"
                        !subscribed.started -> "Starts ${formatDate(subscribed.startDate)}"
                        else -> "Day $dayNow of $total"
                    }
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val percent = (subscribed.progress * 100).toInt()
            LinearWavyProgressIndicator(
                progress = { subscribed.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "$percent percent complete" },
            )
            val today = subscribed.todayReading
            if (today != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Today", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(dayReferenceText(today), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(onClick = onListen, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(Icons.Outlined.Headphones, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text("Listen to today")
                    }
                }
            } else if (subscribed.started && !subscribed.isFinished) {
                Text(
                    "Nothing is scheduled today. Open the plan to pick up wherever you like.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (subscribed.isBehind) {
                CatchUpBanner(subscribed, onSpread = onSpread, onShift = onShift, compact = true)
            }
        }
    }
}

@Composable
private fun BuildOwnCard(onNewPlan: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onNewPlan,
        modifier = Modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = true, motif = BlobShape.CLOVER4),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(32.dp), tint = scheme.secondary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Build your own plan", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Choose the books and a pace that fits your life.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BrowsePlanCard(item: BrowsePlan, onOpen: () -> Unit, onDelete: () -> Unit) {
    val plan = item.plan
    val scheme = MaterialTheme.colorScheme
    Card(
        onClick = onOpen,
        modifier = Modifier.fluidSharedBounds("plan-${plan.id}").fillMaxWidth().wordPanel(scheme.tertiary, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            PlanIconBadge(planIcon(plan.icon))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(plan.name, style = MaterialTheme.typography.titleMedium)
                if (plan.description.isNotBlank()) {
                    Text(
                        plan.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                val minutes = minutesLabel(item.minutesPerDay)
                Text(
                    listOfNotNull(lengthLabel(plan), minutes).joinToString("  -  "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (plan.custom) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete ${plan.name}")
                }
            }
        }
    }
}

/**
 * Paste an invite or check-in that did not open as a link (many messengers do not make `word://` links tappable). The
 * whole chat message can be pasted; the code inside it is found.
 */
@Composable
private fun JoinCodeDialog(onDismiss: () -> Unit, onContinue: (code: String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val code = remember(text) { PlanShare.extractCode(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join with a code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste the invite or check-in a friend sent you. You can paste the whole message.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Invite or check-in") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { clipboard.getText()?.text?.let { text = it } }) { Text("Paste from clipboard") }
                if (text.isNotBlank() && code == null) {
                    Text("No code found yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = { code?.let(onContinue) }, enabled = code != null) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
