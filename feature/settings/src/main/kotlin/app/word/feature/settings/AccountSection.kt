@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.TextButton
import app.word.core.sync.AccountManager
import app.word.core.sync.SignInResult
import app.word.core.sync.SyncBackend
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val accounts: AccountManager,
    private val sync: SyncBackend,
    private val circles: app.word.core.circles.CirclesRepository,
) : ViewModel() {
    val available = accounts.isAvailable
    val account = accounts.account
    val status = sync.status
    val deleteUrl = accounts.deleteAccountUrl

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun signIn(activityContext: Context) {
        viewModelScope.launch {
            _busy.value = true; _error.value = null
            when (val r = accounts.signInWithGoogle(activityContext)) {
                is SignInResult.Failed -> _error.value = r.message
                else -> Unit
            }
            _busy.value = false
        }
    }

    /**
     * Delete account, step one: leave every circle (promoting an heir, clearing own marks, deleting a circle when the
     * user is its last member), exactly as the web delete-account page does. [onDone] then opens that page, which
     * deletes the cloud data and the account.
     */
    fun deleteAccount(onDone: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true; _error.value = null
            circles.leaveAllCircles()
                .onSuccess { onDone() }
                .onFailure { _error.value = "Couldn't leave your circles: ${it.message ?: "try again when you're online"}" }
            _busy.value = false
        }
    }

    fun signOut() { viewModelScope.launch { accounts.signOut() } }
    fun syncNow() { viewModelScope.launch { sync.syncNow() } }
}

private val WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/**
 * Settings > Account. The play build shows sign in with Google (or the signed-in account, sync status, Sync now,
 * sign out and Delete account); the foss build shows a single line, because it ships no cloud code at all.
 */
@Composable
internal fun AccountSection(viewModel: AccountViewModel = hiltViewModel()) {
    val context = LocalContext.current
    FluidSectionHeader("Account")
    FluidGroup {
        if (!viewModel.available) {
            Text(
                "Cloud sync is available in the Google Play version",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@FluidGroup
        }
        val account by viewModel.account.collectAsStateWithLifecycle()
        val status by viewModel.status.collectAsStateWithLifecycle()
        val busy by viewModel.busy.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()
        val acc = account
        if (acc == null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sync your notes everywhere", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Sign in with Google to keep your notes, highlights, bookmarks, plans, prayers and reading history in sync " +
                        "with word.cor925.com and your other devices. Everything stays on this phone either way, and signing out never removes it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { viewModel.signIn(context) }, enabled = !busy) { Text(if (busy) "Signing in…" else "Sign in with Google") }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        } else {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(acc.photoUrl, acc.displayName ?: acc.email ?: "?")
                Column {
                    Text(acc.displayName ?: "Signed in", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    acc.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            FluidGroupDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when {
                        status.syncing -> "Syncing…"
                        status.error != null && status.lastSyncedAt == null -> "Not synced yet · ${status.error}"
                        status.lastSyncedAt != null -> "Last synced " + WHEN.format(Instant.ofEpochMilli(status.lastSyncedAt!!).atZone(ZoneId.systemDefault())) +
                            (if (status.pending > 0) " · ${status.pending} waiting to upload" else "") +
                            (if (status.error != null) " · will retry when online" else "")
                        else -> "Waiting for the first sync"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                var details by remember { mutableStateOf(false) }
                TextButton(onClick = { details = !details }) { Text(if (details) "Hide sync details" else "Sync health") }
                if (details) {
                    Text("Waiting to upload · ${status.pending}")
                    Text("Last successful sync · " + (status.lastSyncedAt?.let { WHEN.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "Never"))
                    Text(status.error ?: if (status.syncing) "Sync in progress" else "No reported errors")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = viewModel::syncNow, enabled = !status.syncing) { Text("Sync now") }
                    TextButton(onClick = viewModel::signOut) { Text("Sign out") }
                }
                var confirmDelete by remember { mutableStateOf(false) }
                TextButton(onClick = { confirmDelete = true }, enabled = !busy) { Text(if (busy) "Leaving circles…" else "Delete account…") }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (confirmDelete) {
                    app.word.core.designsystem.fluid.AlertDialog(
                        onDismissRequest = { confirmDelete = false },
                        title = { Text("Delete your account?") },
                        text = { Text("First you leave all your circles (a circle you are the last member of is deleted). Then cor925.com opens to delete your cloud data and the account itself. Everything on this phone stays.") },
                        confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.deleteAccount { openUrl(context, viewModel.deleteUrl) } }) { Text("Continue") } },
                        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                    )
                }
                Text(
                    "Deleting your account leaves your circles here, then finishes on cor925.com. Signing out keeps everything on this phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Avatar(url: String?, name: String) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url == null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }
    val shape = CircleShape
    Box(
        Modifier.size(48.dp).clip(shape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), contentDescription = "Profile photo", Modifier.size(48.dp))
        else Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
