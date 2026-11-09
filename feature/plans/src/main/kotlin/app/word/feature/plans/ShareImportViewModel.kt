package app.word.feature.plans

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.HabitClock
import app.word.core.data.PlanSharingRepository
import app.word.core.data.SharePreview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import app.word.core.model.plans.PlanShare
import java.time.LocalDate
import javax.inject.Inject

/** Reads an invite or check-in that arrived as a link or a pasted code, and carries out what the user chooses. */
@HiltViewModel
class ShareImportViewModel @Inject constructor(
    private val sharing: PlanSharingRepository,
    private val clock: HabitClock,
    handle: SavedStateHandle,
) : ViewModel() {

    private val code: String = handle.get<String>("code").orEmpty()

    private val _preview = MutableStateFlow<SharePreview?>(null)

    /** Null while the code is being read. */
    val preview: StateFlow<SharePreview?> = _preview.asStateFlow()

    private val _done = Channel<Done>(Channel.BUFFERED)

    /** Emitted once the user's choice has been carried out; the screen then moves on. */
    val done = _done.receiveAsFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Where to go afterwards: the plan, or nowhere in particular. */
    data class Done(val planId: String?)

    val today: LocalDate get() = clock.today()

    init {
        viewModelScope.launch { _preview.value = runCatching { sharing.preview(code) }.getOrDefault(SharePreview.Invalid) }
    }

    /** Follow the invited plan from [startDate] and add the sender as a reading partner. */
    fun join(invite: PlanShare.Invite, startDate: LocalDate) {
        viewModelScope.launch {
            if (sharing.join(invite, startDate)) _done.send(Done(invite.planId))
            else _error.value = "That plan is not available on this phone"
        }
    }

    /** Save a partner's check-in, optionally following the plan too from their day 1 or from [followFrom]. */
    fun saveCheckIn(checkIn: PlanShare.CheckIn, followFrom: LocalDate? = null) {
        viewModelScope.launch {
            if (followFrom != null) sharing.follow(checkIn.planId, followFrom)
            sharing.saveCheckIn(checkIn)
            _done.send(Done(checkIn.planId))
        }
    }

    fun consumeError() { _error.value = null }
}
