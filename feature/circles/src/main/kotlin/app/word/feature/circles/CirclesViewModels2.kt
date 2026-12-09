package app.word.feature.circles

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.Activity
import app.word.core.circles.ActivityType
import app.word.core.circles.Answer
import app.word.core.circles.BookRef
import app.word.core.circles.Circle
import app.word.core.circles.CircleBook
import app.word.core.circles.CircleNote
import app.word.core.circles.CirclePlan
import app.word.core.circles.CirclesRepository
import app.word.core.circles.Extras
import app.word.core.circles.FollowSession
import app.word.core.circles.Member
import app.word.core.circles.MemberLayer
import app.word.core.circles.NoteDraft
import app.word.core.circles.NoteDraftStore
import app.word.core.circles.NoteDraftSync
import app.word.core.circles.NoteKinds
import app.word.core.circles.PresenceRules
import app.word.core.circles.Question
import app.word.core.circles.Reflection
import app.word.core.circles.Study
import app.word.core.circles.StudyItem
import app.word.core.circles.StudyRef
import app.word.core.circles.TextMerge
import app.word.core.circles.VerseLabels
import app.word.core.circles.VerseRange
import app.word.core.data.BibleRepository
import app.word.core.data.PlanRepository
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import app.word.core.model.plans.Plan
import app.word.core.modules.BookChapterPayload
import app.word.core.modules.ModuleRepository
import app.word.core.modules.ModuleType
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject

private fun <T> Flow<T>.hot(scope: CoroutineScope, initial: T): StateFlow<T> =
    catch { }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), initial)

// ----- the live note editor ------------------------------------------------------------------------------------------

data class NoteEditorUi(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val title: String = "",
    val value: TextFieldValue = TextFieldValue(""),
    val kind: String = NoteKinds.NOTE,
    /** "Sarah is editing", or empty. */
    val editing: String = "",
    /** The last save could not reach the server; the text is kept and retried. */
    val offline: Boolean = false,
    val bookRef: BookRef? = null,
)

