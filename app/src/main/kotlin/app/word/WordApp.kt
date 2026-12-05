package app.word

import android.app.Application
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

    override fun onCreate() {
        app.word.core.model.Labs.enabled = BuildConfig.LABS
        super.onCreate()
        vaultSync.start()
        habitEngine.start()
        reminders.start()
        widgets.start()
        prayerReminders.start()
        FlavorInit.install()
        syncBackend.start() // cloud sync in the play build, a no-op in foss; never blocks the main thread
    }
}
