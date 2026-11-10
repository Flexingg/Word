package app.word.core.data.cloud

import app.word.core.data.UserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** This device's notes, as the sync engine sees them. */
class UserLocalNotes(private val users: UserRepository) : LocalNotes {
    override val all: Flow<List<SyncNote>> = users.notesForSync
    override suspend fun applyRemote(note: SyncNote): Boolean = users.applyRemoteNote(note)
}

/**
 * Starts note sync when the user is signed in (and has not turned it off) and stops it when they sign out. Started
 * once from the Application; nothing happens for a build without a Firebase project or for a user who never signs in.
 */
@Singleton
class CloudSyncService @Inject constructor(
    private val auth: CloudAuth,
    private val remote: RemoteNotesFactory,
    private val users: UserRepository,
    private val settings: CloudSettingsRepository,
    private val backups: CloudBackupRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch {
            // The uid, or null when there is nobody to sync for. A new sign-in (or another account) restarts the engine.
            combine(auth.state, settings.syncEnabled) { state, enabled -> (state as? AuthState.SignedIn)?.takeIf { enabled }?.uid }
                .distinctUntilChanged()
                .collectLatest { uid ->
                    if (uid == null) { _status.value = SyncStatus(); return@collectLatest }
                    syncFor(uid)
                }
        }
    }

    /** Runs the engine for [uid], starting it afresh after a failure, until the user signs out or the scope is cancelled. */
    private suspend fun syncFor(uid: String) = coroutineScope {
        launch {
            // Checked on sign-in and then every half hour, so a long reading session is backed up while the app stays open.
            while (true) {
                runCatching { backups.autoBackupIfDue() }
                delay(BACKUP_CHECK_MS)
            }
        }
        while (true) {
            try {
                val engine = NoteSyncEngine(UserLocalNotes(users), remote.create(uid))
                coroutineScope {
                    launch { engine.status.collect { _status.value = it } }
                    engine.run()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = SyncStatus(problem = "Sync stopped: ${e.message ?: "unknown problem"}. Trying again.")
                delay(RESTART_MS)
            }
        }
    }

    private companion object {
        const val RESTART_MS = 30_000L
        const val BACKUP_CHECK_MS = 30L * 60 * 1000
    }
}
