package app.word.core.media

import android.app.Notification
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import dagger.hilt.android.EntryPointAccessors

/** Foreground service (type dataSync) that keeps chapter downloads running with a progress notification. */
class AudioDownloadService : DownloadService(
    NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.download_channel_name,
    0,
) {
    private val deps by lazy { EntryPointAccessors.fromApplication(applicationContext, MediaEntryPoint::class.java) }

    override fun getDownloadManager(): DownloadManager = deps.downloads().manager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, CHANNEL_ID)
            .buildProgressNotification(this, R.drawable.ic_notification, null, null, downloads, notMetRequirements)

    private companion object {
        const val NOTIFICATION_ID = 4211
        const val CHANNEL_ID = "audio_downloads"
    }
}
