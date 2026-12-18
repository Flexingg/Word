package app.word.feature.memory

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.CatechismRepository
import app.word.core.data.MemoryCard
import app.word.core.data.MemoryRepository
import app.word.core.data.MemoryVerse
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class DeckUiState(
    val loaded: Boolean = false,
    val items: List<DeckItem> = emptyList(),
    val visible: List<DeckItem> = emptyList(),
    val counts: Deck.Counts = Deck.Counts(0, 0, 0, 0),
    val now: Long = 0,
)

@HiltViewModel
class MemoryDeckViewModel @Inject constructor(
    private val repo: MemoryRepository,
    catechismRepo: CatechismRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val retention = MutableStateFlow("")
    fun refreshRetention() { viewModelScope.launch { retention.value = repo.weeklyRecall() } }
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(DeckFilter.ALL)

    private val verses = HashMap<String, MemoryVerse>()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Fires every minute so "due in 5m" and the Due filter keep up with the clock. */
    private val ticks = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }

    private val items = repo.verseCards.map { cards -> cards.map { DeckItem(it, verse(it)) } }

    /** The catechisms, for the section above the verses. */
    val catechisms: StateFlow<List<CatechismRow>> = catechismRepo.rowsFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<DeckUiState> = combine(items, query, filter, ticks) { all, q, f, now ->
        DeckUiState(true, all, Deck.visible(all, f, q, now), Deck.counts(all.map { it.card }, now), now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeckUiState())

    /** A card's verse never changes, so each is looked up once. */
    private suspend fun verse(card: MemoryCard): MemoryVerse = verses[card.id] ?: repo.verse(card).also { verses[card.id] = it }

    fun delete(id: String) = viewModelScope.launch {
        repo.delete(id)
        _messages.send("Removed from memory verses")
    }

    fun resetProgress(id: String) = viewModelScope.launch {
        repo.resetProgress(id)
        _messages.send("Progress reset")
    }

    /** Writes the deck as CSV to [uri] (picked with the system file dialog). */
    fun exportCsv(uri: Uri) = viewModelScope.launch {
        val message = try {
            val csv = repo.exportCsv()
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            }
            "Exported the deck as CSV"
        } catch (e: Exception) {
            "Could not export: ${e.message ?: "unknown error"}"
        }
        _messages.send(message)
    }
}
