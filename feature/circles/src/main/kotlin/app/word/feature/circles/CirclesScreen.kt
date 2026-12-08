package app.word.feature.circles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Circle
import app.word.core.circles.CircleKind
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.LocalBottomChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.ExtendedFloatingActionButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton
import androidx.compose.material3.Switch

/**
 * "Your circles": the list, plus the two states without a list. The foss build says Circles is not part of it; a
 * signed-out user is told that Circles needs a Google sign-in (everything else in Word works without one) and gets
 * the same sign-in button as Settings > Account.
 */
@Composable
fun CirclesScreen(
    onBack: () -> Unit,
    onOpenCircle: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CirclesListViewModel = hiltViewModel(),
) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val circles by viewModel.circles.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var creating by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) { viewModel.created.collect { creating = false; onOpenCircle(it) } }

    CirclesPage("Circles", onBack, modifier, snackbar) { padding ->
        when {
            !viewModel.available -> Message(
                padding, "Circles isn't available in this build",
                "Circles (reading and praying together) needs the Google Play version of Word. Everything else works the same here.",
            )
            account == null -> Message(
                padding, "Read and pray together",
                "Circles are small private groups for your spouse, family or Bible study: see each other's reading, share a prayer list and cheer each other on. " +
                    "Joining needs a Google sign-in. Everything else in Word keeps working without an account.",
            ) {
                Button(onClick = { viewModel.signIn(context) }, enabled = !busy) { Text(if (busy) "Signing in…" else "Sign in with Google") }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            else -> {
                val list = circles
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                            bottom = 96.dp + LocalBottomChromePadding.current,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (list != null && list.isEmpty()) {
                            item {
                                Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("No circles yet", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        "Start one for you and your spouse, your family or a study group, then send an invite link. " +
                                            "If someone sent you a link, just open it.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else if (list != null) {
                            item { FluidSectionHeader("Your circles") }
                            item {
                                FluidGroup {
                                    list.forEachIndexed { i, c ->
                                        if (i > 0) FluidGroupDivider()
                                        CircleRow(c, onClick = { onOpenCircle(c.id) })
                                    }
                                }
                            }
                        }
                    }
                    ExtendedFloatingActionButton(
                        text = { Text("New circle") },
                        icon = { Icon(Icons.Outlined.Add, null) },
                        onClick = { creating = true },
                        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp).padding(bottom = LocalBottomChromePadding.current),
                    )
                }
            }
        }
    }
    if (creating) CreateCircleDialog(onDismiss = { creating = false }, onCreate = viewModel::create)
}

@Composable
private fun Message(padding: PaddingValues, title: String, body: String, extra: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(padding).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        extra()
    }
}

@Composable
private fun CircleRow(c: Circle, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(c.name, fontWeight = FontWeight.SemiBold) },
        supportingContent = {
            val n = c.members.size
            Text((if (c.kind == CircleKind.COUPLE) "Couple" else "Group") + " · " + (if (n == 1) "1 member" else "$n members"))
        },
        leadingContent = { Initial(c.name) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}

@Composable
private fun CreateCircleDialog(onDismiss: () -> Unit, onCreate: (String, CircleKind, Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var couple by rememberSaveable { mutableStateOf(false) }
    var everything by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New circle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(60) }, singleLine = true,
                    label = { Text("Name (Us, Family, Tuesday study)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !couple, onClick = { couple = false })
                    Text("Group (family, study group)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = couple, onClick = { couple = true })
                    Text("Couple (just the two of you)")
                }
                if (couple) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Share everything", Modifier.weight(1f))
                        Switch(checked = everything, onCheckedChange = { everything = it })
                    }
                    Text(
                        "Progress, highlights and memory verses. You can change each one later. Notes and prayers are only shared when you choose.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name, if (couple) CircleKind.COUPLE else CircleKind.GROUP, couple && everything) }, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
