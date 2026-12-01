package app.word.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.word.core.data.ContinueRepository
import app.word.core.data.HabitEngine
import app.word.core.data.launcher.launcherDataChanged
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Refreshes all three widgets, and launchers showing Word's summary; never throws (a failing widget must not crash the app). */
internal suspend fun updateAllWidgets(context: Context) {
    launcherDataChanged(context)
    suspend fun safe(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    safe { VerseWidget().updateAll(context) }
    safe { StreakWidget().updateAll(context) }
    safe { ContinueWidget().updateAll(context) }
}

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        updateAllWidgets(applicationContext)
        return Result.success()
    }
}

/** Keeps the widgets current: on habit changes, once at start, and every two hours (date-dependent content). */
@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: HabitEngine,
    private val continues: ContinueRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        try {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_REFRESH, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WidgetRefreshWorker>(2, TimeUnit.HOURS).build(),
            )
        } catch (_: Exception) {
        }
        scope.launch {
            updateAllWidgets(context)
            try {
                engine.changes.collect { updateAllWidgets(context) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        // Where to continue changes as the reader scrolls or audio plays; only launchers show it live.
        scope.launch {
            try {
                continues.target.map { Triple(it.mode, it.book, it.chapter) }.distinctUntilChanged().drop(1)
                    .collect { launcherDataChanged(context) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val UNIQUE_REFRESH = "widget-refresh"
    }
}
