package app.word.feature.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.ReaderSettingsRepository
import app.word.core.data.VerseTimings
import app.word.core.data.VerseTimingsRepository
import app.word.core.media.PlaybackController
import app.word.core.media.PlaybackEvent
import app.word.core.media.PlaybackEvents
import app.word.core.media.PlayerProgress
import app.word.core.media.PlayerState
import app.word.core.media.SleepTimerState
import app.word.core.media.VerseLoopState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The verse being read aloud: its number and text. */
data class CurrentVerse(val number: Int, val text: String)

/** Shared by the mini-player and the full player. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val controller: PlaybackController,
    playbackEvents: PlaybackEvents,
    private val timings: VerseTimingsRepository,
    private val bible: BibleRepository,
    private val readerSettings: ReaderSettingsRepository,
) : ViewModel() {
    val events: SharedFlow<PlaybackEvent> = playbackEvents.events
    val state: StateFlow<PlayerState> = controller.state
    val progress: StateFlow<PlayerProgress> = controller.progress
    val sleep: StateFlow<SleepTimerState> = controller.sleepTimer.state
    val loop: StateFlow<VerseLoopState?> = controller.loop

    val followAlong: StateFlow<Boolean> = readerSettings.settings.map { it.followAlong }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** The spoken verse (null before the first verse or for chapters without timings). Collected by the full player only. */
    val verse: StateFlow<CurrentVerse?> = controller.state
        .map { if (it.hasMedia) it.chapter else null }
        .distinctUntilChanged()
        .flatMapLatest { chapter ->
            if (chapter == null) flowOf(null)
            else flow<CurrentVerse?> {
                val starts = timings.startsFor(chapter)
                if (starts == null) emit(null)
                else {
                    val texts = bible.chapter(chapter.book, chapter.chapter)?.verses?.associate { it.number to it.text }.orEmpty()
                    emitAll(
                        controller.progress.map { VerseTimings.verseAt(starts, it.positionMs) }.distinctUntilChanged()
                            .map { n -> n?.let { CurrentVerse(it, texts[it].orEmpty()) } },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    init { controller.connect() }

    fun togglePlayPause() = controller.togglePlayPause()
    fun seekTo(ms: Long) = controller.seekTo(ms)
    fun skipBack() = controller.skipBack()
    fun skipForward() = controller.skipForward()
    fun next() = controller.nextChapter()
    fun previous() = controller.previousChapter()
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun sleepMinutes(minutes: Int) = controller.sleepTimer.startMinutes(minutes)
    fun sleepEndOfChapter() = controller.sleepTimer.startEndOfChapter()
    fun cancelSleep() = controller.sleepTimer.cancel()
    fun cancelLoop() = controller.cancelLoop()
    fun setFollowAlong(v: Boolean) { viewModelScope.launch { readerSettings.setFollowAlong(v) } }

    /** Back to the start of the current verse, or to the previous verse if it has been playing for over 2 s. */
    fun previousVerse() {
        val chapter = controller.state.value.chapter ?: return
        viewModelScope.launch {
            val starts = timings.startsFor(chapter) ?: return@launch
            val pos = controller.progress.value.positionMs
            val v = VerseTimings.verseAt(starts, pos) ?: 0
            val target = when {
                v == 0 -> 0L
                pos - starts[v - 1] > REPLAY_THRESHOLD_MS || v == 1 -> starts[v - 1].toLong()
                else -> starts[v - 2].toLong()
            }
            controller.seekTo(target)
        }
    }

    /** Forward to the next verse boundary; after the last verse, on to the next chapter. */
    fun nextVerse() {
        val chapter = controller.state.value.chapter ?: return
        viewModelScope.launch {
            val starts = timings.startsFor(chapter) ?: return@launch
            val v = VerseTimings.verseAt(starts, controller.progress.value.positionMs) ?: 0
            if (v < starts.size) controller.seekTo(starts[v].toLong()) else controller.nextChapter()
        }
    }

    private companion object {
        const val REPLAY_THRESHOLD_MS = 2_000
    }
}
