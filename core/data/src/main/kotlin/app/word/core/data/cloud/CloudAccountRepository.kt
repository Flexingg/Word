package app.word.core.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Account operations that touch more than one piece of the cloud. */
@Singleton
class CloudAccountRepository @Inject constructor(
    private val auth: CloudAuth,
    private val remote: RemoteNotesFactory,
    private val backups: CloudBackupStore,
    private val settings: CloudSettingsRepository,
    private val sync: CloudSyncService,
) {
    /**
     * Deletes everything the cloud holds for the user (every synced note and the backup), then the account itself. Notes
     * on this phone are not touched. Sync is paused first, or it would put the notes straight back as they are removed.
     * If the sign-in is too old to delete the account, the cloud data is already gone and [AuthProblem.NEEDS_RECENT_SIGN_IN]
     * is returned: signing in again and repeating this finishes the job.
     */
    suspend fun deleteAccountAndCloudData(): AuthResult {
        val uid = (auth.state.first() as? AuthState.SignedIn)?.uid ?: return AuthResult.Failed(AuthProblem.OTHER)
        val syncWasOn = settings.syncEnabled.first()
        settings.setSyncEnabled(false)
        try {
            // Pausing is asynchronous; wait (briefly) until the engine has actually stopped.
            withTimeoutOrNull(STOP_WAIT_MS) { sync.status.first { !it.running } }
            remote.create(uid).deleteAll()
            backups.deleteAll(uid)
            return auth.deleteAccount()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return AuthResult.Failed(AuthProblem.NETWORK)
        } finally {
            settings.setSyncEnabled(syncWasOn)
        }
    }

    private companion object {
        const val STOP_WAIT_MS = 5_000L
    }
}
