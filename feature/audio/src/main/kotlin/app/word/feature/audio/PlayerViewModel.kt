package app.word.feature.audio

import androidx.lifecycle.ViewModel
import app.word.core.media.PlaybackController
import app.word.core.media.PlaybackEvent
import app.word.core.media.PlaybackEvents
import app.word.core.media.PlayerProgress
import app.word.core.media.PlayerState
import app.word.core.media.SleepTimerState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Shared by the mini-player and the full player. */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val controller: PlaybackController,
    playbackEvents: PlaybackEvents,
) : ViewModel() {
    val events: SharedFlow<PlaybackEvent> = playbackEvents.events
    val state: StateFlow<PlayerState> = controller.state
    val progress: StateFlow<PlayerProgress> = controller.progress
    val sleep: StateFlow<SleepTimerState> = controller.sleepTimer.state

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
}
