package app.word.core.media

import app.word.core.model.ChapterRef
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** One-shot things the UI should surface (snackbars, permission prompt). */
sealed interface PlaybackEvent {
    data class Message(val text: String) : PlaybackEvent
    data class NoAudio(val chapter: ChapterRef, val text: String) : PlaybackEvent
    data object RequestNotificationPermission : PlaybackEvent
}

@Singleton
class PlaybackEvents @Inject constructor() {
    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()
    fun emit(event: PlaybackEvent) { _events.tryEmit(event) }
}
