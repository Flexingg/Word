package app.word.feature.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.model.LexiconEntry
import app.word.core.model.StrongsCode
import app.word.core.model.VerseId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OccurrenceRow(val verseId: VerseId, val label: String, val text: String, val highlights: List<IntRange>)

data class LexiconUiState(
    /** Null when no entry is open (sheet hidden). */
    val strongs: String? = null,
    val loading: Boolean = false,
    val entry: LexiconEntry? = null,
    val count: Int = 0,
    val showOccurrences: Boolean = false,
    val occurrences: List<OccurrenceRow> = emptyList(),
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val canGoBack: Boolean = false,
)

/** Drives the lexicon bottom sheet (reader) and the full-screen Lexicon route. */
@HiltViewModel
class LexiconViewModel @Inject constructor(
    private val bible: BibleRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(LexiconUiState())
    val state: StateFlow<LexiconUiState> = _state.asStateFlow()

    private val history = ArrayList<String>()
    private var pageJob: Job? = null
    private var names: Map<Int, String> = emptyMap()

    init {
        val arg: String? = handle["strongs"]
        arg?.let { open(it) }
    }

    /** Opens [strongs] fresh (clears history), e.g. from a word tap. */
    fun open(strongs: String) {
        history.clear()
        push(strongs)
    }

    /** Follows a `[[G906]]` link, keeping the previous entry on the back stack. */
    fun openLink(strongs: String) = push(strongs)

    private fun push(raw: String) {
        val code = StrongsCode.parse(raw) ?: raw.uppercase()
        history += code
        load(code)
    }

    private fun load(code: String) {
        pageJob?.cancel()
        _state.update {
            LexiconUiState(strongs = code, loading = true, canGoBack = history.size > 1)
        }
        viewModelScope.launch {
            val entry = bible.lexicon(code)
            val count = bible.occurrenceCount(code)
            _state.update { if (it.strongs == code) it.copy(loading = false, entry = entry, count = count) else it }
        }
    }

    fun showOccurrences() {
        val s = _state.value
        val code = s.strongs ?: return
        _state.update { it.copy(showOccurrences = true) }
        if (s.occurrences.isEmpty()) loadMore(code)
    }

    fun loadMore() {
        val s = _state.value
        val code = s.strongs ?: return
        if (s.loadingMore || s.endReached) return
        loadMore(code)
    }

    private fun loadMore(code: String) {
        _state.update { it.copy(loadingMore = true) }
        pageJob = viewModelScope.launch {
            if (names.isEmpty()) names = bible.books().associate { it.id to it.name }
            val offset = _state.value.occurrences.size
            val page = bible.occurrences(code, PAGE, offset).map {
                OccurrenceRow(it.verseId, "${names[it.verseId.book]} ${it.verseId.chapter}:${it.verseId.verse}", it.text, it.highlights)
            }
            _state.update {
                if (it.strongs != code) it
                else it.copy(occurrences = it.occurrences + page, loadingMore = false, endReached = page.size < PAGE)
            }
        }
    }

    /** Back inside the sheet: occurrences -> entry -> previous entry. Returns false when nothing to go back to. */
    fun back(): Boolean {
        val s = _state.value
        if (s.showOccurrences) {
            _state.update { it.copy(showOccurrences = false) }
            return true
        }
        if (history.size > 1) {
            history.removeAt(history.lastIndex)
            load(history.last())
            return true
        }
        return false
    }

    fun close() {
        pageJob?.cancel()
        history.clear()
        _state.value = LexiconUiState()
    }

    private companion object {
        const val PAGE = 40
    }
}
