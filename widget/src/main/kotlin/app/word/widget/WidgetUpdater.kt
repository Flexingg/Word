package app.word.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.word.core.data.AppearanceSettingsRepository
import app.word.core.data.HabitEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Refreshes all widgets; never throws (a failing widget must not crash the app). */
internal suspend fun updateAllWidgets(context: Context) {
    suspend fun safe(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    safe { VerseWidget().updateAll(context) }
    safe { StreakWidget().updateAll(context) }
    safe { ContinueWidget().updateAll(context) }
    safe { StudyShortcutsWidget().updateAll(context) }
}

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        updateAllWidgets(applicationContext)
        return Result.success()
    }
}

/** Keeps the widgets current: on habit or appearance changes, once at start, and every two hours. */
@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: HabitEngine,
    private val appearance: AppearanceSettingsRepository,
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
            launch {
                try {
                    engine.changes.collect { updateAllWidgets(context) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            launch {
                try {
                    appearance.settings.distinctUntilChanged().drop(1).collect { updateAllWidgets(context) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        const val UNIQUE_REFRESH = "widget-refresh"
    }
}
