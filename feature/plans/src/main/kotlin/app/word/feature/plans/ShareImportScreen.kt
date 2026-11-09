@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.SharePreview
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.model.plans.PlanShare

/**
 * What a shared invite or check-in would do, and the choice to go ahead. Opened from a `word://join?code=` link or from
 * "Join with a code" on the Plans screen. [onDone] gets the plan to open afterwards, if any.
 */
@Composable
fun ShareImportScreen(
    onBack: () -> Unit,
    onDone: (planId: String?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ShareImportViewModel = hiltViewModel(),
) {
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) { viewModel.done.collect { onDone(it.planId) } }
    LaunchedEffect(error) {
        error?.let { snackbar.showSnackbar(it); viewModel.consumeError() }
    }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Read together") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val p = preview) {
                null -> LoadingIndicator(Modifier.align(Alignment.Center))
                SharePreview.Invalid -> Message(
                    "That does not look like a Word invite or check-in. Ask for it to be sent again, or copy the whole message.",
                    onBack,
                )
                is SharePreview.InviteFrom -> InviteContent(p, viewModel)
                is SharePreview.CheckInFrom -> CheckInContent(p, viewModel)
            }
        }
    }
}

@Composable
private fun Message(text: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = onBack, modifier = Modifier.padding(top = 16.dp)) { Text("Back") }
    }
}

@Composable
private fun InviteContent(p: SharePreview.InviteFrom, viewModel: ShareImportViewModel) {
    val invite = p.invite
    val name = invite.from.name
    val theirStart = formatDate(invite.startDate)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text("$name invited you to read together", style = MaterialTheme.typography.titleMedium)
                Text(invite.planName, style = MaterialTheme.typography.headlineSmall)
                Text("Day 1 is $theirStart", style = MaterialTheme.typography.bodyMedium)
            }
        }
        when {
            !p.planKnown -> Text(
                "This plan is not on your phone, so it cannot be joined here. Ask $name to share it again.",
                style = MaterialTheme.typography.bodyMedium,
            )
            p.following -> {
                Text(
                    "You already follow this plan (day 1 is ${p.myStart?.let(::formatDate) ?: "set"}). Add $name as a reading partner to see their progress.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { viewModel.join(invite, p.myStart ?: invite.startDate) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Add $name as a partner")
                }
            }
            else -> {
                Text(
                    "You will follow the plan on your own phone and can share check-ins with $name whenever you like.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { viewModel.join(invite, invite.startDate) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Join, starting $theirStart")
                }
                // Joining late: starting today keeps the plan gentle instead of opening already behind.
                if (invite.startDate != viewModel.today) {
                    OutlinedButton(onClick = { viewModel.join(invite, viewModel.today) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Start today instead")
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckInContent(p: SharePreview.CheckInFrom, viewModel: ShareImportViewModel) {
    val c = p.checkIn
    val percent = (p.standing.progress * 100).toInt()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text("${c.from.name}'s check-in", style = MaterialTheme.typography.titleMedium)
                Text(c.planName, style = MaterialTheme.typography.headlineSmall)
                Text(PlanShare.summary(p.standing), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(
                    progress = { p.standing.progress },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$percent percent complete" },
                )
            }
        }
        if (p.known) {
            Text("This updates ${c.from.name}'s earlier check-in.", style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = { viewModel.saveCheckIn(c) }, modifier = Modifier.fillMaxWidth()) { Text("Save check-in") }
        if (!p.following && p.planKnown) {
            OutlinedButton(onClick = { viewModel.saveCheckIn(c, followFrom = c.startDate) }, modifier = Modifier.fillMaxWidth()) {
                Text("Save it and follow ${c.planName} too")
            }
        }
    }
}
