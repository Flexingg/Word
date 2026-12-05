package app.word.feature.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.markdown.WikiGraph
import app.word.core.markdown.WikiIndex
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Which wiki page the screen shows; matches the `page` argument of the wiki destination. */
enum class WikiPage { HOME, TOPIC, TAG, GRAPH;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: HOME }
}

/** The graph page's data: what to draw and the toggles that shape it. */
data class GraphUi(val graph: WikiGraph? = null, val loaded: Boolean = false)

/**
 * State of the wiki pages (home, topic, tag, graph). The page and its argument come from the navigation arguments:
 * `topic` and `tag` carry a name, `graph` carries a note id for a local graph (none for the whole wiki).
 */
@HiltViewModel
class WikiViewModel @Inject constructor(
    wiki: WikiSource,
    handle: SavedStateHandle,
) : ViewModel() {

    val page: WikiPage = WikiPage.of(handle["page"])
    val arg: String? = handle["arg"]

    val index: StateFlow<WikiIndex> = wiki.index.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WikiIndex.EMPTY)

    val bookNames: StateFlow<Map<Int, String>> = flow { emit(wiki.bookNames()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // ----- home -------------------------------------------------------------------------------------------------

    val query = MutableStateFlow("")
    val homeTab = MutableStateFlow(HomeTab.TOPICS)

    // ----- graph ------------------------------------------------------------------------------------------------

    val includeBooks = MutableStateFlow(false)
    val includeOrphans = MutableStateFlow(false)

    /** Hops shown around the note of a local graph (1 or 2). */
    val depth = MutableStateFlow(1)

    val graph: StateFlow<GraphUi> = combine(index, bookNames, includeBooks, includeOrphans, depth) { idx, names, books, orphans, d ->
        val local = page == WikiPage.GRAPH && arg != null
        val full = WikiGraph.build(idx, { names[it] ?: "Book $it" }, includeBooks = books, includeOrphans = orphans || local)
        GraphUi(if (local) full.local("n:$arg", d) else full, loaded = true)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GraphUi())
}

enum class HomeTab(val label: String) { TOPICS("Topics"), TAGS("Tags"), RECENT("Recent") }
