package app.word.core.habit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.word.core.data.BibleRepository
import app.word.core.data.PrayerRepository
import app.word.core.data.toModel
import app.word.core.database.user.PrayerDao
import app.word.core.database.user.PrayerEntity
import app.word.core.database.user.ReminderRow
import app.word.core.markdown.RefText
import app.word.core.model.prayer.PrayerSchedule
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps one unique WorkManager job per enabled reminder of a prayer that is still being prayed for. The jobs are
 * reconciled whenever the reminders or the prayers' status change; each job posts its notification and then queues
 * the next occurrence itself (a one-time reminder switches itself off instead).
 */
@Singleton
class PrayerReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: PrayerDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private val work get() = WorkManager.getInstance(context)

    /** Idempotent. Call once from the Application. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        ensureChannel(context)
        scope.launch {
            dao.observeReminderRows().distinctUntilChanged().collect { rows -> safely { reconcile(rows) } }
        }
    }

    private suspend fun reconcile(rows: List<ReminderRow>) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val wanted = rows.filter { it.reminder.enabled && it.status == PrayerEntity.STATUS_ACTIVE }
            .mapNotNull { row -> PrayerSchedule.next(row.reminder.toModel().rule, now, zone)?.let { row.reminder.id to it } }
            .toMap()
        val scheduled = withContext(Dispatchers.IO) { work.getWorkInfosByTag(TAG).get() }
            .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
            .mapNotNull { info ->
                val id = info.tags.firstNotNullOfOrNull { it.removePrefix(ID_TAG).takeIf { s -> s != it }?.toLongOrNull() }
                val at = info.tags.firstNotNullOfOrNull { it.removePrefix(AT_TAG).takeIf { s -> s != it }?.toLongOrNull() }
                id?.let { it to at }
            }.toMap()
        for (id in scheduled.keys - wanted.keys) work.cancelUniqueWork(uniqueName(id))
        for ((id, at) in wanted) if (scheduled[id] != at) enqueue(id, at, now, ExistingWorkPolicy.REPLACE)
    }

    /** Queues the occurrence after this one; called by the worker as its last step. */
    internal suspend fun scheduleNext(reminderId: Long) {
        val r = dao.reminder(reminderId) ?: return
        val now = System.currentTimeMillis()
        val at = PrayerSchedule.next(r.toModel().rule, now + 1_000, ZoneId.systemDefault()) ?: return
        // Appended, so the job that is still finishing is not cancelled under itself.
        enqueue(reminderId, at, now, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun enqueue(id: Long, atMs: Long, now: Long, policy: ExistingWorkPolicy) {
        val req = OneTimeWorkRequestBuilder<PrayerReminderWorker>()
            .setInitialDelay((atMs - now).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putLong(KEY_REMINDER, id).putLong(KEY_TARGET_MS, atMs).build())
            .addTag(TAG).addTag("$ID_TAG$id").addTag("$AT_TAG$atMs")
            .build()
        work.enqueueUniqueWork(uniqueName(id), policy, req)
    }

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    companion object {
        const val CHANNEL = "prayer_reminders"
        internal const val KEY_REMINDER = "reminder_id"
        internal const val KEY_TARGET_MS = "target_ms"
        private const val TAG = "prayer-reminder"
        private const val ID_TAG = "prayer-reminder-id:"
        private const val AT_TAG = "prayer-reminder-at:"

        private fun uniqueName(id: Long) = "prayer-reminder-$id"

        /** Notification id for a reminder, so a reminder that fires again replaces its own notification. */
        internal fun notificationId(reminderId: Long): Int = 40_000 + (reminderId % 100_000).toInt()

        fun ensureChannel(context: Context) {
            try {
                context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Prayer reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Reminders you set on your prayers"
                    },
                )
            } catch (_: Exception) {
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PrayerEntryPoint {
    fun prayerDao(): PrayerDao
    fun prayers(): PrayerRepository
    fun bible(): BibleRepository
    fun prayerScheduler(): PrayerReminderScheduler
}

/** Posts one prayer reminder, then queues the next occurrence (or switches a one-time reminder off). */
class PrayerReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, PrayerEntryPoint::class.java)
        val id = inputData.getLong(PrayerReminderScheduler.KEY_REMINDER, -1L)
        val reminder = ep.prayerDao().reminder(id) ?: return Result.success()
        try {
            post(ep, reminder.prayerId, id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // a missed reminder is fine; the next one is still queued below
        }
        try {
            if (reminder.days == 0) ep.prayerDao().setReminderEnabled(id, false)
            else ep.prayerScheduler().scheduleNext(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        return Result.success()
    }

    private suspend fun post(ep: PrayerEntryPoint, prayerId: String, reminderId: Long) {
        val ctx = applicationContext
        val now = System.currentTimeMillis()
        val target = inputData.getLong(PrayerReminderScheduler.KEY_TARGET_MS, now)
        if (!ReminderPlanner.shouldPostLate(now, target) || !HabitNotifications.canPost(ctx)) return
        val prayer = ep.prayers().prayer(prayerId) ?: return
        val reminder = prayer.reminders.firstOrNull { it.id == reminderId } ?: return
        if (prayer.answered || !reminder.enabled) return

        val who = when {
            prayer.personId != null -> ep.prayers().person(prayer.personId!!)?.name
            prayer.groupId != null -> ep.prayers().groups.first().firstOrNull { it.id == prayer.groupId }?.name
            else -> null
        }
        val title = if (who != null) "Pray for $who" else "Time to pray"
        val books = ep.bible().books().associate { it.id to it.name }
        val passages = prayer.passages.joinToString(" · ") { p -> RefText.label(p.start, p.end) { books[it] ?: "?" } }
        val body = buildString {
            append(prayer.title)
            if (prayer.details.isNotBlank()) append("\n").append(prayer.details)
            if (passages.isNotEmpty()) append("\n").append(passages)
        }
        PrayerReminderScheduler.ensureChannel(ctx)
        val notificationId = PrayerReminderScheduler.notificationId(reminderId)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val prayed = PendingIntent.getBroadcast(
            ctx, notificationId,
            Intent(ctx, PrayerActionReceiver::class.java)
                .setAction(PrayerActionReceiver.ACTION_PRAYED)
                .putExtra(PrayerActionReceiver.EXTRA_PRAYER, prayer.id)
                .putExtra(PrayerActionReceiver.EXTRA_NOTIFICATION, notificationId),
            flags,
        )
        val n = NotificationCompat.Builder(ctx, PrayerReminderScheduler.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_habit)
            .setContentTitle(title)
            .setContentText(prayer.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(NotificationIntents.open(ctx, "word://prayer/${prayer.id}", notificationId))
            .addAction(0, "Prayed", prayed)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(notificationId, n)
        } catch (_: SecurityException) {
        }
    }
}

/** "Prayed" on a reminder notification: counts the prayer as prayed and clears the notification. */
class PrayerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PRAYED) return
        val app = context.applicationContext
        val id = intent.getStringExtra(EXTRA_PRAYER) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION, 0)
        try { NotificationManagerCompat.from(app).cancel(notificationId) } catch (_: Exception) { }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                EntryPointAccessors.fromApplication(app, PrayerEntryPoint::class.java).prayers().markPrayed(id)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PRAYED = "app.word.core.habit.PRAYED"
        const val EXTRA_PRAYER = "prayer_id"
        const val EXTRA_NOTIFICATION = "notification_id"
    }
}
