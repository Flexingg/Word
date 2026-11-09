package app.word.feature.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.Note
import app.word.core.data.UserRepository
import app.word.core.markdown.RefText
import app.word.core.model.BibleRef
import app.word.core.model.NoteKind
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EditorUiState(
    val loaded: Boolean = false,
    val kind: NoteKind = NoteKind.FREE,
    val title: String = "",
    val body: String = "",
    val tags: List<String> = emptyList(),
    val anchorStart: Int? = null,
    val anchorEnd: Int? = null,
    val refLabel: String? = null,
    /** How many chapters the attached passage covers (more than 1 for a run such as Genesis 1-9). */
    val chapterCount: Int = 1,
    val quote: String = "",
    /** ISO date and plan day of a daily or plan-day note. */
    val day: String? = null,
    val planId: String? = null,
    val planDay: Int? = null,
    val isNew: Boolean = true,
    val preview: Boolean = false,
    val missing: Boolean = false,
)

/** A reference typed into the verse-link dialog, resolved. */
data class RefCandidate(
    val ref: BibleRef,
    val label: String,
    val text: String,
    val wikilink: String,
    /** The verse text to paste: one verse plain, several as "[16] text [17] text"; empty for a whole chapter. */
    val quote: String = "",
    /** Chapters covered: 1 normally, more for "Genesis 1-9". */
    val chapters: Int = 1,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val argId: String? = handle["noteId"]

    /** The note being edited. A new daily or plan-day note that already exists for its date switches to the existing one. */
    var noteId: String = argId ?: handle.get<String>("newId") ?: users.newNoteId().also { handle["newId"] = it }
        private set

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    val suggestions: StateFlow<List<String>> = users.tags.map { l -> l.map { it.tag } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val parser: StateFlow<ReferenceParser?> = kotlinx.coroutines.flow.flow {
        emit(bible.referenceParser())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val bookNames: StateFlow<Map<Int, String>> = kotlinx.coroutines.flow.flow {
        emit(bible.books().associate { it.id to it.name })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private var created = System.currentTimeMillis()
    private var dirty = false
    private var deleted = false
    private var persisted = false
    private val edits = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    init {
        viewModelScope.launch {
            val existing = argId?.let { users.note(it) }
            if (argId != null && existing == null) {
                _state.update { it.copy(loaded = true, missing = true) }
                return@launch
            }
            if (existing != null) {
                created = existing.created
                persisted = true
                _state.value = EditorUiState(
                    loaded = true, kind = existing.kind, title = existing.title, body = existing.body, tags = existing.tags,
                    anchorStart = existing.anchorStart, anchorEnd = existing.anchorEnd, isNew = false,
                    day = existing.day, planId = existing.planId, planDay = existing.planDay,
                )
            } else {
                val kind = NoteKind.fromId(handle.get<String>("kind"))
                val day: String? = handle["day"]
                val planId: String? = handle["planId"]
                val planDay: Int? = handle["planDay"]
                // One note per date and one per plan day: opening the same one again continues it, never duplicates it.
                val already = when {
                    kind == NoteKind.DAY && day != null -> runCatching { users.dayNote(java.time.LocalDate.parse(day)) }.getOrNull()
                    kind == NoteKind.PLAN && planId != null && planDay != null -> users.planDayNote(planId, planDay)
                    else -> null
                }
                if (already != null) {
                    noteId = already.id
                    created = already.created
                    persisted = true
                    _state.value = EditorUiState(
                        loaded = true, kind = already.kind, title = already.title, body = already.body, tags = already.tags,
                        isNew = false, day = already.day, planId = already.planId, planDay = already.planDay,
                    )
                } else {
                    val s: Int? = handle["anchorStart"]
                    val e: Int? = handle["anchorEnd"] ?: s
                    _state.value = EditorUiState(
                        loaded = true, kind = kind, anchorStart = s, anchorEnd = e,
                        title = handle.get<String>("title") ?: defaultTitle(kind, day),
                        day = day, planId = planId, planDay = planDay,
                    )
                }
            }
            describeAnchor()
        }
        viewModelScope.launch { edits.debounce(700).collect { persist() } }
    }

    /** "Journal - Monday, November 9" for a new daily note; plan-day notes are titled by whoever opens them. */
    private fun defaultTitle(kind: NoteKind, day: String?): String {
        if (kind != NoteKind.DAY || day == null) return ""
        val date = runCatching { java.time.LocalDate.parse(day) }.getOrNull() ?: return ""
        return "Journal - " + date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d"))
    }

    private suspend fun describeAnchor() {
        val s = _state.value.anchorStart
        if (s == null) {
            _state.update { it.copy(refLabel = null, quote = "", chapterCount = 1) }
            return
        }
        val e = _state.value.anchorEnd ?: s
        val names = bible.books().associate { it.id to it.name }
        val label = RefText.label(s, e) { names[it] ?: "?" }
        val start = VerseId(s)
        val end = VerseId(e)
        // Whole chapters (verse 0) have no quote; a run of verses shows its text.
        val quote = if (start.verse == 0) "" else bible.snippet(start, end).text
        val chapters = if (end.book == start.book && end.chapter >= start.chapter) end.chapter - start.chapter + 1 else 1
        _state.update { it.copy(refLabel = label, quote = quote, chapterCount = chapters) }
    }

    /**
     * Attaches the note to [candidate]'s passage, replacing any earlier one: verses make it a verse note, whole
     * chapters (or a run of them, "Genesis 1-9") a chapter note.
     */
    fun attach(candidate: RefCandidate) {
        val ref = candidate.ref
        val start = if (ref.verseStart == null) VerseId.of(ref.book, ref.chapter, 0) else ref.startId
        val end = ref.endId ?: start
        _state.update {
            it.copy(
                kind = if (ref.verseStart == null) NoteKind.CHAPTER else NoteKind.VERSE,
                anchorStart = start.value, anchorEnd = end.value,
            )
        }
        viewModelScope.launch { describeAnchor() }
        touch()
    }

    /** Detaches the note from its passage; it becomes a free note (daily and plan notes keep their kind). */
    fun detach() {
        _state.update { it.copy(kind = if (it.kind.isDated) it.kind else NoteKind.FREE, anchorStart = null, anchorEnd = null) }
        viewModelScope.launch { describeAnchor() }
        touch()
    }

    private fun touch() {
        dirty = true
        edits.tryEmit(Unit)
    }

    fun onTitle(t: String) { _state.update { it.copy(title = t) }; touch() }
    fun onBody(b: String) { if (b != _state.value.body) { _state.update { it.copy(body = b) }; touch() } }

    fun addTag(raw: String) {
        val t = raw.trim().trimStart('#').replace(Regex("\\s+"), "-")
        if (t.isEmpty() || t in _state.value.tags) return
        _state.update { it.copy(tags = it.tags + t) }
        touch()
    }

    fun removeTag(t: String) { _state.update { it.copy(tags = it.tags - t) }; touch() }

    fun togglePreview() = _state.update { it.copy(preview = !it.preview) }

    private fun snapshot(): Note {
        val s = _state.value
        return Note(
            noteId, s.kind, s.title.trim(), s.body, s.anchorStart, s.anchorEnd, s.tags, created, System.currentTimeMillis(),
            day = s.day, planId = s.planId, planDay = s.planDay,
        )
    }

    /** Debounced autosave. Empty new notes are never stored. */
    private suspend fun persist() {
        if (deleted || !_state.value.loaded || _state.value.missing) return
        val n = snapshot()
        if (n.isBlank && !persisted) return
        dirty = false
        users.saveNote(n)
        persisted = true
    }

    /** Saves immediately and independent of the screen's lifetime (back press, app stop). */
    fun flush() {
        if (!dirty || deleted || _state.value.missing) return
        val n = snapshot()
        if (n.isBlank && !persisted) return
        dirty = false
        persisted = true
        users.saveNoteDetached(n)
    }

    /** Soft-deletes the note; the app-level snackbar offers Undo. */
    fun delete() {
        deleted = true
        dirty = false
        if (persisted) users.deleteNoteDetached(noteId)
    }

    override fun onCleared() {
        flush()
    }

    // ----- verse link dialog ------------------------------------------------------------------------------------

    /** Resolves typed text such as "Jn 3:16-18" to a candidate with its verse text and the wikilink to insert. */
    suspend fun resolve(input: String): RefCandidate? {
        val p = parser.value ?: return null
        return p.parse(input)?.let { candidate(it) }
    }

    /** The verse text, label and wikilink for [ref]. */
    suspend fun candidate(ref: BibleRef): RefCandidate {
        val books = bible.books()
        val names = books.associate { it.id to it.name }
        val start = if (ref.verseStart == null) VerseId.of(ref.book, ref.chapter, 0) else ref.startId
        val end = ref.endId
        val label = RefText.label(start.value, end?.value) { names[it] ?: "?" }
        val text = if (ref.verseStart == null) "" else bible.snippet(start, end ?: start).text
        val quote = if (ref.verseStart == null) "" else {
            val (verses, truncated) = bible.verseRange(start, end ?: start)
            RefText.quoteText(verses, truncated)
        }
        return RefCandidate(ref, label, text, RefText.wikilink(start.value, end?.value) { names[it] ?: "?" }, quote, ref.chapterCount)
    }
}
