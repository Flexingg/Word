package app.word.feature.memory

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.Catechism
import app.word.core.data.CatechismImportResult
import app.word.core.data.CatechismProgress
import app.word.core.data.CatechismRepository
import app.word.core.data.MemoryCard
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

/** One catechism in a list, with how far along the user is. */
data class CatechismRow(val catechism: Catechism, val progress: CatechismProgress)

/** Every catechism with its progress, kept current as cards change. */
internal fun CatechismRepository.rowsFlow() = combine(catechisms, allCards()) { list, cards ->
    list.map { c -> CatechismRow(c, progress(c, cards.filter { it.catechismId == c.id }.associateBy { it.itemId.orEmpty() })) }
}

/** Reads and writes the text files of the import and export buttons. */
internal class CatechismFiles(private val context: Context) {
    suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        require(bytes.size <= MAX_BYTES) { "That file is too big to be a catechism" }
        String(bytes, Charsets.UTF_8)
    }

    suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** The file's display name without its extension, for a title when the file has none. */
    suspend fun title(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.')?.replace('_', ' ')?.replace('-', ' ')?.trim()?.takeIf { it.isNotEmpty() } else null
            }
        }.getOrNull()
    }

    private companion object { const val MAX_BYTES = 2_000_000 }
}

internal fun importMessage(r: CatechismImportResult): String = when {
    r.found == 0 -> "No questions found in that file. Use \"## 1. Question\" headings with the answer below."
    r.created -> "Imported ${r.found} ${if (r.found == 1) "question" else "questions"}"
    r.added + r.updated == 0 -> "Nothing changed: all ${r.found} questions were already here"
    else -> "Updated ${r.updated}, added ${r.added} (${r.found} in the file)"
}

/** The catechism list: also the section in the Memory screen. */
@HiltViewModel
class CatechismListViewModel @Inject constructor(
    private val repo: CatechismRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val files = CatechismFiles(context)

    val rows: StateFlow<List<CatechismRow>?> = repo.rowsFlow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _opened = Channel<String>(Channel.BUFFERED)
    /** Ids of catechisms just created or imported, to open. */
    val opened = _opened.receiveAsFlow()

    fun create(title: String, description: String) {
        if (title.isBlank()) return
        viewModelScope.launch { _opened.send(repo.create(title, description)) }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            try {
                val r = repo.importMarkdown(files.read(uri), fallbackTitle = files.title(uri) ?: "Imported catechism")
                _messages.send(importMessage(r))
                if (r.created && r.catechismId != null) _opened.send(r.catechismId!!)
            } catch (e: Exception) {
                _messages.send("Could not import: ${e.message ?: "unknown error"}")
            }
        }
    }
}

data class CatechismDetailState(
    val loaded: Boolean = false,
    val catechism: Catechism? = null,
    val cards: Map<String, MemoryCard> = emptyMap(),
    val progress: CatechismProgress = CatechismProgress(0, 0, 0),
    val now: Long = 0,
)

/** One catechism: its items, editing, memorizing, import and export. */
@HiltViewModel
class CatechismDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CatechismRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    val id: String = checkNotNull(handle["catechismId"])
    private val files = CatechismFiles(context)
    private val ticks = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }

    val state: StateFlow<CatechismDetailState> = combine(repo.observe(id), repo.cardsOf(id), ticks) { c, cards, now ->
        CatechismDetailState(true, c, cards, c?.let { repo.progress(it, cards) } ?: CatechismProgress(0, 0, 0), now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CatechismDetailState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Set once the catechism is deleted, so the screen can leave. */
    val deleted = MutableStateFlow(false)

    private fun say(text: String) = viewModelScope.launch { _messages.send(text) }

    fun rename(title: String, description: String) { if (title.isNotBlank()) viewModelScope.launch { repo.update(id, title, description) } }

    fun saveItem(itemId: String?, number: Int, question: String, answer: String) {
        if (question.isBlank()) return
        viewModelScope.launch { if (repo.saveItem(id, itemId, number, question, answer) == null) _messages.send("A catechism can have at most 500 questions") }
    }

    suspend fun nextNumber(): Int = repo.nextNumber(id)

    fun deleteItem(itemId: String) { viewModelScope.launch { repo.deleteItem(id, itemId) } }

    fun memorizeAll() {
        viewModelScope.launch {
            val n = repo.memorizeAll(id)
            _messages.send(if (n == 0) "Every question is already being memorized" else "Memorizing $n ${if (n == 1) "question" else "questions"}")
        }
    }

    fun memorizeItem(itemId: String) { viewModelScope.launch { repo.memorizeItem(id, itemId) } }
    fun forgetItem(itemId: String) { viewModelScope.launch { repo.forgetItem(id, itemId) } }

    fun delete() { viewModelScope.launch { repo.delete(id); deleted.value = true } }

    fun export(uri: Uri) {
        viewModelScope.launch {
            try {
                files.write(uri, repo.exportMarkdown(id) ?: return@launch)
                _messages.send("Exported as Markdown")
            } catch (e: Exception) { _messages.send("Could not export: ${e.message ?: "unknown error"}") }
        }
    }

    /** Re-import: questions are matched by number, changed ones are updated and keep their review history. */
    fun importInto(uri: Uri) {
        viewModelScope.launch {
            try { _messages.send(importMessage(repo.importMarkdown(files.read(uri), into = id))) }
            catch (e: Exception) { _messages.send("Could not import: ${e.message ?: "unknown error"}") }
        }
    }
}

data class ReciteUi(
    val loaded: Boolean = false,
    val title: String = "",
    val session: ReciteSession = ReciteSession(emptyList()),
    /** Every question of the catechism, for "Recite again" after a run over only the missed ones. */
    val all: List<app.word.core.data.CatechismItem> = emptyList(),
)

/** Recite mode: through the questions in order, reveal, right or wrong. A wrong answer is a Hard review of the item's card. */
@HiltViewModel
class CatechismReciteViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CatechismRepository,
) : ViewModel() {
    private val id: String = checkNotNull(handle["catechismId"])
    private val _state = MutableStateFlow(ReciteUi())
    val state: StateFlow<ReciteUi> = _state

    init {
        viewModelScope.launch {
            val c = repo.get(id)
            _state.value = if (c == null) ReciteUi(true) else ReciteUi(true, c.title, ReciteSession.of(c.items), c.items)
        }
    }

    fun reveal() { _state.value = _state.value.let { it.copy(session = it.session.reveal()) } }

    fun mark(right: Boolean) {
        val s = _state.value.session
        val item = s.current ?: return
        if (!s.revealed) return
        _state.value = _state.value.let { it.copy(session = it.session.mark(right)) }
        viewModelScope.launch { repo.rateRecite(id, item.id, right) }
    }

    fun again() { _state.value = _state.value.let { it.copy(session = ReciteSession.of(it.all)) } }
    fun retryMissed() { _state.value = _state.value.let { it.copy(session = it.session.retryMissed()) } }
}
