package app.word.core.media

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.word.core.model.ChapterRef

const val ALBUM_TITLE = "Berean Standard Bible"
const val EXTRA_EXPLICIT = "word.explicit"
const val EXTRA_SKIPPED = "word.skipped"

object MediaItems {
    /** Minimal item a client sends; the service expands it ([explicit] = keep exactly this queue). */
    fun stub(ref: ChapterRef, explicit: Boolean): MediaItem =
        MediaItem.Builder()
            .setMediaId(ref.mediaId)
            .setUri(ref.mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder().setExtras(Bundle().apply { putBoolean(EXTRA_EXPLICIT, explicit) }).build(),
            )
            .build()

    fun chapter(catalog: AudioCatalog, entry: QueueEntry): MediaItem {
        val ref = entry.chapter
        val skipped = ChapterQueue.describe(entry.skippedBefore, catalog::bookName)
        val extras = Bundle().apply {
            putInt("book", ref.book)
            putInt("chapter", ref.chapter)
            if (skipped.isNotEmpty()) putString(EXTRA_SKIPPED, skipped)
        }
        return MediaItem.Builder()
            .setMediaId(ref.mediaId)
            .setUri(ref.mediaId)
            .setMediaMetadata(chapterMetadata(catalog, ref, extras))
            .build()
    }

    /** Playable chapter item for browse trees (no URI needed until selected). */
    fun browsable(catalog: AudioCatalog, ref: ChapterRef): MediaItem =
        MediaItem.Builder()
            .setMediaId(ref.mediaId)
            .setUri(ref.mediaId)
            .setMediaMetadata(chapterMetadata(catalog, ref, null))
            .build()

    private fun chapterMetadata(catalog: AudioCatalog, ref: ChapterRef, extras: Bundle?): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(catalog.title(ref))
            .setAlbumTitle(ALBUM_TITLE)
            .setArtist(ALBUM_TITLE)
            .setTrackNumber(ref.chapter)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
            .apply {
                catalog.entry(ref)?.takeIf { it.durationMs > 0 }?.let { setDurationMs(it.durationMs) }
                extras?.let(::setExtras)
            }
            .build()

    fun folder(id: String, title: String, subtitle: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsPlayable(false)
                    .setIsBrowsable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build(),
            )
            .build()
}
