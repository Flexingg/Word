package app.word.feature.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.HabitRepository
import app.word.core.model.habit.YearInReview
import app.word.core.model.habit.YearSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class YearInReviewUiState(
    val loading: Boolean = true,
    /** Years with any activity, newest first. */
    val years: List<Int> = emptyList(),
    val selectedYear: Int? = null,
    val summary: YearSummary? = null,
    val bookNames: Map<Int, String> = emptyMap(),
)

@HiltViewModel
class YearInReviewViewModel @Inject constructor(
    habit: HabitRepository,
    private val bible: BibleRepository,
) : ViewModel() {

    private val bookNames = MutableStateFlow<Map<Int, String>>(emptyMap())
    private val verseCounts = MutableStateFlow<Map<Int, Int>>(emptyMap())
    private val picked = MutableStateFlow<Int?>(null)

    val state: StateFlow<YearInReviewUiState> =
        combine(habit.stats.map { it as app.word.core.data.HabitStats? }.catch { emit(null) }, picked, bookNames, verseCounts) { s, pick, names, counts ->
            if (s == null) return@combine YearInReviewUiState(loading = false, bookNames = names)
            val zone = ZoneId.systemDefault()
            val years = YearInReview.years(s.daily, s.chapterEvents, zone).ifEmpty { listOf(s.today.year) }
            val year = pick?.takeIf { it in years } ?: years.first()
            YearInReviewUiState(
                loading = false,
                years = years,
                selectedYear = year,
                summary = YearInReview.summarize(year, s.daily, s.chapterEvents, s.streak.runs, counts, zone),
                bookNames = names,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), YearInReviewUiState())

    init {
        viewModelScope.launch {
            bookNames.value = runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap())
            verseCounts.value = runCatching { bible.verseCounts() }.getOrDefault(emptyMap())
        }
    }

    fun selectYear(year: Int) { picked.value = year }
}
