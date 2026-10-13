package app.word.core.media

import app.word.core.model.ChapterRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A verse range being repeated for memorization. [endMs] is [END_OF_CHAPTER] when the range runs to the end of the
 * chapter audio. [repeats] is the number of times the range is played in total (0 = until cancelled);
 * [completed] counts finished passes.
 */
data class VerseLoopState(
    val chapter: ChapterRef,
    val firstVerse: Int,
    val lastVerse: Int,
    val startMs: Long,
    val endMs: Long,
    val repeats: Int,
    val completed: Int = 0,
) {
    val infinite: Boolean get() = repeats <= 0

    /** The pass being played now (1-based). */
    val pass: Int get() = completed + 1

    val verseLabel: String get() = if (firstVerse == lastVerse) "v. $firstVerse" else "vv. $firstVerse-$lastVerse"

    /** The loop after one more pass finished, or null when the requested number of passes is done. */
    fun afterPass(): VerseLoopState? {
        val next = copy(completed = completed + 1)
        return if (!infinite && next.completed >= repeats) null else next
    }

    /** Same range (ignoring progress), used to avoid re-arming the service for pass counter changes. */
    fun sameRange(o: VerseLoopState?): Boolean =
        o != null && chapter == o.chapter && startMs == o.startMs && endMs == o.endMs

    companion object {
        const val END_OF_CHAPTER = -1L
        /** Repeat choices offered in the UI; 0 = infinite. */
        val CHOICES = listOf(0, 3, 5, 10)
    }
}

/**
 * Shared loop state. The UI sets it through [PlaybackController]; [PlaybackService] enforces it, so the loop keeps
 * going with the screen off.
 */
@Singleton
class VerseLoopStore @Inject constructor() {
    private val _state = MutableStateFlow<VerseLoopState?>(null)
    val state: StateFlow<VerseLoopState?> = _state.asStateFlow()
    fun set(loop: VerseLoopState?) { _state.value = loop }
}
