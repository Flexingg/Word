package app.word.feature.prayer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Circle
import app.word.core.circles.CirclesRepository
import app.word.core.data.BibleRepository
import app.word.core.data.Prayer
import app.word.core.data.PrayerGroup
import app.word.core.data.PrayerPassage
import app.word.core.data.PrayerPerson
import app.word.core.data.PrayerReminder
import app.word.core.data.PrayerRepository
import app.word.core.markdown.RefText
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import app.word.core.model.chapterAnchor
import app.word.core.model.prayer.ReminderRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** What the user is typing; saved to the database a moment after they stop. */
data class PrayerForm(
    val title: String = "",
    val details: String = "",
    val personId: String? = null,
    val groupId: String? = null,
)

data class PrayerEditorState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val form: PrayerForm = PrayerForm(),
    /** The stored prayer (passages, reminders, answer, prayed count); null until first saved. */
    val saved: Prayer? = null,
    val people: List<PrayerPerson> = emptyList(),
    val groups: List<PrayerGroup> = emptyList(),
) {
    val who: PrayerFor
        get() = when {
            form.personId != null -> people.firstOrNull { it.id == form.personId }?.let { PrayerFor.Person(it) } ?: PrayerFor.Unknown
            form.groupId != null -> groups.firstOrNull { it.id == form.groupId }?.let { PrayerFor.Group(it) } ?: PrayerFor.Unknown
            else -> PrayerFor.Me
        }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class PrayerEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: PrayerRepository,
    private val bible: BibleRepository,
    private val circlesRepo: CirclesRepository,
) : ViewModel() {
    private val existingId: String? = handle.get<String>("prayerId")
    val id: String = existingId ?: handle.get<String>("newId") ?: repo.newId().also { handle["newId"] = it }

    private val form = MutableStateFlow(
        PrayerForm(personId = handle.get<String>("personId"), groupId = handle.get<String>("groupId").takeIf { handle.get<String>("personId") == null }),
    )
    private val loaded = MutableStateFlow(existingId == null)
    private val missing = MutableStateFlow(false)
    private var persisted = existingId != null
    private var dirty = false
    private var deleted = false

    val state: StateFlow<PrayerEditorState> = combine(
        combine(form, loaded, missing) { f, l, m -> Triple(f, l, m) },
        repo.observePrayer(id),
        repo.people,
        repo.groups,
    ) { (f, l, m), saved, people, groups ->
        PrayerEditorState(l, m, f, saved, people, groups)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PrayerEditorState())

    private val parser: StateFlow<ReferenceParser?> = flow { emit(bible.referenceParser()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val bookNames: StateFlow<Map<Int, String>> = flow { emit(bible.books().associate { it.id to it.name }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val snippets = ConcurrentHashMap<PrayerPassage, String>()

    /** The circles this prayer can be shared to (empty when signed out or in the foss build). */
    val shareTargets: StateFlow<List<Circle>> = (if (circlesRepo.available) circlesRepo.circles else kotlinx.coroutines.flow.flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Share to circle…": copies the saved prayer into [circle], linked back by its id. */
    fun shareToCircle(circle: Circle) {
        flush()
        viewModelScope.launch {
            circlesRepo.sharePersonalPrayer(circle.id, id)
                .onSuccess { _messages.send("Shared to ${circle.name}") }
                .onFailure { _messages.send(it.message ?: "Couldn't share") }
        }
    }

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        if (existingId != null) {
            viewModelScope.launch {
                val p = repo.prayer(existingId)
                if (p == null) missing.value = true
                else form.value = PrayerForm(p.title, p.details, p.personId, p.groupId)
                loaded.value = true
                // Only edits after loading are autosaved.
                form.drop(1).debounce(600).collect { persist() }
            }
        } else {
            viewModelScope.launch { form.drop(1).debounce(600).collect { persist() } }
        }
    }

    // ----- the request ---------------------------------------------------------------------------------------------

    fun setTitle(t: String) = edit { it.copy(title = t) }
    fun setDetails(t: String) = edit { it.copy(details = t) }
    fun setForMe() = edit { it.copy(personId = null, groupId = null) }
    fun setPerson(id: String) = edit { it.copy(personId = id, groupId = null) }
    fun setGroup(id: String) = edit { it.copy(personId = null, groupId = id) }

    private fun edit(change: (PrayerForm) -> PrayerForm) {
        dirty = true
        form.value = change(form.value)
    }

    private suspend fun persist() {
        if (deleted || !loaded.value || missing.value) return
        val f = form.value
        if (f.title.isBlank()) return // never store an untitled prayer (an existing one keeps its old title)
        dirty = false
        repo.savePrayer(id, f.title, f.details, f.personId, f.groupId)
        persisted = true
    }

    /** Saves now, independent of the screen (back press, app stop). */
    fun flush() {
        if (!dirty || deleted || missing.value) return
        val f = form.value
        if (f.title.isBlank()) return
        dirty = false
        persisted = true
        repo.detached { savePrayer(id, f.title, f.details, f.personId, f.groupId) }
    }

    override fun onCleared() = flush()

    /** Makes sure the row exists before linking things to it; false (with a hint) while it has no title. */
    private suspend fun ensureSaved(): Boolean {
        if (form.value.title.isBlank()) {
            _messages.send("Write what you're praying for first")
            return false
        }
        if (dirty || !persisted) persist()
        return true
    }

    fun delete() {
        deleted = true
        dirty = false
        if (persisted) repo.detached { deletePrayer(id) }
    }

    fun prayed() = viewModelScope.launch {
        if (ensureSaved()) {
            repo.markPrayed(id)
            _messages.send("Prayed")
        }
    }

    fun markAnswered(note: String, date: LocalDate) = viewModelScope.launch {
        if (ensureSaved()) repo.markAnswered(id, note, date)
    }

    fun reopen() = viewModelScope.launch { repo.reopen(id) }

    // ----- people and groups ---------------------------------------------------------------------------------------

    fun addPerson(name: String, note: String, groupIds: List<String>) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        setPerson(repo.savePerson(null, name, note, groupIds))
    }

    fun addGroupThen(name: String, then: (String) -> Unit) = viewModelScope.launch { repo.addGroup(name)?.let(then) }

    // ----- scripture -----------------------------------------------------------------------------------------------

    fun passageLabel(p: PrayerPassage): String = bookNames.value.let { names -> RefText.label(p.start, p.end) { names[it] ?: "?" } }

    /** The opening verses of a passage, for its card. */
    suspend fun snippet(p: PrayerPassage): String = snippets[p] ?: run {
        val s = VerseId(p.start)
        val from = if (s.verse == 0) VerseId.of(s.book, s.chapter, 1) else s
        val e = VerseId(p.end)
        val to = if (e.verse == 0 || e.isChapterEnd || e.chapter != from.chapter || e.book != from.book) {
            VerseId.of(from.book, from.chapter, VerseId.END_OF_CHAPTER)
        } else e
        runCatching { bible.snippet(from, to).text }.getOrDefault("")
    }.also { snippets[p] = it }

    /** Parses [input] ("Phil 4:6-7", "Psalm 23") and links it; returns an error to show, or null when added. */
    suspend fun addPassage(input: String): String? {
        val p = parser.value ?: return "Still loading the Bible…"
        val ref = p.parse(input.trim()) ?: return "Couldn't find “${input.trim()}”. Try e.g. Philippians 4:6-7."
        if (!ensureSaved()) return null
        val (start, end) = ref.range()
        repo.addPassage(id, start, end)
        return null
    }

    fun removePassage(p: PrayerPassage) = viewModelScope.launch { repo.removePassage(id, p) }

    private fun BibleRef.range(): Pair<Int, Int> {
        if (verseStart == null) {
            val start = chapterAnchor(book, chapter).value
            return start to (if (spansChapters) VerseId.of(book, lastChapter, VerseId.END_OF_CHAPTER).value else start)
        }
        val start = startId.value
        return start to (endId?.value ?: start)
    }

    // ----- reminders -----------------------------------------------------------------------------------------------

    fun saveReminder(rule: ReminderRule, existing: PrayerReminder?) = viewModelScope.launch {
        if (ensureSaved()) {
            repo.saveReminder(id, rule, existing?.id ?: 0)
            if (existing == null) _messages.send("Reminder set")
        }
    }

    fun setReminderEnabled(r: PrayerReminder, enabled: Boolean) = viewModelScope.launch { repo.setReminderEnabled(r.id, enabled) }
    fun deleteReminder(r: PrayerReminder) = viewModelScope.launch { repo.deleteReminder(r.id) }
}
