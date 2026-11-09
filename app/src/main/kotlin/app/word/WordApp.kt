package app.word

import android.app.Application
import app.word.core.data.HabitEngine
import app.word.core.data.cloud.CloudSyncService
import app.word.core.data.vault.VaultSyncScheduler
import app.word.core.habit.ReminderScheduler
import app.word.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class WordApp : Application() {
    @Inject lateinit var vaultSync: VaultSyncScheduler
    @Inject lateinit var habitEngine: HabitEngine
    @Inject lateinit var reminders: ReminderScheduler
    @Inject lateinit var widgets: WidgetUpdater
    @Inject lateinit var cloudSync: CloudSyncService

    override fun onCreate() {
        super.onCreate()
        vaultSync.start()
        habitEngine.start()
        reminders.start()
        widgets.start()
        // Does nothing until the user signs in (and nothing at all in a build without a Firebase project).
        cloudSync.start()
    }
}
