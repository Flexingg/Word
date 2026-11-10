@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.settings

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.backup.RestoreMode
import app.word.core.data.cloud.AuthState
import app.word.core.data.cloud.BackupMeta
import app.word.core.data.cloud.SyncStatus
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors

/** Sign in, see how sync is doing, back up and restore, and delete the account. */
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AccountViewModel = hiltViewModel(),
) {
    val auth by viewModel.authState.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val syncEnabled by viewModel.syncEnabled.collectAsStateWithLifecycle()
    val autoBackup by viewModel.autoBackup.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // Google's account chooser is shown over the current Activity, so it needs the screen's own context.
    val context = LocalContext.current

    LaunchedEffect(viewModel) { viewModel.refresh() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Account & sync") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val a = auth) {
                AuthState.NotConfigured -> NotConfiguredCard()
                AuthState.SignedOut -> SignedOutCard(
                    working = busy == AccountBusy.SIGN_IN,
                    onSignIn = viewModel::signIn,
                    onSignUp = viewModel::signUp,
                    onForgot = viewModel::resetPassword,
                    onGoogle = { viewModel.signInWithGoogle(context) },
                )
                is AuthState.SignedIn -> {
                    AccountCard(a, onResend = viewModel::resendVerification, onRefresh = viewModel::refresh)
                    SyncCard(sync, syncEnabled, onToggle = viewModel::setSyncEnabled)
                    BackupCard(
                        meta = backup,
                        auto = autoBackup,
                        busy = busy,
                        onAuto = viewModel::setAutoBackup,
                        onBackup = viewModel::backupNow,
                        onRestore = viewModel::restore,
                    )
                    DangerCard(busy == AccountBusy.DELETE, onSignOut = viewModel::signOut, onDelete = viewModel::deleteAccount)
                }
            }
        }
    }
}

@Composable
private fun NotConfiguredCard() {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Sync is not set up in this build", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your notes are safe on this phone, and you can still export them or save a backup file from Settings. " +
                    "Live sync and cloud backup need a Firebase project; the steps are in docs/CLOUD_SETUP.md.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SignedOutCard(
    working: Boolean,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit,
    onForgot: (String) -> Unit,
    onGoogle: () -> Unit,
) {
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 sign in, 1 create account
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Keep your notes on every device", style = MaterialTheme.typography.titleMedium)
            Text(
                "An account keeps your notes in step across your phones and keeps a backup of everything in the cloud.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Sign in", "Create account").forEachIndexed { i, label ->
                    SegmentedButton(selected = mode == i, onClick = { mode = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                supportingText = if (mode == 1) ({ Text("At least 6 characters") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
            val ready = email.isNotBlank() && password.isNotEmpty() && !working
            Button(
                onClick = { if (mode == 0) onSignIn(email, password) else onSignUp(email, password) },
                enabled = ready,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (working) LoadingIndicator(Modifier.size(20.dp)) else Text(if (mode == 0) "Sign in" else "Create account")
            }
            if (mode == 0) TextButton(onClick = { onForgot(email) }, enabled = !working) { Text("Forgot password?") }
            OutlinedButton(onClick = onGoogle, enabled = !working, modifier = Modifier.fillMaxWidth()) { Text("Continue with Google") }
            Text(
                "Signing in uploads the notes on this phone to the account, and brings the account's notes here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountCard(a: AuthState.SignedIn, onResend: () -> Unit, onRefresh: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Signed in", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(a.email ?: "Your account", style = MaterialTheme.typography.titleMedium)
            if (!a.emailVerified) {
                Text(
                    "Your email is not confirmed yet. Open the link we sent you, then tap Check again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton(onClick = onResend) { Text("Resend email") }
                    TextButton(onClick = onRefresh) { Text("Check again") }
                }
            }
        }
    }
}

@Composable
private fun SyncCard(status: SyncStatus, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingSwitch("Sync notes", "Keep notes the same on every device you sign in on", enabled, onToggle)
            val problem = status.problem
            val syncedAt = status.lastSyncedAt
            val line = when {
                !enabled -> "Sync is off. Notes stay on this phone."
                problem != null -> problem
                !status.running -> "Starting…"
                status.pending > 0 -> "Sending ${status.pending} change${if (status.pending == 1) "" else "s"}…"
                syncedAt != null ->
                    "Up to date · " + DateUtils.getRelativeTimeSpanString(syncedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                else -> "Checking the cloud…"
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (enabled && status.problem == null) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = if (status.problem != null && enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status.problem != null && enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Sync runs while the app is open. Edits made offline are sent when you are back online.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BackupCard(
    meta: BackupMeta?,
    auto: Boolean,
    busy: AccountBusy?,
    onAuto: (Boolean) -> Unit,
    onBackup: () -> Unit,
    onRestore: (RestoreMode) -> Unit,
) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<RestoreMode?>(null) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cloud backup", style = MaterialTheme.typography.titleMedium)
            Text(
                "Everything about you in the app: notes, highlights, bookmarks, reading history, plans and settings. " +
                    "Use it to set up a new phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (meta == null) "No backup yet" else
                    "Last backup " + DateUtils.getRelativeTimeSpanString(meta.createdAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        .toString().replaceFirstChar { it.lowercase() } + " · " + Formatter.formatShortFileSize(context, meta.packedBytes.toLong()),
                style = MaterialTheme.typography.bodyMedium,
            )
            SettingSwitch("Back up automatically", "About once a day while you are signed in", auto, onAuto)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onBackup, enabled = busy == null) {
                    if (busy == AccountBusy.BACKUP) LoadingIndicator(Modifier.size(20.dp)) else Text("Back up now")
                }
                OutlinedButton(onClick = { choosing = true }, enabled = busy == null && meta != null) {
                    if (busy == AccountBusy.RESTORE) LoadingIndicator(Modifier.size(20.dp)) else Text("Restore…")
                }
            }
        }
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Restore from the cloud backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Merge keeps whichever copy of each note is newer and adds everything missing. It is the safe choice.")
                    Text("Replace makes this phone match the backup. Notes, highlights and history made since the backup are lost here.")
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false; confirm = RestoreMode.MERGE }) { Text("Merge") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { choosing = false; confirm = RestoreMode.REPLACE }) { Text("Replace") }
                    TextButton(onClick = { choosing = false }) { Text("Cancel") }
                }
            },
        )
    }
    confirm?.let { mode ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (mode == RestoreMode.REPLACE) "Replace everything on this phone?" else "Merge the backup into this phone?") },
            text = {
                Text(
                    if (mode == RestoreMode.REPLACE) "This cannot be undone. Anything not in the backup will be removed from this phone."
                    else "Nothing is removed. Newer notes on this phone are kept.",
                )
            },
            confirmButton = { TextButton(onClick = { confirm = null; onRestore(mode) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DangerCard(deleting: Boolean, onSignOut: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
        Text(
            "Signing out keeps all your notes on this phone and stops syncing.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        TextButton(onClick = { confirm = true }, enabled = !deleting, modifier = Modifier.fillMaxWidth()) {
            if (deleting) LoadingIndicator(Modifier.size(20.dp)) else Text("Delete account and cloud data", color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete your account?") },
            text = {
                Text(
                    "This removes your account, every note in the cloud and your cloud backup. Notes on this phone are not touched. " +
                        "This cannot be undone.",
                )
            },
            confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep it") } },
        )
    }
}