/**
 * One shared note. Typing is saved 600 ms after the last key through the contract's transaction (3-way merge when
 * someone else saved first); remote snapshots are merged into the text with the cursor carried through; the presence
 * doc is refreshed every 20 s while the editor is open. A failed save keeps the text and retries, so the note works
 * offline and merges when the connection returns.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class CircleNoteEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val bible: BibleRepository,
    private val drafts: NoteDraftStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val nid: String = checkNotNull(handle["nid"])
    val ui = MutableStateFlow(NoteEditorUi())
    val parser = MutableStateFlow<ReferenceParser?>(null)

    private var base = ""
    private var baseRev = 0
    private var savedTitle = ""
    private var synced = false
    /** The editor was restored from a draft; a missing server doc then only means "not in the cache yet". */
    private var restored = false
    private val draftWrites = MutableSharedFlow<NoteDraft>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val network = object : ConnectivityManager.NetworkCallback() { override fun onAvailable(network: Network) { saveSignal.tryEmit(Unit) } }
    private val saveSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val saveLock = Mutex()

    init {
        viewModelScope.launch { parser.value = runCatching { bible.referenceParser() }.getOrNull() }
        // Unsaved edits survive the app being killed: written to disk on every change, restored here, retried below.
        viewModelScope.launch(Dispatchers.IO) { draftWrites.collect { d -> runCatching { if (d.dirty) drafts.save(d) else drafts.delete(cid, nid) } } }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { drafts.load(cid, nid)?.takeIf { it.dirty } }?.let { d ->
                synced = true; restored = true; base = d.base; baseRev = d.baseRev; savedTitle = d.savedTitle
                ui.value = NoteEditorUi(loaded = true, title = d.title, value = TextFieldValue(d.text, TextRange(d.text.length)))
                saveSignal.tryEmit(Unit) // retry the save as soon as the editor opens
            }
            repo.note(cid, nid).catch { }.collect { onRemote(it) }
        }
        runCatching { context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network) }
        viewModelScope.launch { saveSignal.debounce(SAVE_DEBOUNCE_MS).collect { save() } }
        viewModelScope.launch { while (true) { repo.setPresence(cid, nid, true); delay(PresenceRules.BEAT_MS) } }
        viewModelScope.launch {
            val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(10_000) } }
            combine(repo.presence(cid, nid).catch { emit(emptyList()) }, ticker) { rows, now ->
                PresenceRules.label(PresenceRules.editingNow(rows, repo.me?.uid, now))
            }.collect { label -> ui.update { it.copy(editing = label) } }
        }
    }

    private fun onRemote(n: CircleNote?) {
        if (n == null) { if (synced && !restored) ui.update { it.copy(missing = true) }; return }
        restored = false
        val cur = ui.value
        if (!synced) {
            synced = true; base = n.body; baseRev = n.rev; savedTitle = n.title
            ui.value = cur.copy(loaded = true, title = n.title, kind = n.kind, value = TextFieldValue(n.body), bookRef = n.bookRef)
            return
        }
        val sel = cur.value.selection
        TextMerge.applyRemote(TextMerge.EditorState(base, baseRev, cur.value.text, sel.start, sel.end), n.rev, n.body)?.let { st ->
            base = st.base; baseRev = st.baseRev
            ui.update { it.copy(value = TextFieldValue(st.text, TextRange(st.selStart, st.selEnd)), bookRef = n.bookRef) }
        } ?: run {
            if (cur.bookRef != n.bookRef) ui.update { it.copy(bookRef = n.bookRef) }
        }
        if (cur.title.trim() == savedTitle && n.title != savedTitle) { savedTitle = n.title; ui.update { it.copy(title = n.title) } }
    }

    fun onText(v: TextFieldValue) {
        val changed = v.text != ui.value.value.text
        ui.update { it.copy(value = v) }
        if (changed) { persistDraft(); saveSignal.tryEmit(Unit) }
    }

    fun onTitle(t: String) { ui.update { it.copy(title = t.take(200)) }; persistDraft(); saveSignal.tryEmit(Unit) }

    private fun snapshot(): NoteDraft { val c = ui.value; return NoteDraft(cid, nid, base, baseRev, c.value.text, c.title, savedTitle) }
    private fun persistDraft() { if (synced) draftWrites.tryEmit(snapshot()) }

    private suspend fun save() {
        saveLock.withLock {
            if (!synced) return
            val cur = ui.value
            val titleChanged = cur.title.trim() != savedTitle
            if (cur.value.text == base && !titleChanged) { ui.update { it.copy(offline = false) }; return }
            val local = cur.value.text
            repo.saveNote(cid, nid, baseRev, base, local, if (titleChanged) cur.title else null, cur.title)
                .onSuccess { r ->
                    val now = ui.value.value
                    // Whatever was typed while the save ran goes on top of what the server now holds.
                    val merged = TextMerge.merge3(local, now.text, r.body)
                    base = r.body; baseRev = r.rev
                    if (titleChanged) savedTitle = cur.title.trim()
                    ui.update {
                        it.copy(offline = false, value = TextFieldValue(merged, TextRange(TextMerge.mapCursor(now.text, merged, now.selection.start), TextMerge.mapCursor(now.text, merged, now.selection.end))))
                    }
                    persistDraft() // clears the draft file once nothing is left unsaved
                    if (merged != base) saveSignal.tryEmit(Unit)
                }
                .onFailure {
                    ui.update { s -> s.copy(offline = true) }
                    NoteDraftSync.schedule(context, cid, nid) // sync even if the note is not reopened
                    viewModelScope.launch { delay(RETRY_MS); saveSignal.tryEmit(Unit) }
                }
        }
    }

    fun delete(onDone: () -> Unit) { viewModelScope.launch { repo.deleteNote(cid, nid).onSuccess { onDone() } } }

    override fun onCleared() {
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) }
        val draft = snapshot()
        val dirty = synced && draft.dirty
        // The screen is gone: keep the edits on disk, try to save them, and drop the presence doc, all outside this scope.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (dirty) {
                drafts.save(draft)
                if (repo.flushDraft(cid, nid).isFailure) NoteDraftSync.schedule(context, cid, nid)
            }
            repo.clearPresence(cid, nid)
        }
        super.onCleared()
    }

    private companion object { const val SAVE_DEBOUNCE_MS = 600L; const val RETRY_MS = 5_000L }
}

