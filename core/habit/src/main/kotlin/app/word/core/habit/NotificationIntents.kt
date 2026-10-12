package app.word.core.habit

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

internal object NotificationIntents {
    const val ACTION_LISTEN_NOW = "app.word.core.habit.LISTEN_NOW"
    const val EXTRA_BOOK = "book"
    const val EXTRA_CHAPTER = "chapter"
    const val EXTRA_CHAPTERS = "chapters"
    const val EXTRA_NOTIFICATION_ID = "notification_id"

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun open(context: Context, uri: String, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(context.packageName)
        return PendingIntent.getActivity(context, requestCode, intent, FLAGS)
    }

    fun listen(context: Context, requestCode: Int, book: Int, chapter: Int, chapters: IntArray, notificationId: Int): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(ACTION_LISTEN_NOW)
            .putExtra(EXTRA_BOOK, book)
            .putExtra(EXTRA_CHAPTER, chapter)
            .putExtra(EXTRA_CHAPTERS, chapters)
            .putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        return PendingIntent.getBroadcast(context, requestCode, intent, FLAGS)
    }
}
