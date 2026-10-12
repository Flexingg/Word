package app.word.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.ContinueRepository
import app.word.core.data.ContinueTarget
import app.word.core.data.HabitRepository
import app.word.core.data.HabitSettingsRepository
import app.word.core.data.HabitStats
import app.word.core.data.PlanRepository
import app.word.core.data.TodayPlanReading
import app.word.core.data.VerseOfDayRepository
import app.word.core.data.VerseOfTheDay
import app.word.core.media.PlaybackController
import app.word.core.model.ChapterRef
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TodayUiState(
    val loading: Boolean = true,
    val stats: HabitStats? = null,
    val plans: List<TodayPlanReading> = emptyList(),
    val hasPlanSubscription: Boolean = false,
    val target: ContinueTarget? = null,
    val verse: VerseOfTheDay? = null,
    val bookNames: Map<Int, String> = emptyMap(),
)

@HiltViewModel
class TodayViewModel @Inject constructor(
    private val habit: HabitRepository,
    private val settingsRepo: HabitSettingsRepository,
    private val planRepo: PlanRepository,
    private val continueRepo: ContinueRepository,
    private val verseRepo: VerseOfDayRepository,
    private val bible: BibleRepository,
    private val playback: PlaybackController,
) : ViewModel() {

    private val verse = MutableStateFlow<VerseOfTheDay?>(null)
    private val bookNames = MutableStateFlow<Map<Int, String>>(emptyMap())

    private val statsFlow: Flow<HabitStats?> = habit.stats.map<HabitStats, HabitStats?> { it }.catch { emit(null) }
    private val plansFlow: Flow<List<TodayPlanReading>> = planRepo.todayReadings.catch { emit(emptyList()) }
    private val subsFlow: Flow<Boolean> = planRepo.subscriptions.map { it.isNotEmpty() }.catch { emit(false) }
    private val targetFlow: Flow<ContinueTarget?> = continueRepo.target.map<ContinueTarget, ContinueTarget?> { it }.catch { emit(null) }

    private data class Core(
        val stats: HabitStats?,
        val plans: List<TodayPlanReading>,
        val subs: Boolean,
        val target: ContinueTarget?,
    )

    val state: StateFlow<TodayUiState> =
        combine(statsFlow, plansFlow, subsFlow, targetFlow) { s, p, sub, t -> Core(s, p, sub, t) }
            .combine(verse) { c, v -> c to v }
            .combine(bookNames) { (c, v), names ->
                TodayUiState(
                    loading = c.stats == null,
                    stats = c.stats,
                    plans = c.plans,
                    hasPlanSubscription = c.subs,
                    target = c.target,
                    verse = v,
                    bookNames = names,
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    init {
        viewModelScope.launch {
            bookNames.value = runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap())
        }
        // Load the verse once per calendar date.
        viewModelScope.launch {
            statsFlow.map { it?.today }.distinctUntilChanged().collect { date ->
                if (date != null) verse.value = runCatching { verseRepo.forDate(date) }.getOrNull()
            }
        }
    }

    fun playChapter(ref: ChapterRef, positionMs: Long = 0) = playback.playChapter(ref, positionMs)

    fun playQueue(chapters: List<ChapterRef>, startIndex: Int = 0) {
        if (chapters.isNotEmpty()) playback.playQueue(chapters, startIndex.coerceIn(0, chapters.lastIndex))
    }

    fun dismissMilestone(id: String) {
        viewModelScope.launch { runCatching { habit.markMilestonesSeen(listOf(id)) } }
    }

    fun dismissNotificationPrompt() {
        viewModelScope.launch { runCatching { settingsRepo.setNotificationPromptDismissed(true) } }
    }
}
