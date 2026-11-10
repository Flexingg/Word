package app.word.core.data.cloud

import app.word.core.data.HabitClock
import app.word.core.data.backup.BackupCodec
import app.word.core.data.backup.BackupService
import app.word.core.data.backup.RestoreMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BackupOutcome {
    data class Done(val meta: BackupMeta) : BackupOutcome
    data object NotSignedIn : BackupOutcome
    data class Failed(val message: String) : BackupOutcome
}

sealed interface RestoreOutcome {
    data class Done(val summary: String) : RestoreOutcome
    data object NoBackup : RestoreOutcome
    data object NotSignedIn : RestoreOutcome
    data class Failed(val message: String) : RestoreOutcome
}

/** When an automatic backup is due: once the last one is six hours old, so recent reading is rarely lost. */
object BackupSchedule {
    const val INTERVAL_MS = 6L * 60 * 60 * 1000

    fun isDue(enabled: Boolean, lastBackupAt: Long, now: Long): Boolean = enabled && now - lastBackupAt >= INTERVAL_MS
}

/**
 * The account's cloud backup: everything the app keeps for the user (notes, highlights, bookmarks, progress, plans,
 * settings), in one snapshot that replaces the last one. This is the safety net behind live note sync, and what brings
 * back the things sync does not carry, such as reading history, onto a new phone.
 */
@Singleton
class CloudBackupRepository @Inject constructor(
    private val auth: CloudAuth,
    private val store: CloudBackupStore,
    private val backups: BackupService,
    private val settings: CloudSettingsRepository,
    private val clock: HabitClock,
) {
    private suspend fun uid(): String? = (auth.state.first() as? AuthState.SignedIn)?.uid

    suspend fun backupNow(): BackupOutcome {
        val uid = uid() ?: return BackupOutcome.NotSignedIn
        return try {
            val file = backups.buildBackup()
            val packed = BackupPacker.pack(BackupCodec.encode(file))
            val meta = BackupMeta(clock.nowMs(), file.appVersion, packed.rawBytes, packed.packedBytes, packed.chunks.size)
            store.upload(uid, meta, packed.chunks)
            settings.setLastBackupAt(meta.createdAt)
            BackupOutcome.Done(meta)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupOutcome.Failed(e.message ?: "The backup did not upload")
        }
    }

    /** The stored backup's details, or null if there is none or the cloud cannot be reached. */
    suspend fun latest(): BackupMeta? {
        val uid = uid() ?: return null
        return try { store.meta(uid) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }

    /**
     * Brings the stored backup back. With [RestoreMode.MERGE] the newer copy of each note stays; [RestoreMode.REPLACE]
     * makes this device match the backup. Restored notes count as just edited, so note sync keeps them.
     */
    suspend fun restore(mode: RestoreMode): RestoreOutcome {
        val uid = uid() ?: return RestoreOutcome.NotSignedIn
        return try {
            val chunks = store.download(uid) ?: return RestoreOutcome.NoBackup
            val json = BackupPacker.unpack(chunks) ?: return RestoreOutcome.Failed("The backup in the cloud is damaged")
            val file = BackupCodec.decode(json)
            RestoreOutcome.Done(backups.restoreFile(file, mode, bumpNotes = true).summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RestoreOutcome.Failed(e.message ?: "The backup could not be restored")
        }
    }

    /** Backs up if the user wants that and the last backup is a day old. True when one was made. */
    suspend fun autoBackupIfDue(): Boolean {
        if (!BackupSchedule.isDue(settings.autoBackup.first(), settings.lastBackup(), clock.nowMs())) return false
        return backupNow() is BackupOutcome.Done
    }
}
