package app.word.core.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SyncEntryPoint {
    fun backend(): SyncBackend
}

/** Background push and catch-up: runs [SyncBackend.syncNow] when the network is back and every few hours. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val backend = EntryPointAccessors.fromApplication(applicationContext, SyncEntryPoint::class.java).backend()
        if (!backend.isAvailable) return Result.success()
        backend.syncNow()
        return if (backend.status.value.error != null) Result.retry() else Result.success()
    }
}

object SyncScheduler {
    private const val PERIODIC = "cloud-sync-periodic"
    private const val CATCH_UP = "cloud-sync-catch-up"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Every 4 hours while connected. */
    fun schedulePeriodic(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(4, TimeUnit.HOURS).setConstraints(online).build(),
        )
    }

    /** One run as soon as the device is online (used after a failed push, e.g. offline). */
    fun requestCatchUp(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            CATCH_UP, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build(),
        )
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(CATCH_UP)
    }
}
