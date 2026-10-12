package app.word.feature.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.PlanInfo
import app.word.core.data.PlanRepository
import app.word.core.data.SubscribedPlan
import app.word.core.media.PlaybackController
import app.word.core.model.plans.Plan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BrowsePlan(val plan: Plan, val minutesPerDay: Int?)

data class PlansUiState(
    val loading: Boolean = true,
    val subscribed: List<SubscribedPlan> = emptyList(),
    val browse: List<BrowsePlan> = emptyList(),
)

@HiltViewModel
class PlansViewModel @Inject constructor(
    private val repo: PlanRepository,
    private val playback: PlaybackController,
) : ViewModel() {

    private val infoCache = MutableStateFlow<Map<String, PlanInfo>>(emptyMap())
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val state: StateFlow<PlansUiState> = combine(
        repo.catalog.catch { emit(emptyList()) },
        repo.subscriptions.catch { emit(emptyList()) },
        infoCache,
    ) { catalog, subs, info ->
        val subscribedIds = subs.map { it.plan.id }.toSet()
        PlansUiState(
            loading = false,
            subscribed = subs,
            browse = catalog.filter { it.id !in subscribedIds }.map { BrowsePlan(it, info[it.id]?.minutesPerDay) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlansUiState())

    init {
        // Estimate minutes a day for each catalog plan once, off the main thread.
        viewModelScope.launch(Dispatchers.Default) {
            repo.catalog.catch { emit(emptyList()) }.collect { plans ->
                for (p in plans) {
                    if (infoCache.value.containsKey(p.id)) continue
                    val info = runCatching { repo.info(p) }.getOrNull() ?: continue
                    infoCache.update { it + (p.id to info) }
                }
            }
        }
    }

    fun listenToToday(subscribed: SubscribedPlan) {
        val chapters = subscribed.todayReading?.chapters.orEmpty()
        if (chapters.isNotEmpty()) playback.playQueue(chapters, 0)
    }

    fun spread(planId: String) {
        viewModelScope.launch {
            repo.spreadMissed(planId)
            announceEnd(planId)
        }
    }

    fun shift(planId: String) {
        viewModelScope.launch {
            repo.shiftEndDate(planId)
            announceEnd(planId)
        }
    }

    private suspend fun announceEnd(planId: String) {
        val sp = repo.subscriptions.first().firstOrNull { it.plan.id == planId }
        _message.value = if (sp != null) "All set - your plan now ends on ${formatDate(sp.endDate)}" else "All set"
    }

    fun deleteCustom(planId: String) {
        viewModelScope.launch { repo.deleteCustom(planId) }
    }

    fun consumeMessage() { _message.value = null }
}
