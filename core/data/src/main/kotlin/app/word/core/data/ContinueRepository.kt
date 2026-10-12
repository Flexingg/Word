package app.word.core.data

import app.word.core.model.ChapterRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/** Where "Continue" resumes: reading at the saved scroll place, or listening at the saved position. */
data class ContinueTarget(
    val mode: LastMode,
    val book: Int,
    val chapter: Int,
    val verse: Int,
    val positionMs: Long,
    /** True when the user has never read or listened (the card suggests a starting point instead). */
    val fresh: Boolean,
) {
    val ref get() = ChapterRef(book, chapter)
}

@Singleton
class ContinueRepository @Inject constructor(
    positions: ReaderPositionRepository,
    listening: ListeningProgressRepository,
) {
    /** The most recent of the reader position and the last listened chapter. */
    val target: Flow<ContinueTarget> = combine(positions.position, positions.updatedAt, listening.last) { pos, readAt, listen ->
        val listenAt = listen?.updatedAt ?: 0L
        when {
            listen != null && listenAt > readAt ->
                ContinueTarget(LastMode.LISTEN, listen.chapter.book, listen.chapter.chapter, 1, listen.positionMs, fresh = false)
            readAt == 0L && listen == null -> ContinueTarget(LastMode.READ, 43, 1, 1, 0, fresh = true)
            else -> ContinueTarget(LastMode.READ, pos.book, pos.chapter, pos.verse, 0, fresh = false)
        }
    }
}
