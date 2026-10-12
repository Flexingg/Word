package app.word.core.habit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat

object HabitNotifications {
    const val CHANNEL_DAILY = "daily_reminder"
    const val CHANNEL_WEEKLY = "weekly_summary"
    const val ID_DAILY = 7101
    const val ID_WEEKLY = 7102

    /** Creates the channels; safe to call repeatedly. */
    fun ensureChannels(context: Context) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DAILY, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A gentle nudge to spend a few minutes in the Word"
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_WEEKLY, "Weekly summary", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A short look back at your week"
                },
            )
        } catch (_: Exception) {
            // notifications are optional
        }
    }

    /** False when the user (or the system) has notifications turned off for the app. */
    fun canPost(context: Context): Boolean =
        try { NotificationManagerCompat.from(context).areNotificationsEnabled() } catch (_: Exception) { false }
}