// ----- notes, studies and plans lists on the circle home --------------------------------------------------------------

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CircleExtrasViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val bible: BibleRepository,
    private val plans: PlanRepository,
    private val labels: VerseLabels,
    private val modules: ModuleRepository,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val notes: StateFlow<List<CircleNote>> = repo.notes(cid).hot(viewModelScope, emptyList())
    val studies: StateFlow<List<Study>> = repo.studies(cid).hot(viewModelScope, emptyList())
    val plansList: StateFlow<List<CirclePlan>> = repo.plans(cid).hot(viewModelScope, emptyList())
    val books: StateFlow<List<CircleBook>> = repo.books(cid).hot(viewModelScope, emptyList())
    val installedBookIds: StateFlow<Set<String>> = modules.modules
        .map { list -> list.filter { it.type == ModuleType.BOOK }.map { it.id }.toSet() }
        .hot(viewModelScope, emptySet())
    val downloadingBookId = MutableStateFlow<String?>(null)

    /** The label of the circle's verse of the week, or null. */
    val verseLabel: StateFlow<String?> = repo.circle(cid).map { c -> c?.verseOfWeek?.let { labels.label(it.range) } }.hot(viewModelScope, null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _open = Channel<Pair<String, String>>(Channel.BUFFERED)
    /** ("note" | "study" | "plan", id) to open after a create. */
    val open = _open.receiveAsFlow()

    private fun fail(t: Throwable) { viewModelScope.launch { _messages.send(t.message ?: "That didn't work") } }

    fun newNote(title: String) { viewModelScope.launch { repo.createNote(cid, title.ifBlank { "Untitled" }).onSuccess { _open.send("note" to it) }.onFailure(::fail) } }
    fun openJournal() { viewModelScope.launch { repo.openJournal(cid).onSuccess { _open.send("note" to it) }.onFailure(::fail) } }

    fun downloadBook(book: CircleBook) {
        if (downloadingBookId.value != null) return
        viewModelScope.launch {
            downloadingBookId.value = book.id
            repo.downloadBookChapters(cid, book.id)
                .onSuccess { chapters ->
                    modules.installSyncedBook(
                        id = book.id,
                        title = book.title,
                        author = book.author,
                        language = book.language,
                        about = book.about,
                        format = book.format,
                        contentHash = book.contentHash,
                        chapters = chapters.map { BookChapterPayload(it.idx, it.level, it.title, it.text) },
                        circleIds = listOf(cid),
                    )
                    _messages.send("Downloaded ${book.title}")
                }
                .onFailure(::fail)
            downloadingBookId.value = null
        }
    }

    suspend fun parseSchedule(text: String): List<StudyItem> {
        val parser = bible.referenceParser()
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line -> parser.parse(line)?.let { Extras.refToRange(it) } }
            .mapIndexed { i, r -> StudyItem(r, labels.label(r).take(80), i + 1) }
    }

    fun createStudy(title: String, description: String, scheduleText: String) {
        viewModelScope.launch {
            val schedule = parseSchedule(scheduleText)
            repo.createStudy(cid, title, description, schedule).onSuccess { _open.send("study" to it) }.onFailure(::fail)
        }
    }

    /** Built-in plans the circle can start together. */
    suspend fun builtInPlans(): List<Plan> = plans.catalog.first().filter { !it.custom }

    fun startPlan(plan: Plan) {
        viewModelScope.launch {
            val days = plan.days.map { Extras.encodeDay(it.chapters) }
            repo.createPlan(cid, plan.id, plan.name, days).onSuccess { _open.send("plan" to it) }.onFailure(::fail)
        }
    }
}

// ----- one study ------------------------------------------------------------------------------------------------------

