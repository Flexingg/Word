package app.word.feature.plans

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.PlanInfo
import app.word.core.data.PlanRepository
import app.word.core.data.SubscribedPlan
import app.word.core.media.PlaybackController
import app.word.core.model.ChapterRef
import app.word.core.model.plans.Plan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class PlanDetailUiState(
    val loading: Boolean = true,
    /** The plan to show (the effective schedule when subscribed). Null with [loading] false means not found. */
    val plan: Plan? = null,
    val subscribed: SubscribedPlan? = null,
    val info: PlanInfo? = null,
)

@HiltViewModel
class PlanDetailViewModel @Inject constructor(
    private val repo: PlanRepository,
    private val playback: PlaybackController,
    handle: SavedStateHandle,
) : ViewModel() {

    private val planId: String = handle.get<String>("planId").orEmpty()

    private val info = MutableStateFlow<PlanInfo?>(null)
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val state: StateFlow<PlanDetailUiState> = combine(
        repo.catalog.catch { emit(emptyList()) },
        repo.subscriptions.catch { emit(emptyList()) },
        info,
    ) { catalog, subs, info ->
        val sp = subs.firstOrNull { it.plan.id == planId }
        PlanDetailUiState(
            loading = false,
            plan = sp?.plan ?: catalog.firstOrNull { it.id == planId },
            subscribed = sp,
            info = info,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanDetailUiState())

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val plan = runCatching { repo.plan(planId) }.getOrNull() ?: return@launch
            info.value = runCatching { repo.info(plan) }.getOrNull()
        }
    }

    fun subscribe(startDate: LocalDate) {
        viewModelScope.launch { repo.subscribe(planId, startDate) }
    }

    fun unsubscribe() {
        viewModelScope.launch { repo.unsubscribe(planId) }
    }

    fun toggleDay(day: Int) {
        viewModelScope.launch { repo.toggleDay(planId, day) }
    }

    fun listen(chapters: List<ChapterRef>) {
        if (chapters.isNotEmpty()) playback.playQueue(chapters, 0)
    }

    fun spread() {
        viewModelScope.launch {
            repo.spreadMissed(planId)
            announceEnd()
        }
    }

    fun shift() {
        viewModelScope.launch {
            repo.shiftEndDate(planId)
            announceEnd()
        }
    }

    private suspend fun announceEnd() {
        val sp = repo.subscriptions.first().firstOrNull { it.plan.id == planId }
        _message.value = if (sp != null) "All set - your plan now ends on ${formatDate(sp.endDate)}" else "All set"
    }

    fun consumeMessage() { _message.value = null }
}
