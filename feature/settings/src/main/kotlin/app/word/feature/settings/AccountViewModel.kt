package app.word.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.backup.RestoreMode
import app.word.core.data.cloud.AuthProblem
import app.word.core.data.cloud.AuthResult
import app.word.core.data.cloud.AuthState
import app.word.core.data.cloud.BackupMeta
import app.word.core.data.cloud.BackupOutcome
import app.word.core.data.cloud.CloudAccountRepository
import app.word.core.data.cloud.CloudAuth
import app.word.core.data.cloud.CloudBackupRepository
import app.word.core.data.cloud.CloudSettingsRepository
import app.word.core.data.cloud.CloudSyncService
import app.word.core.data.cloud.GoogleSignIn
import app.word.core.data.cloud.GoogleSignInResult
import app.word.core.data.cloud.RestoreOutcome
import app.word.core.data.cloud.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the screen is waiting on, so its buttons can show progress and not be pressed twice. */
enum class AccountBusy { SIGN_IN, BACKUP, RESTORE, DELETE }

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val auth: CloudAuth,
    private val syncService: CloudSyncService,
    private val backups: CloudBackupRepository,
    private val account: CloudAccountRepository,
    private val settings: CloudSettingsRepository,
    private val google: GoogleSignIn,
) : ViewModel() {

    val authState: StateFlow<AuthState> =
        auth.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AuthState.SignedOut)

    val sync: StateFlow<SyncStatus> = syncService.status

    val syncEnabled: StateFlow<Boolean> =
        settings.syncEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val autoBackup: StateFlow<Boolean> =
        settings.autoBackup.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val _backup = MutableStateFlow<BackupMeta?>(null)

    /** The stored backup's details, or null when there is none (or it has not been read yet). */
    val backup: StateFlow<BackupMeta?> = _backup.asStateFlow()

    private val _busy = MutableStateFlow<AccountBusy?>(null)
    val busy: StateFlow<AccountBusy?> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        // Read the backup's details whenever somebody signs in.
        viewModelScope.launch {
            authState.map { (it as? AuthState.SignedIn)?.uid }.distinctUntilChanged().collect { uid ->
                _backup.value = if (uid == null) null else backups.latest()
            }
        }
    }

    /** Called when the screen opens: picks up an email confirmed in the meantime. */
    fun refresh() {
        viewModelScope.launch { auth.refresh() }
    }

    fun signIn(email: String, password: String) = run(AccountBusy.SIGN_IN) { handle(auth.signIn(email, password)) }

    fun signUp(email: String, password: String) = run(AccountBusy.SIGN_IN) {
        if (handle(auth.signUp(email, password))) say("Account created. We sent you an email to confirm your address.")
    }

    fun resetPassword(email: String) {
        if (email.isBlank()) {
            viewModelScope.launch { say("Type your email first, then tap Forgot password.") }
            return
        }
        run(AccountBusy.SIGN_IN) {
            if (handle(auth.sendPasswordReset(email))) say("If there is an account for that email, a reset link is on its way.")
        }
    }

    fun resendVerification() {
        viewModelScope.launch { if (handle(auth.sendVerificationEmail())) say("Confirmation email sent.") }
    }

    /** Shows Google's account chooser ([context] must be an Activity) and signs in with the account picked. */
    fun signInWithGoogle(context: Context) = run(AccountBusy.SIGN_IN) {
        when (val r = google.requestIdToken(context)) {
            is GoogleSignInResult.Token -> handle(auth.signInWithGoogle(r.idToken))
            GoogleSignInResult.Cancelled -> Unit
            GoogleSignInResult.NotSetUp -> say(
                "Google sign-in is not set up yet. Add this app's SHA-1 in Firebase, then add the new google-services.json " +
                    "(see docs/CLOUD_SETUP.md).",
            )
            is GoogleSignInResult.Failed -> say("Google sign-in failed: ${r.message}")
        }
    }

    fun signOut() {
        auth.signOut()
        viewModelScope.launch { google.clear() }
    }

    fun setSyncEnabled(on: Boolean) {
        viewModelScope.launch { settings.setSyncEnabled(on) }
    }

    fun setAutoBackup(on: Boolean) {
        viewModelScope.launch { settings.setAutoBackup(on) }
    }

    fun backupNow() = run(AccountBusy.BACKUP) {
        when (val r = backups.backupNow()) {
            is BackupOutcome.Done -> { _backup.value = r.meta; say("Backed up") }
            BackupOutcome.NotSignedIn -> say("Sign in to back up")
            is BackupOutcome.Failed -> say("Backup failed: ${r.message}")
        }
    }

    fun restore(mode: RestoreMode) = run(AccountBusy.RESTORE) {
        when (val r = backups.restore(mode)) {
            is RestoreOutcome.Done -> say(r.summary)
            RestoreOutcome.NoBackup -> say("There is no backup in the cloud yet")
            RestoreOutcome.NotSignedIn -> say("Sign in to restore")
            is RestoreOutcome.Failed -> say("Restore failed: ${r.message}")
        }
    }

    fun deleteAccount() = run(AccountBusy.DELETE) {
        val r = account.deleteAccountAndCloudData()
        if (r is AuthResult.Failed) say(messageFor(r.problem)) else say("Your account and cloud data were deleted")
    }

    // ----- helpers ---------------------------------------------------------------------------------------------------

    private fun run(kind: AccountBusy, block: suspend () -> Unit) {
        if (_busy.value != null) return
        viewModelScope.launch {
            _busy.value = kind
            try { block() } finally { _busy.update { null } }
        }
    }

    /** Says what went wrong if [result] failed. True when it succeeded. */
    private suspend fun handle(result: AuthResult): Boolean = when (result) {
        AuthResult.Ok -> true
        is AuthResult.Failed -> { say(messageFor(result.problem)); false }
    }

    private suspend fun say(text: String) = _messages.send(text)

    companion object {
        fun messageFor(problem: AuthProblem): String = when (problem) {
            AuthProblem.WRONG_CREDENTIALS -> "That email and password do not match."
            AuthProblem.INVALID_EMAIL -> "That does not look like an email address."
            AuthProblem.WEAK_PASSWORD -> "Choose a longer password (at least 6 characters)."
            AuthProblem.EMAIL_IN_USE -> "There is already an account with that email. Try signing in."
            AuthProblem.USE_OTHER_SIGN_IN -> "That email already has an account that signs in another way. Use your password, or Google, as you did before."
            AuthProblem.NO_ACCOUNT -> "There is no account with that email."
            AuthProblem.NETWORK -> "No connection. Check your internet and try again."
            AuthProblem.TOO_MANY_ATTEMPTS -> "Too many attempts. Wait a few minutes and try again."
            AuthProblem.NEEDS_RECENT_SIGN_IN -> "For safety, sign out, sign in again, then repeat this."
            AuthProblem.NOT_CONFIGURED -> "Sign-in is not switched on in the Firebase project yet."
            AuthProblem.OTHER -> "Something went wrong. Please try again."
        }
    }
}
