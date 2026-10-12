package app.word.core.habit

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.word.core.model.ChapterRef
import app.word.core.model.habit.ReminderCopy
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Posts the gentle daily reminder (at most once a day, never when the goal is already met), then schedules the next. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private class Target(val label: String, val chapter: ChapterRef, val dayChapters: List<ChapterRef>)

    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, HabitEntryPoint::class.java)
        try {
            run(ep)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // a missed reminder is fine; the next one is scheduled below
        }
        try { ep.scheduler().scheduleAll() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return Result.success()
    }

    private suspend fun run(ep: HabitEntryPoint) {
        val settings = ep.habitSettings().current()
        if (!settings.remindersEnabled || !HabitNotifications.canPost(applicationContext)) return
        val now = System.currentTimeMillis()
        val targetMs = inputData.getLong(ReminderScheduler.KEY_TARGET_MS, now)
        if (!ReminderPlanner.shouldPostLate(now, targetMs)) return

        val stats = ep.habit().snapshot()
        val today = stats.today.toEpochDay()
        val sent = ep.habitSettings().lastReminderDay() == today
        if (!ReminderPlanner.shouldRemind(settings.remindersEnabled, stats.goalMet, sent)) return

        val target = chooseTarget(ep)
        val msg = ReminderCopy.message(stats.today, target?.label, stats.streak.current)
        val ctx = applicationContext
        HabitNotifications.ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, HabitNotifications.CHANNEL_DAILY)
            .setSmallIcon(R.drawable.ic_notification_habit)
            .setContentTitle(msg.title)
            .setContentText(msg.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg.body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(NotificationIntents.open(ctx, "word://today", REQ_OPEN))
        if (target != null) {
            val c = target.chapter
            b.addAction(0, "Read now", NotificationIntents.open(ctx, "word://reader/${c.book}/${c.chapter}", REQ_READ))
            val list = target.dayChapters.map { it.book * 1000 + it.chapter }.toIntArray()
            b.addAction(0, "Listen now", NotificationIntents.listen(ctx, REQ_LISTEN, c.book, c.chapter, list, HabitNotifications.ID_DAILY))
        }
        try {
            NotificationManagerCompat.from(ctx).notify(HabitNotifications.ID_DAILY, b.build())
        } catch (_: SecurityException) {
            return
        }
        ep.habitSettings().setLastReminderDay(today)
    }

    private suspend fun chooseTarget(ep: HabitEntryPoint): Target? {
        val bible = ep.bible()
        suspend fun label(c: ChapterRef): String = bible.book(c.book)?.name?.let { "$it ${c.chapter}" } ?: ""
        val reading = ep.plans().todayReadings.first().firstOrNull { !it.dayComplete }
        val next = reading?.nextUndone
        if (reading != null && next != null) {
            val l = label(next)
            if (l.isNotEmpty()) return Target(l, next, reading.chapters)
        }
        val cont = ep.continues().target.first()
        val c = ChapterRef(cont.book, cont.chapter)
        val l = label(c)
        return if (l.isNotEmpty()) Target(l, c, emptyList()) else null
    }

    private companion object {
        const val REQ_OPEN = 3001
        const val REQ_READ = 3002
        const val REQ_LISTEN = 3003
    }
}
