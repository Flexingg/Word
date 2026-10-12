package app.word.core.habit

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.word.core.model.habit.ReminderCopy
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException

/** Posts a short look back at the week on Sunday evening, then schedules the next one. */
class WeeklySummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, HabitEntryPoint::class.java)
        try {
            run(ep)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        try { ep.scheduler().scheduleAll() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return Result.success()
    }

    private suspend fun run(ep: HabitEntryPoint) {
        val settings = ep.habitSettings().current()
        if (!settings.weeklySummary || !HabitNotifications.canPost(applicationContext)) return
        val now = System.currentTimeMillis()
        val targetMs = inputData.getLong(ReminderScheduler.KEY_TARGET_MS, now)
        if (!ReminderPlanner.shouldPostLate(now, targetMs, 6 * 3_600_000L)) return

        val stats = ep.habit().snapshot()
        val today = stats.today.toEpochDay()
        if (today - ep.habitSettings().lastWeeklyDay() < 6) return

        val summary = stats.weekly
        val topName = summary.topBook?.let { ep.bible().book(it)?.name }
        val msg = ReminderCopy.weekly(summary, topName) ?: return

        val ctx = applicationContext
        HabitNotifications.ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, HabitNotifications.CHANNEL_WEEKLY)
            .setSmallIcon(R.drawable.ic_notification_habit)
            .setContentTitle(msg.title)
            .setContentText(msg.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg.body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(NotificationIntents.open(ctx, "word://progress", 3004))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(HabitNotifications.ID_WEEKLY, n)
        } catch (_: SecurityException) {
            return
        }
        ep.habitSettings().setLastWeeklyDay(today)
    }
}
