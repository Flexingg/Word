package app.word.core.habit

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.word.core.data.HabitRepository
import app.word.core.data.HabitSettings
import app.word.core.data.HabitSettingsRepository
import app.word.core.data.ReminderTimeMode
import app.word.core.model.habit.LearnedTime
import app.word.core.model.habit.ReminderTimeLearner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** When the next daily reminder will fire. [learned] is true when the time comes from the last two weeks of use. */
data class ReminderSchedule(val time: LocalTime, val auto: Boolean, val learned: Boolean, val triggerAtMs: Long)

/**
 * Keeps the daily reminder and weekly summary scheduled as unique one-time WorkManager work. Each worker
 * reschedules the next occurrence when it finishes, so exact-time maths always happens in the current time zone.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: HabitSettingsRepository,
    private val habit: HabitRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val work get() = WorkManager.getInstance(context)

    private data class Key(val enabled: Boolean, val mode: ReminderTimeMode, val fixed: LocalTime, val weekly: Boolean)

    /** Idempotent. Call once from the Application. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        HabitNotifications.ensureChannels(context)
        scope.launch {
            settings.settings
                .map { Key(it.remindersEnabled, it.reminderMode, it.fixedReminder, it.weeklySummary) }
                .distinctUntilChanged()
                .collect { safely { scheduleAll() } }
        }
    }

    /** Re-reads the settings and schedules again (fire and forget). */
    fun reschedule() {
        scope.launch { safely { scheduleAll() } }
    }

    /** The reminder time and trigger moment as currently configured; null when reminders are off. */
    suspend fun nextReminderTime(): ReminderSchedule? {
        val s = settings.current()
        if (!s.remindersEnabled) return null
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val t = reminderTime(s, zone, now)
        return ReminderSchedule(t.time, s.reminderMode == ReminderTimeMode.AUTO, t.learned, ReminderPlanner.nextTriggerMs(now, zone, t.time))
    }

    /** Called by the workers as their last step, and by [start]. */
    suspend fun scheduleAll() {
        val s = settings.current()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (s.remindersEnabled) {
            val at = ReminderPlanner.nextTriggerMs(now, zone, reminderTime(s, zone, now).time)
            enqueue<ReminderWorker>(UNIQUE_DAILY, at, now)
        } else {
            work.cancelUniqueWork(UNIQUE_DAILY)
        }
        if (s.weeklySummary) {
            enqueue<WeeklySummaryWorker>(UNIQUE_WEEKLY, ReminderPlanner.nextSunday(now, zone), now)
        } else {
            work.cancelUniqueWork(UNIQUE_WEEKLY)
        }
    }

    private suspend fun reminderTime(s: HabitSettings, zone: ZoneId, now: Long): LearnedTime =
        if (s.reminderMode == ReminderTimeMode.FIXED) LearnedTime(s.fixedReminder, false)
        else ReminderTimeLearner.learn(habit.recentSessionStarts(), zone, now)

    private inline fun <reified W : androidx.work.ListenableWorker> enqueue(name: String, atMs: Long, now: Long) {
        val req = OneTimeWorkRequestBuilder<W>()
            .setInitialDelay((atMs - now).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putLong(KEY_TARGET_MS, atMs).build())
            .build()
        work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    companion object {
        const val UNIQUE_DAILY = "daily-reminder"
        const val UNIQUE_WEEKLY = "weekly-summary"
        const val KEY_TARGET_MS = "target_ms"
    }
}
