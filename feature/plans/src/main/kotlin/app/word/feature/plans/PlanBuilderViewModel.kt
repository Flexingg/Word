@file:OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)

package app.word.feature.plans

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.CustomPlanSpec
import app.word.core.data.PlanRepository
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import app.word.core.model.Testament
import app.word.core.model.plans.Balance
import app.word.core.model.plans.Plan
import app.word.core.model.plans.PlanSplitter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

enum class SourceMode { BOOKS, RANGE }
enum class PaceMode { DATE, PER_DAY }

data class BuilderInput(
    val name: String = DEFAULT_NAME,
    val source: SourceMode = SourceMode.BOOKS,
    val selected: Set<Int> = emptySet(),
    val startBook: Int = 1,
    val startChapter: Int = 1,
    val endBook: Int = 1,
    val endChapter: Int = 1,
    val pace: PaceMode = PaceMode.PER_DAY,
    val endDate: LocalDate? = null,
    val perDay: Int = 3,
    val balance: Balance = Balance.MINUTES,
) {
    companion object { const val DEFAULT_NAME = "My reading plan" }
}

data class BuilderPreview(
    val chapterCount: Int = 0,
    val totalMinutes: Int? = null,
    val plan: Plan? = null,
    val minutesPerDay: Int? = null,
    /** A gentle message explaining what is still needed; null when the plan is ready. */
    val issue: String? = null,
    /** A friendly note about the result, e.g. when there are more days than chapters. */
    val note: String? = null,
)

data class BuilderUiState(
    val input: BuilderInput = BuilderInput(),
    val books: List<Book> = emptyList(),
    val preview: BuilderPreview = BuilderPreview(),
    val saving: Boolean = false,
)

object BookGroups {
    val GOSPELS: Set<Int> = setOf(40, 41, 42, 43)
    val PSALMS: Set<Int> = setOf(19)
    val WISDOM: Set<Int> = setOf(18, 19, 20, 21, 22)
}

@HiltViewModel
class PlanBuilderViewModel @Inject constructor(
    private val repo: PlanRepository,
) : ViewModel() {

    private val input = MutableStateFlow(BuilderInput())
    private val books = MutableStateFlow<List<Book>>(emptyList())
    private val saving = MutableStateFlow(false)
    private val savedEvents = Channel<String>(Channel.BUFFERED)

    /** Emits the id of a plan once it has been saved. */
    val saved: Flow<String> = savedEvents.receiveAsFlow()

    private var minutesFn: ((ChapterRef) -> Double)? = null

    private val preview: StateFlow<BuilderPreview> = combine(input, books) { i, b -> i to b }
        .debounce(250L)
        .mapLatest { (i, b) -> compute(i, b) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BuilderPreview())

    val state: StateFlow<BuilderUiState> = combine(input, books, preview, saving) { i, b, p, s ->
        BuilderUiState(i, b, p, s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BuilderUiState())

    init {
        viewModelScope.launch {
            val list = runCatching { repo.books() }.getOrDefault(emptyList()).sortedBy { it.id }
            books.value = list
            val first = list.firstOrNull()
            if (first != null) {
                input.update { it.copy(startBook = first.id, startChapter = 1, endBook = first.id, endChapter = first.chapterCount) }
            }
        }
    }

    // ----- inputs -----------------------------------------------------------------------------------------------

    fun setName(v: String) = input.update { it.copy(name = v.take(60)) }
    fun setSource(v: SourceMode) = input.update { it.copy(source = v) }
    fun toggleBook(id: Int) = input.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }

    /** Selects the whole group, or clears it when it is already fully selected. */
    fun toggleGroup(ids: Set<Int>) = input.update {
        val valid = ids.filter { id -> books.value.any { b -> b.id == id } }.toSet()
        if (valid.isEmpty()) it
        else it.copy(selected = if (it.selected.containsAll(valid)) it.selected - valid else it.selected + valid)
    }

    fun toggleTestament(testament: Testament) = toggleGroup(books.value.filter { it.testament == testament }.map { it.id }.toSet())

    fun setStartBook(id: Int) = input.update { it.copy(startBook = id, startChapter = 1) }
    fun setStartChapter(c: Int) = input.update { it.copy(startChapter = c) }
    fun setEndBook(id: Int) = input.update { it.copy(endBook = id, endChapter = books.value.firstOrNull { b -> b.id == id }?.chapterCount ?: 1) }
    fun setEndChapter(c: Int) = input.update { it.copy(endChapter = c) }
    fun setPace(v: PaceMode) = input.update { it.copy(pace = v) }
    fun setEndDate(d: LocalDate) = input.update { it.copy(endDate = d) }
    fun setPerDay(n: Int) = input.update { it.copy(perDay = n.coerceIn(1, 10)) }
    fun setBalance(b: Balance) = input.update { it.copy(balance = b) }

    // ----- preview ----------------------------------------------------------------------------------------------

    private suspend fun compute(i: BuilderInput, bookList: List<Book>): BuilderPreview {
        return try {
            val chapters = when (i.source) {
                SourceMode.BOOKS -> chaptersOfBooks(bookList, i.selected)
                SourceMode.RANGE -> if (i.endBook < i.startBook || (i.endBook == i.startBook && i.endChapter < i.startChapter)) {
                    return BuilderPreview(issue = "The end of the range comes before the start. Try swapping them.")
                } else chaptersInRange(bookList, i.startBook, i.startChapter, i.endBook, i.endChapter)
            }
            if (chapters.isEmpty()) {
                return BuilderPreview(issue = "Choose at least one book to begin.")
            }
            val fn = minutesFn ?: repo.minutesWeights().also { minutesFn = it }
            val totalMinutes = chapters.sumOf(fn)
            val base = BuilderPreview(chapterCount = chapters.size, totalMinutes = totalMinutes.roundToInt())

            val today = LocalDate.now()
            val days: Int?
            val perDay: Int?
            if (i.pace == PaceMode.DATE) {
                val end = i.endDate ?: return base.copy(issue = "Pick the date you would like to finish by.")
                if (end.isBefore(today)) return base.copy(issue = "That date has already passed - pick today or a day ahead.")
                days = PlanSplitter.daysBetween(today, end)
                perDay = null
            } else {
                days = null
                perDay = i.perDay
            }
            val plan = repo.buildCustom(
                CustomPlanSpec(i.name.trim().ifBlank { BuilderInput.DEFAULT_NAME }, chapters, days, perDay, i.balance),
            )
            if (plan.days.isEmpty()) return base.copy(issue = "We could not build a plan from these choices.")
            val perDayMinutes = (totalMinutes / plan.days.size).roundToInt().coerceAtLeast(1)
            val note = if (days != null && days > chapters.size) {
                "That is more days than chapters, so it becomes one chapter a day."
            } else null
            base.copy(plan = plan, minutesPerDay = perDayMinutes, note = note)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            BuilderPreview(issue = "Something went wrong while building the preview. Please try again.")
        }
    }

    // ----- save -------------------------------------------------------------------------------------------------

    fun save() {
        val plan = state.value.preview.plan ?: return
        if (saving.value) return
        saving.value = true
        val name = input.value.name.trim().ifBlank { BuilderInput.DEFAULT_NAME }
        viewModelScope.launch {
            try {
                val savedPlan = repo.saveCustom(plan.copy(name = name))
                savedEvents.send(savedPlan.id)
            } finally {
                saving.value = false
            }
        }
    }
}
