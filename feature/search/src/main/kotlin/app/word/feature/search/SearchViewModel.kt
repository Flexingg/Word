package app.word.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.SearchScope
import app.word.core.model.Book
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceFormatter
import app.word.core.model.ReferenceParser
import app.word.core.model.StrongsCode
import app.word.core.model.VerseId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ScopeFilter { ALL, OT, NT, BOOK }

data class RefSuggestion(val label: String, val ref: BibleRef)

data class StrongsHeader(val code: String, val lemma: String, val translit: String, val count: Int)

data class ResultRow(val verseId: VerseId, val label: String, val text: String, val matches: List<IntRange>)

data class SearchUiState(
    val query: String = "",
    val filter: ScopeFilter = ScopeFilter.ALL,
    val book: Book? = null,
    val books: List<Book> = emptyList(),
    val reference: RefSuggestion? = null,
    val strongs: StrongsHeader? = null,
    val results: List<ResultRow> = emptyList(),
    val loading: Boolean = false,
    val endReached: Boolean = false,
    /** True once a (debounced) query has produced a result page, so "no results" is not shown while typing. */
    val searched: Boolean = false,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val bible: BibleRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState(query = handle.get<String>("query").orEmpty()))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var parser: ReferenceParser? = null
    private var names: Map<Int, String> = emptyMap()
    private var pageJob: Job? = null
    private val queryFlow = MutableStateFlow(_state.value.query)
    private val scopeFlow = MutableStateFlow(SearchScope.ALL)

    init {
        viewModelScope.launch {
            val books = bible.books()
            names = books.associate { it.id to it.name }
            parser = bible.referenceParser()
            _state.update { it.copy(books = books) }
            updateReference(_state.value.query)
        }
        viewModelScope.launch {
            combine(queryFlow.debounce(DEBOUNCE_MS), scopeFlow) { q, s -> q to s }
                .collectLatest { (q, scope) -> runSearch(q, scope) }
        }
    }

    fun onQueryChange(q: String) {
        _state.update { it.copy(query = q, loading = q.isNotBlank()) }
        updateReference(q)
        queryFlow.value = q
    }

    fun setFilter(filter: ScopeFilter, book: Book? = null) {
        _state.update { it.copy(filter = filter, book = if (filter == ScopeFilter.BOOK) book else null) }
        scopeFlow.value = when (filter) {
            ScopeFilter.ALL -> SearchScope.ALL
            ScopeFilter.OT -> SearchScope.OT
            ScopeFilter.NT -> SearchScope.NT
            ScopeFilter.BOOK -> SearchScope.book(book?.id ?: 1)
        }
    }

    private fun updateReference(q: String) {
        val ref = parser?.parse(q)
        val suggestion = ref?.let { r ->
            val name = names[r.book] ?: return@let null
            RefSuggestion(
                "Go to " + ReferenceFormatter.format(name, r.chapter, r.verseStart, r.verseEnd), r,
            )
        }
        _state.update { it.copy(reference = suggestion) }
    }

    private suspend fun runSearch(raw: String, scope: SearchScope) {
        val q = raw.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(results = emptyList(), strongs = null, loading = false, endReached = true, searched = false) }
            return
        }
        _state.update { it.copy(loading = true) }
        val code = StrongsCode.parse(q)
        if (code != null) {
            val entry = bible.lexicon(code)
            val count = bible.occurrenceCount(code)
            val header = StrongsHeader(code, entry?.lemma.orEmpty(), entry?.translit.orEmpty(), count)
            val page = bible.occurrences(code, PAGE, 0).map { ResultRow(it.verseId, label(it.verseId), it.text, it.highlights) }
            _state.update { it.copy(strongs = header, results = page, loading = false, endReached = page.size < PAGE, searched = true) }
        } else {
            val page = bible.search(q, scope, PAGE, 0).map { ResultRow(it.verseId, label(it.verseId), it.text, it.matches) }
            _state.update { it.copy(strongs = null, results = page, loading = false, endReached = page.size < PAGE, searched = true) }
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.endReached || s.query.isBlank() || pageJob?.isActive == true) return
        _state.update { it.copy(loading = true) }
        val offset = s.results.size
        val q = s.query.trim()
        val scope = scopeFlow.value
        pageJob = viewModelScope.launch {
            val code = StrongsCode.parse(q)
            val page = if (code != null) {
                bible.occurrences(code, PAGE, offset).map { ResultRow(it.verseId, label(it.verseId), it.text, it.highlights) }
            } else {
                bible.search(q, scope, PAGE, offset).map { ResultRow(it.verseId, label(it.verseId), it.text, it.matches) }
            }
            _state.update {
                if (it.query.trim() != q) it
                else it.copy(results = it.results + page, loading = false, endReached = page.size < PAGE)
            }
        }
    }

    private fun label(id: VerseId) = "${names[id.book] ?: "?"} ${id.chapter}:${id.verse}"

    private companion object {
        const val PAGE = 40
        const val DEBOUNCE_MS = 250L
    }
}
