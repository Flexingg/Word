package app.word.feature.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.HabitRepository
import app.word.core.data.HabitStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProgressUiState(
    val loading: Boolean = true,
    val stats: HabitStats? = null,
    val bookNames: Map<Int, String> = emptyMap(),
)

@HiltViewModel
class ProgressViewModel @Inject constructor(
    habit: HabitRepository,
    private val bible: BibleRepository,
) : ViewModel() {

    val log = habit.studyLog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val bookNames = MutableStateFlow<Map<Int, String>>(emptyMap())

    val state: StateFlow<ProgressUiState> =
        combine(habit.stats.map<HabitStats, HabitStats?> { it }.catch { emit(null) }, bookNames) { s, names ->
            ProgressUiState(loading = s == null, stats = s, bookNames = names)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgressUiState())

    init {
        viewModelScope.launch {
            bookNames.value = runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap())
        }
    }
}
