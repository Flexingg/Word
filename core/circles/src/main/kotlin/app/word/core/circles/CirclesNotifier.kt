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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Per-circle notification switches and the last-checked time, in a small preferences file (no cloud copy). */
@Singleton
class CirclesPrefs @Inject constructor(@ApplicationContext context: Context) {
    private val p = context.getSharedPreferences("circles", Context.MODE_PRIVATE)
    fun notificationsOn(cid: String): Boolean = p.getBoolean("notify.$cid", true)
    fun setNotificationsOn(cid: String, on: Boolean) { p.edit().putBoolean("notify.$cid", on).apply() }
    fun lastCheck(cid: String): Long? = p.getLong("last.$cid", -1L).takeIf { it >= 0 }
    fun setLastCheck(cid: String, ms: Long) { p.edit().putLong("last.$cid", ms).apply() }
    fun lastNoteSave(cid: String, nid: String): Long? = p.getLong("save.$cid.$nid", -1L).takeIf { it >= 0 }
    fun setLastNoteSave(cid: String, nid: String, ms: Long) { p.edit().putLong("save.$cid.$nid", ms).apply() }
}

/** One local notification to post, decided from new data (pure, so it can be tested). */
data class CircleNotice(val key: String, val cid: String, val title: String, val text: String, val link: String)

/** Turns new activity docs into notices (never about the user's own actions); the activity types are the contract's. */
object NoticeBuilder {
    fun build(circle: Circle, me: String, changes: CircleChanges, @Suppress("UNUSED_PARAMETER") sinceMs: Long): List<CircleNotice> {
        val out = ArrayList<CircleNotice>()
        for (a in changes.activity) {
            if (a.uid == me) continue
            val ref = a.ref?.split('/')
            fun linkFor(collection: String, route: String): String =
                if (ref != null && ref.size >= 4 && ref[2] == collection) "word://$route/${circle.id}/${ref[3]}" else "word://circle/${circle.id}"
            val who = a.name.ifBlank { "Someone" }
            val (title, link) = when (a.type) {
                ActivityType.PRAYER -> "New prayer request in ${circle.name}" to linkFor("prayers", "circle-prayer")
                ActivityType.PRAYER_UPDATE -> "Prayer update in ${circle.name}" to linkFor("prayers", "circle-prayer")
                ActivityType.ANSWERED -> "Answered prayer in ${circle.name}" to linkFor("prayers", "circle-prayer")
                ActivityType.VERSE -> "$who shared a verse in ${circle.name}" to "word://circle/${circle.id}"
                ActivityType.VERSE_OF_WEEK -> "New verse of the week in ${circle.name}" to "word://circle/${circle.id}"
                ActivityType.PLAN -> "Plan activity in ${circle.name}" to "word://circle/${circle.id}"
                ActivityType.STUDY -> "New study in ${circle.name}" to linkFor("studies", "circle-study")
                ActivityType.NOTE -> "Note edited in ${circle.name}" to linkFor("notes", "circle-note")
                ActivityType.FOLLOW -> "$who is leading a study in ${circle.name}" to linkFor("studies", "circle-study")
                ActivityType.CATECHISM -> "$who shared a catechism in ${circle.name}" to "word://circle/${circle.id}"
                ActivityType.CATECHISM_OF_WEEK -> "New question of the week in ${circle.name}" to "word://circle/${circle.id}"
                else -> continue
            }
            out += CircleNotice("a-${circle.id}-${a.id}", circle.id, title, a.summary, link)
        }
        return out.distinctBy { it.key }.take(MAX_PER_CIRCLE)
    }

    const val MAX_PER_CIRCLE = 5
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CirclesEntryPoint {
    fun circlesRepository(): CirclesRepository
    fun circlesBackend(): CirclesBackend
    fun circlesPrefs(): CirclesPrefs
    fun circleReminderStore(): CircleReminderStore
    fun circleReminderScheduler(): CircleReminderScheduler
}

/** Plan A notifications: every ~30 minutes, checks each circle for news since the last check and posts local notices. */
class CirclesCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, CirclesEntryPoint::class.java)
        val repo = ep.circlesRepository(); val backend = ep.circlesBackend(); val prefs = ep.circlesPrefs()
        val me = repo.me?.uid ?: return Result.success()
        if (!backend.isAvailable) return Result.success()
        val circles = withTimeoutOrNull(20_000) { repo.circles.first() } ?: return Result.retry()
        val now = System.currentTimeMillis()
        for (c in circles) {
            val since = prefs.lastCheck(c.id)
            if (since == null) { prefs.setLastCheck(c.id, now); continue } // first look: only what happens from now on
            if (!prefs.notificationsOn(c.id)) { prefs.setLastCheck(c.id, now); continue }
            val changes = runCatching { backend.fetchChanges(c.id, since) }.getOrNull() ?: continue
            CirclesNotifications.post(applicationContext, NoticeBuilder.build(c, me, changes, since))
            prefs.setLastCheck(c.id, now)
        }
        return Result.success()
    }
}

object CirclesNotifications {
    const val CHANNEL = "circles"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Circles", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Prayer requests, shared verses and catechisms, edited notes and Follow-me from your circles"
        })
    }

    @SuppressLint("MissingPermission")
    fun post(context: Context, notices: List<CircleNotice>) {
        if (notices.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)
        val nm = NotificationManagerCompat.from(context)
        for (n in notices) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(n.link)).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(context, n.key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val icon = context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info
            nm.notify(n.key.hashCode(), NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(icon).setContentTitle(n.title).setContentText(n.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
                .setContentIntent(pi).setAutoCancel(true).setGroup("circle-${n.cid}").build())
        }
    }
}

/** Schedules the check only while the user is signed in and in at least one circle; cancels it otherwise. */
@Singleton
class CirclesNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: CirclesRepository,
    private val drafts: NoteDraftStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var started = false

    fun start() {
        if (started || !repo.available) return
        started = true
        // Drafts left behind by a killed app: sync them as soon as there is a connection.
        scope.launch { runCatching { drafts.list().filter { it.dirty }.forEach { NoteDraftSync.schedule(context, it.cid, it.nid) } } }
        scope.launch {
            repo.circles.map { repo.me != null && it.isNotEmpty() }.distinctUntilChanged().collect { wanted ->
                val wm = WorkManager.getInstance(context)
                if (wanted) {
                    CirclesNotifications.ensureChannel(context)
                    wm.enqueueUniquePeriodicWork(
                        WORK, ExistingPeriodicWorkPolicy.KEEP,
                        PeriodicWorkRequestBuilder<CirclesCheckWorker>(30, TimeUnit.MINUTES)
                            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
                    )
                } else wm.cancelUniqueWork(WORK)
            }
        }
    }

    private companion object { const val WORK = "circles-check" }
}
