package app.word.feature.notes

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.Bookmark
import app.word.core.data.Highlight
import app.word.core.data.Note
import app.word.core.data.UserRepository
import app.word.core.data.VaultSettingsRepository
import app.word.core.data.backup.BackupService
import app.word.core.data.vault.VaultSyncScheduler
import app.word.core.database.user.TagCount
import app.word.core.markdown.RefText
import app.word.core.model.Book
import app.word.core.model.NoteKind
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import app.word.core.model.HighlightColor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

enum class NotesFilter(val label: String) {
    ALL("All"), VERSE("Verse"), CHAPTER("Chapter"), BOOK("Books"), FREE("Free"), DAILY("Daily"), PLAN("Plan"),
    BOOKMARKS("Bookmarks"), HIGHLIGHTS("Highlights");

    val kind: NoteKind?
        get() = when (this) {
            VERSE -> NoteKind.VERSE
            CHAPTER -> NoteKind.CHAPTER
            BOOK -> NoteKind.BOOK
            FREE -> NoteKind.FREE
            DAILY -> NoteKind.DAY
            PLAN -> NoteKind.PLAN
            else -> null
        }
    val showsNotes get() = this != BOOKMARKS && this != HIGHLIGHTS
}

/** Highlights of one book, for the grouped Highlights view. */
data class BookHighlights(val book: Int, val name: String, val items: List<Highlight>)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotesViewModel @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
    private val vault: VaultSettingsRepository,
    private val scheduler: VaultSyncScheduler,
    private val backup: BackupService,
) : ViewModel() {

    val query = MutableStateFlow("")
    val filter = MutableStateFlow(NotesFilter.ALL)
    val tag = MutableStateFlow<String?>(null)

    val books: StateFlow<List<Book>> = kotlinx.coroutines.flow.flow { emit(bible.books()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val parser: StateFlow<ReferenceParser?> = books.map { if (it.isEmpty()) null else ReferenceParser(ReferenceParser.aliasMap(it)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val notes: StateFlow<List<Note>> = combine(query.debounce(200), filter, tag) { q, f, t -> Triple(q, f, t) }
        .flatMapLatest { (q, f, t) ->
            if (f.showsNotes) users.observeNotes(q, f.kind, t) else kotlinx.coroutines.flow.flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<TagCount>> = users.tags.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<Bookmark>> =
        users.bookmarks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val highlightsByBook: StateFlow<List<BookHighlights>> = combine(users.highlights, books) { list, books ->
        val names = books.associate { it.id to it.name }
        list.groupBy { VerseId(it.start).book }.toSortedMap().map { (book, items) ->
            BookHighlights(book, names[book] ?: "Book $book", items.sortedBy { it.start })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val vaultConfigured: StateFlow<Boolean> = vault.settings.map { it.configured }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val snippets = ConcurrentHashMap<Pair<Int, Int>, String>()

    fun refLabel(start: Int, end: Int?): String {
        val names = books.value.associate { it.id to it.name }
        return RefText.label(start, end) { names[it] ?: "Book $it" }
    }

    /** Verse text for a range (cached, capped by the repository). */
    suspend fun snippet(start: Int, end: Int): String =
        snippets[start to end] ?: bible.snippet(VerseId(start), VerseId(end)).text.also { snippets[start to end] = it }

    fun colorOf(h: Highlight): HighlightColor = h.color

    fun removeBookmark(b: Bookmark) = viewModelScope.launch { users.removeBookmark(b.verseId) }

    fun clearHighlight(h: Highlight) = viewModelScope.launch {
        users.setHighlight((h.start..h.end).map { VerseId(it) }.take(500), null)
    }

    fun deleteNote(id: String) = viewModelScope.launch { users.deleteNote(id) }

    fun exportZip(uri: Uri) {
        viewModelScope.launch {
            _messages.send(
                try { "Exported ${backup.exportZip(uri)} files" } catch (e: Exception) { "Export failed: ${e.message}" },
            )
        }
    }

    fun syncNow() {
        scheduler.syncNow()
        _messages.trySend("Sync scheduled")
    }
}