data class StudyUi(
    val study: Study? = null,
    val loaded: Boolean = false,
    val questions: List<Question> = emptyList(),
    val notes: List<CircleNote> = emptyList(),
    val sharedVerses: List<Activity> = emptyList(),
    val passage: List<Pair<Int, String>> = emptyList(),
    val passageLabel: String = "",
    val myUid: String? = null,
    val following: Boolean = false,
    val leading: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CircleStudyViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val bible: BibleRepository,
    private val labels: VerseLabels,
    private val session: FollowSession,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val sid: String = checkNotNull(handle["sid"])

    private val passage: Flow<Triple<String, List<Pair<Int, String>>, Study?>> = repo.study(cid, sid).flatMapLatest { s ->
        flow {
            val item = s?.schedule?.getOrNull(s.current)
            if (item == null) emit(Triple("", emptyList(), s))
            else {
                val text = runCatching { bible.verseRange(VerseId(item.range.start), VerseId(item.range.end), PASSAGE_LIMIT).first }.getOrDefault(emptyList())
                emit(Triple(item.label.ifBlank { labels.label(item.range) }, text, s))
            }
        }
    }

    val ui: StateFlow<StudyUi> = combine(
        passage, repo.questions(cid, sid), repo.notes(cid), repo.activity(cid, 50), session.state,
    ) { p, qs, notes, acts, ses ->
        val s = p.third
        val range = s?.schedule?.getOrNull(s.current)?.range
        StudyUi(
            study = s, loaded = true,
            questions = qs.filter { it.index == (s?.current ?: 0) },
            notes = notes.filter { n -> val np = n.passage; n.studyId == sid && (range == null || np == null || np.overlaps(range)) },
            sharedVerses = acts.filter { it.type == ActivityType.VERSE && it.verse != null && (range == null || it.verse!!.range.overlaps(range)) },
            passage = p.second, passageLabel = p.first, myUid = repo.me?.uid,
            following = ses.following == StudyRef(cid, sid), leading = ses.leading == StudyRef(cid, sid),
        )
    }.hot(viewModelScope, StudyUi(myUid = repo.me?.uid))

    val members: StateFlow<List<Member>> = repo.members(cid).hot(viewModelScope, emptyList())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _open = Channel<String>(Channel.BUFFERED)
    val openNote = _open.receiveAsFlow()
    private val _gone = Channel<Unit>(Channel.BUFFERED)
    val gone = _gone.receiveAsFlow()

    private fun fail(t: Throwable) { viewModelScope.launch { _messages.send(t.message ?: "That didn't work") } }
    private fun <T> Result<T>.report() { exceptionOrNull()?.let(::fail) }

    fun setWeek(i: Int) { viewModelScope.launch { repo.setCurrentWeek(cid, sid, i).report() } }
    fun addQuestion(text: String) { viewModelScope.launch { repo.addQuestion(cid, sid, text, ui.value.study?.current ?: 0).report() } }
    fun moveQuestion(q: Question, up: Boolean) {
        val list = ui.value.questions
        val i = list.indexOfFirst { it.id == q.id }
        viewModelScope.launch { repo.moveQuestion(cid, sid, list, i, up).report() }
    }
    fun deleteQuestion(q: Question) { viewModelScope.launch { repo.deleteQuestion(cid, sid, q.id).report() } }
    fun answers(q: Question): Flow<List<Answer>> = repo.answers(cid, sid, q.id)
    fun addAnswer(q: Question, text: String) { viewModelScope.launch { repo.addAnswer(cid, sid, q.id, text).report() } }
    fun editAnswer(q: Question, a: Answer, text: String) { viewModelScope.launch { repo.editAnswer(cid, sid, q.id, a.id, text).report() } }
    fun deleteAnswer(q: Question, a: Answer) { viewModelScope.launch { repo.deleteAnswer(cid, sid, q.id, a.id).report() } }

    fun meetingNotes() {
        val s = ui.value.study ?: return
        viewModelScope.launch { repo.openMeeting(cid, s).onSuccess { _open.send(it) }.onFailure(::fail) }
    }

    fun newStudyNote() {
        val s = ui.value.study ?: return
        val passageRange = s.schedule.getOrNull(s.current)?.range
        viewModelScope.launch { repo.createNote(cid, "${s.title} notes", NoteKinds.NOTE, s.id, passageRange).onSuccess { _open.send(it) }.onFailure(::fail) }
    }

    fun edit(title: String, description: String, scheduleText: String) {
        val s = ui.value.study ?: return
        viewModelScope.launch {
            val items = text(scheduleText)
            repo.updateStudy(cid, s, title, description, items).report()
        }
    }

    private suspend fun text(scheduleText: String): List<StudyItem> {
        val parser = bible.referenceParser()
        return scheduleText.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { parser.parse(it)?.let { r -> Extras.refToRange(r) } }
            .mapIndexed { i, r -> StudyItem(r, labels.label(r).take(80), i + 1) }
    }

    fun scheduleText(s: Study): String = s.schedule.joinToString("\n") { it.label }

    fun delete() { viewModelScope.launch { repo.deleteStudy(cid, sid).onSuccess { _gone.send(Unit) }.onFailure(::fail) } }

    fun lead() { session.startLeading(StudyRef(cid, sid)) }
    fun follow() { session.startFollowing(StudyRef(cid, sid)) }
    fun stop() { if (session.state.value.leading == StudyRef(cid, sid)) session.stopLeading() else session.stopFollowing() }

    private companion object { const val PASSAGE_LIMIT = 80 }
}

