@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.plans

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    modifier: Modifier = Modifier,
    viewModel: PlansViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tabChoice by rememberSaveable { mutableStateOf<Int?>(null) }
    val tab = tabChoice ?: if (state.subscribed.isEmpty()) 1 else 0
    var deleting by remember { mutableStateOf<BrowsePlan?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
            if (tab == 0) {
                if (state.subscribed.isEmpty()) {
                    item("empty") {
                        EmptyYourPlans(onBrowse = { tabChoice = 1 })
                    }
                }
                items(state.subscribed, key = { "sub-" + it.plan.id }) { sp ->
                    SubscribedPlanCard(
                        subscribed = sp,
                        onOpen = { onOpenPlan(sp.plan.id) },
                        onListen = { viewModel.listenToToday(sp) },
                        onSpread = { viewModel.spread(sp.plan.id) },
                        onShift = { viewModel.shift(sp.plan.id) },
                    )
                }
            } else {
                item("build") { BuildOwnCard(onNewPlan) }
                items(state.browse, key = { "browse-" + it.plan.id }) { item ->
                    BrowsePlanCard(
                        item = item,
                        onOpen = { onOpenPlan(item.plan.id) },
                        onDelete = { deleting = item },
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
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
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("No plan yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "A reading plan gives each day a gentle, small step. Pick one whenever you are ready - you can always change your mind.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onBrowse) { Text("Browse plans") }
        }
    }
}

@Composable
private fun PlanIconBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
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
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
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
    Card(
        onClick = onNewPlan,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Build your own plan", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Choose the books and a pace that fits your life.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun BrowsePlanCard(item: BrowsePlan, onOpen: () -> Unit, onDelete: () -> Unit) {
    val plan = item.plan
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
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
