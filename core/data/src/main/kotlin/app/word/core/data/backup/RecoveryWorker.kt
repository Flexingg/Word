package app.word.core.data.backup

import android.content.Context
import androidx.work.*
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecoveryEntryPoint {
    fun backup(): BackupService
}

/** Private recovery copies. Never written to the shared downloads folder or included in OS backups. */
class RecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val prefs = context.getSharedPreferences(KEY, 0)
        if (!prefs.getBoolean("enabled", false)) return@withContext Result.success()
        val dir = File(context.noBackupFilesDir, KEY)
        val temp = File(dir, "pending")
        try {
            dir.mkdirs()
            val backup = EntryPointAccessors.fromApplication(context, RecoveryEntryPoint::class.java).backup()
            val json = BackupCodec.encode(backup.buildBackup())
            temp.writeText(json)
            BackupCodec.decode(temp.readText())
            if (isStopped || !prefs.getBoolean("enabled", false)) return@withContext Result.success()
            check(temp.renameTo(File(dir, "${System.currentTimeMillis()}.json")))
            copies(context).drop(3).forEach { it.delete() }
            prefs.edit().putBoolean("failed", false).apply()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            prefs.edit().putBoolean("failed", true).apply()
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            temp.delete()
        }
    }

    companion object {
        const val KEY = "word_recovery"
        fun copies(context: Context) = File(context.noBackupFilesDir, KEY).listFiles().orEmpty()
            .filter { it.extension == "json" }.sortedByDescending { it.name }

        fun enable(context: Context, enabled: Boolean) {
            context.getSharedPreferences(KEY, 0).edit().putBoolean("enabled", enabled).apply()
            val work = WorkManager.getInstance(context)
            if (enabled) {
                val request = PeriodicWorkRequestBuilder<RecoveryWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
                    .build()
                work.enqueueUniquePeriodicWork(KEY, ExistingPeriodicWorkPolicy.KEEP, request)
            } else work.cancelUniqueWork(KEY)
        }
    }
}
