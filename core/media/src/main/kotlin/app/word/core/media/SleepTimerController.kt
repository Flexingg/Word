package app.word.core.media

import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Drives [SleepTimerLogic] against the service's player: fades the volume, then pauses. */
@Singleton
class SleepTimerController @Inject constructor() {
    private val logic = SleepTimerLogic()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var player: Player? = null
    private var job: Job? = null

    private fun now() = SystemClock.elapsedRealtime()

    fun attach(player: Player) { this.player = player }

    fun detach() {
        job?.cancel()
        player?.volume = 1f
        player = null
        logic.cancel()
        _state.value = SleepTimerState.Off
    }

    fun startMinutes(minutes: Int) {
        job?.cancel()
        logic.startMinutes(minutes, now())
        _state.value = logic.state(now())
        job = scope.launch {
            while (isActive) {
                val t = now()
                if (logic.isExpired(t)) {
                    player?.pause()
                    player?.volume = 1f
                    logic.cancel()
                    _state.value = SleepTimerState.Off
                    break
                }
                player?.volume = logic.volume(t)
                _state.value = logic.state(t)
                delay(250)
            }
        }
    }

    fun startEndOfChapter() {
        job?.cancel()
        player?.volume = 1f
        logic.startEndOfChapter()
        _state.value = SleepTimerState.EndOfChapter
    }

    fun cancel() {
        job?.cancel()
        player?.volume = 1f
        logic.cancel()
        _state.value = SleepTimerState.Off
    }

    /** The service paused at a chapter boundary. */
    fun onPausedAtEndOfChapter() {
        if (logic.onChapterEnded()) _state.value = SleepTimerState.Off
    }
}
