package app.word.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.LexiconHit
import app.word.core.data.LexiconSearchIndex
import app.word.core.data.MarkHit
import app.word.core.data.Note
import app.word.core.data.RecentSearchesRepository
import app.word.core.data.SearchScope
import app.word.core.data.UserRepository
import app.word.core.model.BibleRef
import app.word.core.model.Book
import app.word.core.model.ReferenceFormatter
import app.word.core.model.ReferenceParser
import app.word.core.model.StrongsCode
import app.word.core.model.VerseId
import app.word.core.modules.BookSearchHit
import app.word.core.modules.ModuleRepository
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ScopeFilter { ALL, OT, NT, BOOK, LAW, HISTORY, POETRY, PROPHETS, GOSPELS, LETTERS }

enum class SearchDomain(val label: String) {
    ALL("All"),
    VERSES("Verses"),
    BOOKS("Books"),
    NOTES("Notes"),
    MARKS("Marks"),
    WORDS("Words"),
}

data class RefSuggestion(val label: String, val ref: BibleRef)

data class StrongsHeader(val code: String, val lemma: String, val translit: String, val count: Int)

data class ResultRow(val verseId: VerseId, val label: String, val text: String, val matches: List<IntRange>)

data class SearchUiState(
    val query: String = "",
    val domain: SearchDomain = SearchDomain.ALL,
    val detail: String = "",
    val filter: ScopeFilter = ScopeFilter.ALL,
    val book: Book? = null,
    val books: List<Book> = emptyList(),
    val reference: RefSuggestion? = null,
    val strongs: StrongsHeader? = null,
    val results: List<ResultRow> = emptyList(),
    val lexiconHits: List<LexiconHit> = emptyList(),
    val noteHits: List<Note> = emptyList(),
    val markHits: List<MarkHit> = emptyList(),
    val bookHits: List<BookSearchHit> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val loading: Boolean = false,
    val endReached: Boolean = false,
    /** True once a (debounced) query has produced a result page, so "no results" is not shown while typing. */
    val searched: Boolean = false,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val bible: BibleRepository,
    private val lexiconSearchIndex: LexiconSearchIndex,
    private val recentSearchesRepo: RecentSearchesRepository,
    private val userRepo: UserRepository,
    private val modules: ModuleRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState(query = handle.get<String>("query").orEmpty()))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var parser: ReferenceParser? = null
    private var names: Map<Int, String> = emptyMap()
    private var pageJob: Job? = null
    private val queryFlow = MutableStateFlow(_state.value.query)
    private val scopeFlow = MutableStateFlow(SearchScope.ALL)
    private val detail = MutableStateFlow("")
    fun setDetail(value: String) {
        detail.value = value
        _state.update { it.copy(detail = value) }
    }
    private val domainFlow = MutableStateFlow(SearchDomain.ALL)

    init {
        viewModelScope.launch {
            val books = bible.books()
            names = books.associate { it.id to it.name }
            parser = bible.referenceParser()
            _state.update { it.copy(books = books) }
            updateReference(_state.value.query)
        }
        viewModelScope.launch {
            recentSearchesRepo.recent.collect { recents ->
                _state.update { it.copy(recentSearches = recents) }
            }
        }
        viewModelScope.launch {
            combine(queryFlow.debounce(DEBOUNCE_MS), scopeFlow, domainFlow, detail) { q, s, d, _ -> Triple(q, s, d) }
                .collectLatest { (q, scope, domain) -> runSearch(q, scope, domain) }
        }
    }

    fun onQueryChange(q: String) {
        if (q == queryFlow.value) return
        pageJob?.cancel()
        _state.update { it.copy(query = q, loading = q.isNotBlank()) }
        updateReference(q)
        queryFlow.value = q
    }

    fun setDomain(domain: SearchDomain) {
        setDetail("")
        _state.update { it.copy(domain = domain) }
        domainFlow.value = domain
    }

    fun setFilter(filter: ScopeFilter, book: Book? = null) {
        _state.update { it.copy(filter = filter, book = if (filter == ScopeFilter.BOOK) book else null) }
        scopeFlow.value = when (filter) {
            ScopeFilter.ALL -> SearchScope.ALL
            ScopeFilter.OT -> SearchScope.OT
            ScopeFilter.NT -> SearchScope.NT
            ScopeFilter.LAW -> SearchScope(1, 5)
            ScopeFilter.HISTORY -> SearchScope(6, 17)
            ScopeFilter.POETRY -> SearchScope(18, 22)
            ScopeFilter.PROPHETS -> SearchScope(23, 39)
            ScopeFilter.GOSPELS -> SearchScope(40, 43)
            ScopeFilter.LETTERS -> SearchScope(45, 65)
            ScopeFilter.BOOK -> SearchScope.book(book?.id ?: 1)
        }
    }

    fun recordSearch(q: String) {
        val trimmed = q.trim()
        if (trimmed.isNotBlank()) {
            viewModelScope.launch {
                recentSearchesRepo.record(trimmed)
            }
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            recentSearchesRepo.clear()
        }
    }

    fun onRecentSelected(q: String) {
        onQueryChange(q)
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

    private suspend fun runSearch(raw: String, scope: SearchScope, domain: SearchDomain) {
        val q = raw.trim()
        if (q.isEmpty()) {
            val recents = recentSearchesRepo.recent.first()
            _state.update {
                it.copy(
                    results = emptyList(),
                    lexiconHits = emptyList(),
                    noteHits = emptyList(),
                    markHits = emptyList(),
                    bookHits = emptyList(),
                    recentSearches = recents,
                    strongs = null,
                    loading = false,
                    endReached = true,
                    searched = false,
                )
            }
            return
        }
        _state.update { it.copy(loading = true) }
        pageJob?.cancel()
        pageJob = null

        val runVerses = domain == SearchDomain.ALL || domain == SearchDomain.VERSES
        val runBooks = domain == SearchDomain.ALL || domain == SearchDomain.BOOKS
        val runWords = domain == SearchDomain.ALL || domain == SearchDomain.WORDS
        val runNotes = domain == SearchDomain.ALL || domain == SearchDomain.NOTES
        val runMarks = domain == SearchDomain.ALL || domain == SearchDomain.MARKS

        val code = StrongsCode.parse(q)
        val (header, verseResults) = if (runVerses) {
            if (code != null) {
                val entry = bible.lexicon(code)
                val count = bible.occurrenceCount(code, scope)
                val h = StrongsHeader(code, entry?.lemma.orEmpty(), entry?.translit.orEmpty(), count)
                val page = bible.occurrences(code, PAGE, 0, scope).map { ResultRow(it.verseId, label(it.verseId), it.text, it.highlights) }
                h to page
            } else {
                val page = bible.search(q, scope, PAGE, 0).map { ResultRow(it.verseId, label(it.verseId), it.text, it.matches) }
                null to page
            }
        } else {
            null to emptyList()
        }

        val bookHits = if (runBooks) {
            modules.searchBooks(q, limit = if (domain == SearchDomain.ALL) 3 else 50)
        } else {
            emptyList()
        }

        var lexiconHits = if (runWords) {
            lexiconSearchIndex.search(q, limit = if (domain == SearchDomain.ALL) 3 else 30)
        } else {
            emptyList()
        }
        if (runWords && code != null && lexiconHits.none { it.strongs.equals(code, ignoreCase = true) }) {
            val entry = bible.lexicon(code)
            if (entry != null) {
                lexiconHits = listOf(LexiconHit(entry.strongs, entry.lemma, entry.translit)) + lexiconHits
            }
        }

        val noteHits = if (runNotes) {
            userRepo.observeNotes(query = q, kind = app.word.core.model.NoteKind.entries.find { it.name == detail.value }).first().take(if (domain == SearchDomain.ALL) 3 else 50)
        } else {
            emptyList()
        }

        val markHits = if (runMarks) {
            userRepo.searchMarks(q, scope.minBook, scope.maxBook).filter { detail.value.isBlank() || it.kind.name == detail.value }.take(if (domain == SearchDomain.ALL) 3 else 50)
        } else {
            emptyList()
        }

        if (queryFlow.value.trim() != q) return
        _state.update {
            it.copy(
                strongs = header,
                results = verseResults,
                lexiconHits = lexiconHits,
                noteHits = noteHits,
                markHits = markHits,
                bookHits = bookHits,
                loading = false,
                endReached = verseResults.size < PAGE,
                searched = true,
            )
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.endReached || s.query.isBlank() || pageJob?.isActive == true) return
        if (s.domain != SearchDomain.ALL && s.domain != SearchDomain.VERSES) return
        _state.update { it.copy(loading = true) }
        val offset = s.results.size
        val q = s.query.trim()
        val scope = scopeFlow.value
        pageJob = viewModelScope.launch {
            val code = StrongsCode.parse(q)
            val page = if (code != null) {
                bible.occurrences(code, PAGE, offset, scope).map { ResultRow(it.verseId, label(it.verseId), it.text, it.highlights) }
            } else {
                bible.search(q, scope, PAGE, offset).map { ResultRow(it.verseId, label(it.verseId), it.text, it.matches) }
            }
            _state.update {
                if (it.query.trim() != q) it
                else it.copy(results = it.results + page, loading = false, endReached = page.size < PAGE)
            }
        }
    }

    fun refLabel(start: VerseId, end: VerseId = start): String {
        val bName = names[start.book] ?: return "${start.book} ${start.chapter}:${start.verse}"
        return if (start == end || start.value == end.value) {
            ReferenceFormatter.format(bName, start.chapter, start.verse)
        } else if (start.book == end.book && start.chapter == end.chapter) {
            ReferenceFormatter.format(bName, start.chapter, start.verse, end.verse)
        } else {
            ReferenceFormatter.format(bName, start.chapter, start.verse)
        }
    }

    private fun label(id: VerseId) = "${names[id.book] ?: "?"} ${id.chapter}:${id.verse}"

    private companion object {
        const val PAGE = 40
        const val DEBOUNCE_MS = 250L
    }
}