// ----- one circle plan -------------------------------------------------------------------------------------------------

data class PlanUi(
    val plan: CirclePlan? = null,
    val loaded: Boolean = false,
    val members: List<Member> = emptyList(),
    val reflections: List<Reflection> = emptyList(),
    val today: Int = 0,
    val myUid: String? = null,
    val bookNames: Map<Int, String> = emptyMap(),
)

@HiltViewModel
class CirclePlanViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: CirclesRepository,
    private val labels: VerseLabels,
) : ViewModel() {
    val cid: String = checkNotNull(handle["cid"])
    val planId: String = checkNotNull(handle["planId"])
    private val names = MutableStateFlow<Map<Int, String>>(emptyMap())
    init { viewModelScope.launch { names.value = labels.names() } }

    val ui: StateFlow<PlanUi> = combine(
        repo.plans(cid).map { l -> l.firstOrNull { it.id == planId } }, repo.members(cid), repo.reflections(cid, planId), names,
    ) { p, m, r, n ->
        PlanUi(p, true, m, r, p?.let { Extras.planDayNumber(it.startDate, LocalDate.now()) } ?: 0, repo.me?.uid, n)
    }.hot(viewModelScope, PlanUi(myUid = repo.me?.uid))

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _gone = Channel<Unit>(Channel.BUFFERED)
    val gone = _gone.receiveAsFlow()

    private fun fail(t: Throwable) { viewModelScope.launch { _messages.send(t.message ?: "That didn't work") } }

    fun markDone(day: Int) {
        val p = ui.value.plan ?: return
        val mine = p.progress[repo.me?.uid] ?: 0
        viewModelScope.launch { repo.setMyDay(cid, p, day, announce = day > mine).exceptionOrNull()?.let(::fail) }
    }

    fun reflect(day: Int, text: String) { viewModelScope.launch { repo.saveReflection(cid, planId, day, text).exceptionOrNull()?.let(::fail) } }
    fun delete() { viewModelScope.launch { repo.deletePlan(cid, planId).onSuccess { _gone.send(Unit) }.onFailure(::fail) } }
}

// ----- the reader overlay ----------------------------------------------------------------------------------------------

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CirclesReaderViewModel @Inject constructor(
    private val repo: CirclesRepository,
    private val labels: VerseLabels,
    val session: FollowSession,
) : ViewModel() {
    val available = repo.available
    val circles: StateFlow<List<Circle>> = repo.circles.hot(viewModelScope, emptyList())
    val myUid: String? get() = repo.me?.uid

    fun study(ref: StudyRef): Flow<Study?> = repo.study(ref.cid, ref.sid)
    fun studies(cid: String): Flow<List<Study>> = repo.studies(cid)
    fun layers(cid: String): Flow<List<MemberLayer>> = repo.layers(cid)
    fun members(cid: String): Flow<List<Member>> = repo.members(cid)
    fun circle(cid: String): Flow<Circle?> = repo.circle(cid)

    suspend fun label(r: VerseRange) = labels.label(r)

    suspend fun share(cid: String, range: VerseRange, comment: String): Result<Unit> = repo.shareVerse(cid, range, comment, labels.label(range))
    suspend fun setVerseOfWeek(cid: String, range: VerseRange): Result<Unit> = repo.setVerseOfWeek(cid, range, labels.label(range))
    suspend fun writeFollow(ref: StudyRef, range: VerseRange, verse: Int?) { repo.writeFollow(ref.cid, ref.sid, range, verse) }
    suspend fun clearFollow(ref: StudyRef) { repo.clearFollow(ref.cid, ref.sid) }
    suspend fun announceLeading(ref: StudyRef) { val t = repo.study(ref.cid, ref.sid).first()?.title ?: return; repo.announceLeading(ref.cid, ref.sid, t) }
}

internal fun Circle?.safeName() = this?.name ?: "Circle"
internal fun <T> emptyListFlow(): Flow<List<T>> = flowOf(emptyList())
