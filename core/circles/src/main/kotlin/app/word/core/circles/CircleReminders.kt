package app.word.core.circles

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.word.core.model.prayer.PrayerSchedule
import app.word.core.model.prayer.ReminderRule
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.File
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** "Pray for the {circle} list at 9pm": a repeating reminder (P5) for one circle's prayer list. Stored on this device. */
data class CircleReminder(val id: Long, val cid: String, val circleName: String, val minuteOfDay: Int, val days: Int, val enabled: Boolean = true) {
    val rule: ReminderRule get() = ReminderRule(minuteOfDay, days)

    /** "Every day at 9:00 PM", "Weekdays at 7:30 AM", "Mon, Wed at 6:00 PM". */
    fun label(): String {
        val h = minuteOfDay / 60; val m = minuteOfDay % 60
        val time = "${if (h % 12 == 0) 12 else h % 12}:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val day = when (days) {
            ReminderRule.EVERY_DAY -> "Every day"
            ReminderRule.WEEKDAYS -> "Weekdays"
            ReminderRule.WEEKENDS -> "Weekends"
            else -> names.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
        }
        return "$day at $time"
    }
}

/** The reminders as one small JSON file (`filesDir/circle-reminders.json`), written atomically. */
@Singleton
class CircleReminderStore(private val file: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(File(context.filesDir, "circle-reminders.json"))

    @Synchronized fun all(): List<CircleReminder> = runCatching {
        if (!file.exists()) return emptyList()
        Json.parseToJsonElement(file.readText()).jsonArray.map { e ->
            val o = e.jsonObject
            CircleReminder(o.getValue("id").jsonPrimitive.long, o.getValue("cid").jsonPrimitive.content, o.getValue("name").jsonPrimitive.content,
                o.getValue("minute").jsonPrimitive.int, o.getValue("days").jsonPrimitive.int, o.getValue("enabled").jsonPrimitive.boolean)
        }
    }.getOrDefault(emptyList())

    @Synchronized fun get(id: Long): CircleReminder? = all().firstOrNull { it.id == id }
    fun forCircle(cid: String): List<CircleReminder> = all().filter { it.cid == cid }

    @Synchronized fun save(r: CircleReminder) = write(all().filter { it.id != r.id } + r)
    @Synchronized fun delete(id: Long) = write(all().filter { it.id != id })

    private fun write(list: List<CircleReminder>) {
        file.parentFile?.mkdirs()
        val json: JsonArray = buildJsonArray {
            list.forEach { r ->
                add(buildJsonObject { put("id", r.id); put("cid", r.cid); put("name", r.circleName); put("minute", r.minuteOfDay); put("days", r.days); put("enabled", r.enabled) })
            }
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}

/** Schedules one unique one-time WorkManager job per enabled reminder; each job posts and queues the next occurrence. */
@Singleton
class CircleReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: CircleReminderStore,
    private val repo: CirclesRepository,
) {
    private val work get() = WorkManager.getInstance(context)

    /** App start: queue every enabled reminder that has no job yet. No-op in the foss build. */
    fun start() {
        if (!repo.available) return
        ensureChannel(context)
        store.all().filter { it.enabled }.forEach { schedule(it, ExistingWorkPolicy.KEEP) }
    }

    fun add(cid: String, circleName: String, minuteOfDay: Int, days: Int): CircleReminder {
        val r = CircleReminder(System.currentTimeMillis(), cid, circleName, minuteOfDay, days)
        store.save(r); schedule(r, ExistingWorkPolicy.REPLACE); return r
    }

    fun setEnabled(r: CircleReminder, on: Boolean) {
        store.save(r.copy(enabled = on))
        if (on) schedule(r, ExistingWorkPolicy.REPLACE) else work.cancelUniqueWork(name(r.id))
    }

    fun remove(r: CircleReminder) { store.delete(r.id); work.cancelUniqueWork(name(r.id)) }

    internal fun scheduleNext(r: CircleReminder) = schedule(r, ExistingWorkPolicy.APPEND_OR_REPLACE, afterMs = 1_000)

    private fun schedule(r: CircleReminder, policy: ExistingWorkPolicy, afterMs: Long = 0) {
        val now = System.currentTimeMillis()
        val at = PrayerSchedule.next(r.rule, now + afterMs, ZoneId.systemDefault()) ?: return
        work.enqueueUniqueWork(
            name(r.id), policy,
            OneTimeWorkRequestBuilder<CircleReminderWorker>().setInitialDelay((at - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putLong("id", r.id).putLong("at", at).build()).build(),
        )
    }

    companion object {
        const val CHANNEL = "prayer_reminders"
        private fun name(id: Long) = "circle-reminder-$id"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            runCatching {
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL, "Prayer reminders", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Reminders you set on your prayers" },
                )
            }
        }

        /** The deep link a reminder opens: the circle's home, scrolled to its prayer list. */
        fun link(cid: String) = "word://circle/$cid?section=prayer"
    }
}

class CircleReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, CirclesEntryPoint::class.java)
        val store = ep.circleReminderStore()
        val r = store.get(inputData.getLong("id", -1)) ?: return Result.success()
        if (!r.enabled) return Result.success()
        runCatching { post(ep, r) }
        runCatching { ep.circleReminderScheduler().scheduleNext(r) }
        return Result.success()
    }

    private suspend fun post(ep: CirclesEntryPoint, r: CircleReminder) {
        val ctx = applicationContext
        val target = inputData.getLong("at", 0)
        if (System.currentTimeMillis() - target > 60 * 60_000L) return // a reminder hours late is noise
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val repo = ep.circlesRepository()
        if (!repo.available || repo.me == null) return
        val open = withTimeoutOrNull(8_000) { repo.prayers(r.cid).first() }.orEmpty().filter { !it.isAnswered }
        val body = if (open.isEmpty()) "Open the list to add a request." else open.take(3).joinToString("\n") { "• " + it.text.lineSequence().first().take(80) } +
            (if (open.size > 3) "\n+${open.size - 3} more" else "")
        CircleReminderScheduler.ensureChannel(ctx)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(CircleReminderScheduler.link(r.cid))).setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val id = 60_000 + (r.id % 100_000).toInt()
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CircleReminderScheduler.CHANNEL)
            .setSmallIcon(ctx.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setContentTitle("Pray for the ${r.circleName} list").setContentText(body.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true).setContentIntent(pi).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
