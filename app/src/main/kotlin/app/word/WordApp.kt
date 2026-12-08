package app.word

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.word.core.circles.CircleReminderScheduler
import app.word.core.circles.CirclesNotifier
import app.word.core.circles.HighlightsPublisher
import app.word.core.circles.ProgressPublisher
import app.word.core.data.HabitEngine
import app.word.core.data.vault.VaultSyncScheduler
import app.word.core.habit.PrayerReminderScheduler
import app.word.core.habit.ReminderScheduler
import app.word.core.sync.SyncBackend
import app.word.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WordApp : Application() {
    @Inject lateinit var vaultSync: VaultSyncScheduler
    @Inject lateinit var habitEngine: HabitEngine
    @Inject lateinit var reminders: ReminderScheduler
    @Inject lateinit var widgets: WidgetUpdater
    @Inject lateinit var prayerReminders: PrayerReminderScheduler
    @Inject lateinit var syncBackend: SyncBackend
    @Inject lateinit var circlesProgress: ProgressPublisher
    @Inject lateinit var circlesHighlights: HighlightsPublisher
    @Inject lateinit var circlesNotifier: CirclesNotifier
    @Inject lateinit var circleReminders: CircleReminderScheduler

    override fun onCreate() {
        app.word.core.model.Labs.enabled = BuildConfig.LABS
        super.onCreate()
        vaultSync.start()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = vaultSync.onAppResumed()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        habitEngine.start()
        reminders.start()
        widgets.start()
        prayerReminders.start()
        FlavorInit.install()
        circlesHighlights.start() // publishes the highlights layer while shared; a no-op in foss
        circleReminders.start() // P5: queue circle prayer-list reminders; a no-op in foss
        circlesNotifier.start() // Plan A: a ~30 min check for circle news; a no-op in foss
        circlesProgress.start() // keeps the Circles progress doc current while shared; a no-op in foss
        syncBackend.start() // cloud sync in the play build, a no-op in foss; never blocks the main thread
    }
}
