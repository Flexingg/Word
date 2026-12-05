package app.word.core.data.vault

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.word.core.data.UserRepository
import app.word.core.data.VaultSettingsRepository
import app.word.core.model.Labs
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@EntryPoint
@InstallIn(SingletonComponent::class)
interface VaultSyncEntryPoint {
    fun syncer(): VaultSyncer
}

/** Runs [VaultSyncer.sync]. Dependencies come from an entry point, so no Hilt-WorkManager glue is needed. */
class VaultSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val syncer = EntryPointAccessors.fromApplication(applicationContext, VaultSyncEntryPoint::class.java).syncer()
        syncer.sync(force = inputData.getBoolean(KEY_FORCE, false))
        return Result.success() // problems are recorded in the vault status, retrying would not fix them
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}

/**
 * Keeps the vault in sync: a debounced one-time run shortly after any note / highlight / bookmark change
 * (unique work, replaced by each new change so it fires [DEBOUNCE_SECONDS] after the last one), a daily periodic
 * run, a run when the app returns to the foreground (two-way sync only) and "Sync now". Does nothing until the user has picked a folder and switched sync on.
 */
@Singleton
class VaultSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val users: UserRepository,
    private val settings: VaultSettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val work get() = WorkManager.getInstance(context)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            settings.settings.map { it.enabled && it.configured }.distinctUntilChanged().collectLatest { active ->
                if (!active) {
                    work.cancelUniqueWork(UNIQUE_DEBOUNCED)
                    work.cancelUniqueWork(UNIQUE_PERIODIC)
                    return@collectLatest
                }
                work.enqueueUniquePeriodicWork(
                    UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<VaultSyncWorker>(1, TimeUnit.DAYS).build(),
                )
                requestSync(delaySeconds = 2)
                users.changes.collect { requestSync(DEBOUNCE_SECONDS) }
            }
        }
    }

    /** Schedules a sync in [delaySeconds]; a newer request replaces a pending one (debounce). */
    fun requestSync(delaySeconds: Long = DEBOUNCE_SECONDS, force: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<VaultSyncWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setInputData(Data.Builder().putBoolean(VaultSyncWorker.KEY_FORCE, force).build())
            .build()
        work.enqueueUniqueWork(UNIQUE_DEBOUNCED, ExistingWorkPolicy.REPLACE, req)
    }

    private var lastResumeRequest = 0L

    /**
     * The app came to the foreground: with two-way sync, look at the folder for edits made meanwhile. Throttled, since
     * every activity resume calls it, and it never replaces a sync that is already waiting for the debounce.
     */
    fun onAppResumed() {
        val now = System.currentTimeMillis()
        if (!Labs.enabled || now - lastResumeRequest < RESUME_THROTTLE_MS) return
        lastResumeRequest = now
        scope.launch {
            val s = settings.current()
            if (s.enabled && s.configured && s.twoWay) requestSync(delaySeconds = 2)
        }
    }

    /** "Sync now": rewrites everything, immediately. */
    fun syncNow() = requestSync(delaySeconds = 0, force = true)

    companion object {
        const val DEBOUNCE_SECONDS = 10L
        private const val RESUME_THROTTLE_MS = 60_000L
        const val UNIQUE_DEBOUNCED = "vault-sync"
        const val UNIQUE_PERIODIC = "vault-sync-daily"
    }
}
