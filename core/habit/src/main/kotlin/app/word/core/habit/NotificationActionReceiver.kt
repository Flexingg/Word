package app.word.core.habit

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.word.core.model.ChapterRef
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Handles the "Listen now" notification action by starting playback through the media controller. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationIntents.ACTION_LISTEN_NOW) return
        val app = context.applicationContext
        val notificationId = intent.getIntExtra(NotificationIntents.EXTRA_NOTIFICATION_ID, HabitNotifications.ID_DAILY)
        try { app.getSystemService(NotificationManager::class.java)?.cancel(notificationId) } catch (_: Exception) { }

        val book = intent.getIntExtra(NotificationIntents.EXTRA_BOOK, 0)
        val chapter = intent.getIntExtra(NotificationIntents.EXTRA_CHAPTER, 0)
        if (book <= 0 || chapter <= 0) return
        val list = intent.getIntArrayExtra(NotificationIntents.EXTRA_CHAPTERS)
            ?.filter { it / 1000 > 0 && it % 1000 > 0 }
            ?.map { ChapterRef(it / 1000, it % 1000) }
            .orEmpty()

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            try {
                val playback = EntryPointAccessors.fromApplication(app, HabitEntryPoint::class.java).playback()
                playback.connect()
                val start = ChapterRef(book, chapter)
                val index = list.indexOf(start)
                if (list.size > 1 && index >= 0) playback.playQueue(list, index) else playback.playChapter(start)
                // Give a late-connecting controller a bounded moment to start before the process may be reclaimed.
                withTimeoutOrNull(4_000) { playback.state.first { it.isPlaying || it.isBuffering } }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
