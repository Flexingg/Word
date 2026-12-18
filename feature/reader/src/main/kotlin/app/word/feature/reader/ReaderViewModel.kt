package app.word.feature.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.AddMemoryResult
import app.word.core.data.BibleRepository
import app.word.core.data.BookStudyRepository
import app.word.core.data.NotePassageIndex
import app.word.core.data.PassageIndex
import app.word.core.data.CrossRefPreview
import app.word.core.data.HabitRepository
import app.word.core.data.MemoryRepository
import app.word.core.data.ReaderPosition
import app.word.core.data.ReaderPositionRepository
import app.word.core.data.ReaderSettings
import app.word.core.data.Note
import app.word.core.data.ReaderSettingsRepository
import app.word.core.data.VerseTimings
import app.word.core.data.VerseTimingsRepository
import app.word.core.data.UserRepository
import app.word.core.media.ApproxVerseOffset
import app.word.core.media.AudioCatalog
import app.word.core.media.PlaybackController
import app.word.core.media.VerseLoopState
import app.word.core.model.BibleRef
import app.word.core.model.Book
import app.word.core.model.ChapterRef
import app.word.core.model.CrossLink
import app.word.core.model.LinkEndpoint
import app.word.core.model.LinkEndpointKind
import app.word.core.circles.ReaderBridge
import app.word.core.circles.ReaderLayer
import app.word.core.circles.CircleReaderPosition
import app.word.core.circles.VerseAction
import app.word.core.data.Highlight
import app.word.core.model.HighlightColor
import app.word.core.model.ReferenceParser
import app.word.core.model.NoteKind
import app.word.core.model.chapterAnchor
import app.word.core.model.VerseId
import app.word.core.model.habit.ReadingTracker
import app.word.core.modules.BookBibleRef
import app.word.core.modules.BookBlock
import app.word.core.modules.BookSection
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleRepository
import app.word.core.modules.ModuleType
import app.word.feature.library.CrossLinkDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Ask the list to scroll so that item [key] is at the top, shifted by [offset] px. [id] makes requests unique. */
data class ScrollRequest(val id: Long, val key: String, val offset: Int)

data class ReaderUiState(
    val loading: Boolean = true,
    val items: List<ReaderItem> = emptyList(),
    val title: String = "",
    val selection: Set<VerseId> = emptySet(),
    /** Verse briefly emphasised after navigating to it. */
    val flashVerse: VerseId? = null,
    val scrollRequest: ScrollRequest? = null,
    val books: List<Book> = emptyList(),
    val currentBook: Int = 1,
    val currentChapter: Int = 1,
    val crossRefs: CrossRefState? = null,
    val annotations: Annotations = Annotations.EMPTY,
    /** Notes to choose from when several are anchored at the tapped place. */
    val notePicker: NotePickerState? = null,
    val error: String? = null,
)

data class NotePickerState(val title: String, val notes: List<Note>)

data class CrossRefState(
    val verseStart: Int,
    val verseEnd: Int,
    val label: String,
    val loading: Boolean,
    val refs: List<CrossRefPreview>,
    val myLinks: List<CrossLink> = emptyList(),
    val circleLinks: List<Triple<String, String, app.word.core.circles.CircleCrossLink>> = emptyList(),
    val bookBacklinks: List<BookBibleRef> = emptyList(),
    val bookTitles: Map<String, String> = emptyMap(),
    val circles: List<app.word.core.circles.Circle> = emptyList(),
    val showAddDialog: Boolean = false,
    val parser: ReferenceParser? = null,
    val bibleBookNames: Map<Int, String> = emptyMap(),
    val installedBooks: List<ModuleInfo> = emptyList(),
)

sealed interface ReaderEvent {
    data class Copy(val text: String) : ReaderEvent
    data class Share(val text: String, val subject: String) : ReaderEvent
    data class Message(val text: String) : ReaderEvent
    data class OpenNote(val id: String) : ReaderEvent

    /** Start a new note of [kind] anchored at [start]..[end] (VerseId values). */
    data class NewNote(val kind: NoteKind, val start: Int, val end: Int) : ReaderEvent
}

@OptIn(FlowPreview::class)
@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val bible: BibleRepository,
    private val positions: ReaderPositionRepository,
    private val playback: PlaybackController,
    private val audioCatalog: AudioCatalog,
    private val timings: VerseTimingsRepository,
    private val settingsRepo: ReaderSettingsRepository,
    private val users: UserRepository,
    private val habit: HabitRepository,
    private val memory: MemoryRepository,
    private val bookStudy: BookStudyRepository,
    private val modules: ModuleRepository,
    private val circlesRepo: app.word.core.circles.CirclesRepository,
    notePassages: NotePassageIndex,
    private val handle: SavedStateHandle,
    ) : ViewModel(), ReaderBridge {

    val importedBooks: StateFlow<List<ModuleInfo>> = modules.modules
        .map { list -> list.filter { it.type == ModuleType.BOOK } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    // ----- Circles bridge (docs/circles-schema.md; the Circles overlay in the app drives these) ------------------

    private val _position = MutableStateFlow(CircleReaderPosition(1, 1, null))
    override val position: StateFlow<CircleReaderPosition> = _position.asStateFlow()
    private val circleLayer = MutableStateFlow<List<Highlight>>(emptyList())
    private val _pending = MutableStateFlow<VerseAction?>(null)
    override val pendingAction: StateFlow<VerseAction?> = _pending.asStateFlow()

    override fun followTo(book: Int, chapter: Int, verse: Int?) = jumpTo(book, chapter, verse)

    /** Other members' highlights drawn under the user's own, one colour per person. */
    override fun setCircleLayer(layer: ReaderLayer) {
        circleLayer.value = layer.ranges.mapIndexed { i, r -> Highlight(-1L - i, r.range.start, r.range.end, r.color) }
    }

    override fun requestAction(action: VerseAction) { _pending.value = action }
    override fun clearAction() { _pending.value = null }

    /** Which notes reach which chapters (attached to them or mentioning them), for the notes-in-this-book sheet. */
    val passage: StateFlow<PassageIndex> =
        notePassages.index.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PassageIndex.EMPTY)

    val settings: StateFlow<ReaderSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, ReaderSettings())

    /**
     * The verse being read aloud (while the follow-along setting is on and this chapter is the loaded audio), or
     * null. Only active while the reader is collected, so the player position is not polled in the background.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val followVerse: StateFlow<VerseId?> = combine(
        playback.state.map { if (it.hasMedia) it.chapter else null }.distinctUntilChanged(),
        settings.map { it.followAlong }.distinctUntilChanged(),
    ) { chapter, enabled -> chapter.takeIf { enabled } }
        .flatMapLatest { chapter ->
            if (chapter == null) flowOf(null)
            else flow<VerseId?> {
                val starts = timings.startsFor(chapter)
                if (starts == null) emit(null)
                else emitAll(
                    playback.progress.map { p ->
                        VerseTimings.verseAt(starts, p.positionMs)?.let { VerseId.of(chapter.book, chapter.chapter, it) }
                    }.distinctUntilChanged(),
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    /** The active verse loop, for the selection toolbar. */
    val loop: StateFlow<VerseLoopState?> = playback.loop

    fun setFollowAlong(v: Boolean) { viewModelScope.launch { settingsRepo.setFollowAlong(v) } }

    // ----- margin notes -----------------------------------------------------------------------------

    /** Margin mode is on: the toggle is set. */
    val marginEnabled: StateFlow<Boolean> = settings.map { it.marginNotes }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setMarginNotes(on: Boolean) { viewModelScope.launch { settingsRepo.setMarginNotes(on) } }

    /** Notes hidden from the margin until the app restarts. */
    private val hiddenNotes = MutableStateFlow<Set<String>>(emptySet())
    val hiddenNoteCount: StateFlow<Int> = hiddenNotes.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun hideFromMargin(noteId: String) = hiddenNotes.update { it + noteId }
    fun showHiddenMarginNotes() { hiddenNotes.value = emptySet() }

    fun deleteNote(noteId: String) { viewModelScope.launch { users.deleteNote(noteId) } }

    /** For the wiki links and references inside margin notes. */
    val referenceParser: StateFlow<ReferenceParser?> = flow { emit(bible.referenceParser()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /**
     * Where every margin card goes, for the loaded chapters. Cards are placed per reader item, so an edit to one
     * note only changes the cards of one paragraph and the rest of the list does not recompose.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val margin: StateFlow<MarginLayout> = marginEnabled
        .flatMapLatest { on ->
            if (!on) flowOf(MarginLayout.EMPTY)
            else combine(
                users.observeNotes().map { notes -> notes.mapNotNull(::marginNote) },
                hiddenNotes,
                _state.map { it.items }.distinctUntilChanged(),
                _state.map { it.books }.distinctUntilChanged(),
            ) { notes, hidden, items, books ->
                val names = books.associate { it.id to it.name }
                MarginPlacement.place(items, notes.filter { it.id !in hidden }) { names[it] ?: "?" }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MarginLayout.EMPTY)

    private fun marginNote(note: Note): MarginNote? {
        val start = note.anchorStart ?: return null
        if (note.kind.isDated || note.isBlank) return null
        return MarginNote(
            id = note.id, title = note.title, body = note.body, chapterNote = note.kind == NoteKind.CHAPTER,
            start = start, end = note.anchorEnd ?: start,
        )
    }

    private val _events = Channel<ReaderEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** Loaded chapters in reading order with their items. */
    private data class Loaded(val book: Int, val chapter: Int, val items: List<ReaderItem>)

    private var loaded: List<Loaded> = emptyList()
    private val loadLock = Mutex()
    private var requestCounter = 0L
    private var flashJob: Job? = null
    private var crossRefJob: Job? = null
    private val savePosition = MutableSharedFlow<ReaderPosition>(extraBufferCapacity = 1)

    init {
        viewModelScope.launch {
            val books = bible.books()
            _state.update { it.copy(books = books) }
            val argBook: Int? = handle["book"]
            val argChapter: Int? = handle["chapter"]
            val argVerse: Int? = handle["verse"]
            if (argBook != null && argChapter != null) {
                open(argBook, argChapter, argVerse, restoreOffset = 0, exactItem = false)
            } else {
                val p = positions.current()
                open(p.book, p.chapter, p.verse, restoreOffset = p.scrollOffset, exactItem = true)
            }
        }
        viewModelScope.launch {
            combine(users.highlights, users.bookmarks, users.anchors, circleLayer) { h, b, a, layer ->
                Annotations(layer + h, b.map { it.verseId }.toSet(), a)
            }.collect { ann -> _state.update { it.copy(annotations = ann) } }
        }
        viewModelScope.launch {
            _state.map { CircleReaderPosition(it.currentBook, it.currentChapter, it.selection.minByOrNull { v -> v.value }?.verse) }
                .distinctUntilChanged().collect { _position.value = it }
        }
        viewModelScope.launch {
            savePosition.debounce(400).collect { positions.save(it) }
        }
    }

    // ----- reading time and "chapter read" (the habit engine) ----------------------------------------------------

    private val metas = java.util.concurrent.ConcurrentHashMap<ChapterRef, ReadingTracker.ChapterMeta>()
    private var tracker = ReadingTracker()
    private var readingDate = java.time.LocalDate.now()
    private var readingJob: kotlinx.coroutines.Job? = null

    /** The reader is on screen, the app is in the foreground and the screen is on. */
    @Volatile private var active = false
    @Volatile private var lastInteractionMs = 0L

    /** First..last visible list indices, updated by [onScrolled]. */
    @Volatile private var visibleRange = IntRange.EMPTY

    /** Set from the screen's lifecycle (resumed and screen on). Pausing saves the session so far. */
    fun setActive(isActive: Boolean) {
        if (active == isActive) return
        active = isActive
        if (active) {
            lastInteractionMs = System.currentTimeMillis()
            readingJob = viewModelScope.launch { readingLoop() }
        } else {
            readingJob?.cancel()
            readingJob = null
            flushSession()
        }
    }

    /** Any touch or scroll; reading time pauses after [IDLE_MS] without one. */
    fun onInteraction() {
        lastInteractionMs = System.currentTimeMillis()
    }

    private fun flushSession() {
        tracker.current()?.let { habit.saveReadingSession(it.startMs, it.endMs, it.seconds, it.verseStart, it.verseEnd) }
    }

    private suspend fun readingLoop() {
        while (true) {
            delay(1_000)
            val now = System.currentTimeMillis()
            if (!active || now - lastInteractionMs > IDLE_MS) continue
            val visible = visibleSpans()
            if (visible.isEmpty()) continue
            val date = java.time.LocalDate.now()
            if (date != readingDate) {
                flushSession()
                tracker = ReadingTracker()
                readingDate = date
            }
            val update = tracker.tick(now, visible) { metas[it] }
            update.closed?.let { habit.saveReadingSession(it.startMs, it.endMs, it.seconds, it.verseStart, it.verseEnd) }
            update.session?.let { snap ->
                // Save the first time at 5 s, then every 15 s of reading.
                if (snap.seconds == 5 || (snap.seconds > 0 && snap.seconds % 15 == 0)) {
                    habit.saveReadingSession(snap.startMs, snap.endMs, snap.seconds, snap.verseStart, snap.verseEnd)
                }
            }
            update.newlyRead.forEach { habit.chapterRead(it) }
        }
    }

    private fun visibleSpans(): List<ReadingTracker.Visible> {
        val items = _state.value.items
        val range = visibleRange
        if (items.isEmpty() || range.isEmpty()) return emptyList()
        val perChapter = LinkedHashMap<ChapterRef, IntArray>()
        for (i in range.first.coerceAtLeast(0)..range.last.coerceAtMost(items.lastIndex)) {
            val p = items[i] as? ReaderItem.Paragraph ?: continue
            for (v in p.verses) {
                val a = perChapter.getOrPut(ChapterRef(v.book, v.chapter)) { intArrayOf(Int.MAX_VALUE, 0) }
                a[0] = minOf(a[0], v.verse); a[1] = maxOf(a[1], v.verse)
            }
        }
        return perChapter.map { (ref, a) -> ReadingTracker.Visible(ref.book, ref.chapter, a[0], a[1]) }
    }

    override fun onCleared() {
        flushSession()
        super.onCleared()
    }

    /** Navigates to a passage (picker, search result, occurrence, cross reference). */
    fun jumpTo(book: Int, chapter: Int, verse: Int? = null) {
        viewModelScope.launch {
            clearSelection()
            open(book, chapter, verse, restoreOffset = 0, exactItem = false)
        }
    }

    private suspend fun open(book: Int, chapter: Int, verse: Int?, restoreOffset: Int, exactItem: Boolean) {
        val b = bible.books().firstOrNull { it.id == book } ?: bible.books().first()
        val c = chapter.coerceIn(1, b.chapterCount)
        _state.update { it.copy(loading = true, error = null) }
        loadLock.withLock {
            val list = ArrayList<Loaded>()
            val prev = bible.previousChapter(b.id, c)
            val next = bible.nextChapter(b.id, c)
            for ((bk, ch) in listOfNotNull(prev, b.id to c, next)) load(bk, ch)?.let { list += it }
            if (list.none { it.book == b.id && it.chapter == c }) {
                _state.update { it.copy(loading = false, error = "Chapter not found") }
                return
            }
            loaded = list
        }
        val items = flatItems()
        val target = findKey(items, b.id, c, verse, stepBackToHeading = !exactItem)
        val flash = if (verse != null && verse > 0 && !exactItem) VerseId.of(b.id, c, verse) else null
        _state.update {
            it.copy(
                loading = false,
                items = items,
                title = "${b.name} $c",
                currentBook = b.id,
                currentChapter = c,
                scrollRequest = ScrollRequest(++requestCounter, target, restoreOffset),
                flashVerse = flash,
            )
        }
        if (flash != null) {
            flashJob?.cancel()
            flashJob = viewModelScope.launch {
                delay(2500)
                _state.update { s -> s.copy(flashVerse = null) }
            }
        }
    }

    private suspend fun load(book: Int, chapter: Int): Loaded? = withContext(Dispatchers.Default) {
        val ch = bible.chapter(book, chapter) ?: return@withContext null
        metas[ChapterRef(book, chapter)] = ReadingTracker.ChapterMeta(
            verseCount = ch.verses.size,
            wordCount = ch.verses.sumOf { v -> v.text.split(' ', '\n').count { it.isNotBlank() } },
        )
        Loaded(book, chapter, ReaderBlocks.build(ch))
    }

    private fun flatItems(): List<ReaderItem> = loaded.flatMap { it.items }

    private fun findKey(items: List<ReaderItem>, book: Int, chapter: Int, verse: Int?, stepBackToHeading: Boolean): String {
        val header = items.first { it.book == book && it.chapter == chapter }
        if (verse == null || verse <= 0) return header.key
        val id = VerseId.of(book, chapter, verse)
        val idx = items.indexOfFirst { it is ReaderItem.Paragraph && id in it.verses }
        if (idx < 0) return header.key
        var i = idx
        if (stepBackToHeading) {
            // show the section heading(s) that precede the target paragraph
            val first = (items[idx] as ReaderItem.Paragraph).firstVerse
            while (i > 0 && (items[i - 1] as? ReaderItem.HeadingItem)?.verse == first) i--
        }
        return items[i].key
    }

    // ----- continuous scrolling ----------------------------------------------------------------------------

    /** Called by the list as the viewport changes. [firstIndex]/[lastIndex] are visible item indices. */
    fun onScrolled(firstIndex: Int, firstOffset: Int, lastIndex: Int) {
        val items = _state.value.items
        if (items.isEmpty()) return
        visibleRange = firstIndex..lastIndex
        lastInteractionMs = System.currentTimeMillis()
        val first = items.getOrNull(firstIndex) ?: return
        val book = _state.value.books.firstOrNull { it.id == first.book }
        if (book != null && (first.book != _state.value.currentBook || first.chapter != _state.value.currentChapter)) {
            _state.update { it.copy(title = "${book.name} ${first.chapter}", currentBook = first.book, currentChapter = first.chapter) }
        }
        val verse = when (first) {
            is ReaderItem.Paragraph -> first.firstVerse.verse
            is ReaderItem.HeadingItem -> first.verse.verse
            is ReaderItem.ChapterHeader -> 0
        }
        savePosition.tryEmit(ReaderPosition(first.book, first.chapter, verse, if (first is ReaderItem.Paragraph) firstOffset else 0))
        if (firstIndex <= 2) extend(forward = false)
        if (lastIndex >= items.size - 3) extend(forward = true)
    }

    private var extending = false

    private fun extend(forward: Boolean) {
        if (extending) return
        extending = true
        viewModelScope.launch {
            try {
                loadLock.withLock {
                    val edge = (if (forward) loaded.lastOrNull() else loaded.firstOrNull()) ?: return@withLock
                    val n = if (forward) bible.nextChapter(edge.book, edge.chapter) else bible.previousChapter(edge.book, edge.chapter)
                    n ?: return@withLock
                    val l = load(n.first, n.second) ?: return@withLock
                    var list = if (forward) loaded + l else listOf(l) + loaded
                    // keep a window around the current chapter so memory stays bounded
                    val cur = list.indexOfFirst { it.book == _state.value.currentBook && it.chapter == _state.value.currentChapter }
                    if (cur >= 0 && list.size > MAX_LOADED) {
                        val from = (cur - KEEP).coerceAtLeast(0)
                        val to = (cur + KEEP + 1).coerceAtMost(list.size)
                        list = list.subList(from, to)
                    }
                    loaded = list
                    _state.update { it.copy(items = flatItems()) }
                }
            } finally {
                extending = false
            }
        }
    }

    fun onScrollRequestHandled(id: Long) {
        _state.update { if (it.scrollRequest?.id == id) it.copy(scrollRequest = null) else it }
    }

    // ----- selection ---------------------------------------------------------------------------------------

    fun longPressVerse(verse: VerseId) {
        _state.update { s ->
            if (s.selection.isEmpty()) s.copy(selection = setOf(verse))
            else {
                // extend: fill the gap between the existing selection and the pressed verse
                val all = s.items.filterIsInstance<ReaderItem.Paragraph>().flatMap { it.verses }.distinct()
                val lo = minOf(verse.value, s.selection.minOf { it.value })
                val hi = maxOf(verse.value, s.selection.maxOf { it.value })
                s.copy(selection = s.selection + all.filter { it.value in lo..hi })
            }
        }
    }

    fun toggleVerse(verse: VerseId) {
        _state.update { s ->
            val sel = if (verse in s.selection) s.selection - verse else s.selection + verse
            s.copy(selection = sel)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selection = emptySet()) }
    }

    fun copySelection() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        viewModelScope.launch {
            _events.send(ReaderEvent.Copy(bible.shareText(sel)))
            clearSelection()
        }
    }

    fun shareSelection() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        viewModelScope.launch {
            val text = bible.shareText(sel)
            _events.send(ReaderEvent.Share(text, bible.label(sel.minBy { it.value })))
            clearSelection()
        }
    }

    /** Adds the selected verses (first to last) to the memory verses. */
    fun memorizeSelection() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        val start = sel.minOf { it.value }
        val end = sel.maxOf { it.value }
        viewModelScope.launch {
            val label = bible.label(VerseId(start), VerseId(end))
            val text = when (memory.add(start, end)) {
                is AddMemoryResult.Added -> "$label added to memory verses"
                is AddMemoryResult.AlreadyThere -> "$label is already in memory verses"
            }
            _events.send(ReaderEvent.Message(text))
            clearSelection()
        }
    }

    fun showCrossRefs() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        val start = sel.minOf { it.value }
        val end = sel.maxOf { it.value }
        crossRefJob?.cancel()
        crossRefJob = viewModelScope.launch {
            val label = bible.label(VerseId(start), VerseId(end))
            _state.update {
                it.copy(
                    crossRefs = CrossRefState(
                        verseStart = start,
                        verseEnd = end,
                        label = label,
                        loading = true,
                        refs = emptyList(),
                    ),
                )
            }
            val refs = bible.crossRefPreviews(VerseId(start))
            val myLinks = bookStudy.observeLinksForBible(start, end).first()
            val circles = if (circlesRepo.available) runCatching { circlesRepo.circles.first() }.getOrDefault(emptyList()) else emptyList()
            val circleLinks = loadMatchingCircleLinks(circles, start, end)
            val backlinks = modules.bibleBacklinks(start, end)
            val parser = runCatching { bible.referenceParser() }.getOrNull()
            val names = _state.value.books.associate { it.id to it.name }
            val books = modules.modules.value.filter { it.type == ModuleType.BOOK }
            val titles = books.associate { it.id to it.name }
            _state.update {
                it.copy(
                    crossRefs = CrossRefState(
                        verseStart = start,
                        verseEnd = end,
                        label = label,
                        loading = false,
                        refs = refs,
                        myLinks = myLinks,
                        circleLinks = circleLinks,
                        bookBacklinks = backlinks,
                        bookTitles = titles,
                        circles = circles,
                        parser = parser,
                        bibleBookNames = names,
                        installedBooks = books,
                    ),
                )
            }
        }
    }

    private suspend fun loadMatchingCircleLinks(
        circles: List<app.word.core.circles.Circle>,
        start: Int,
        end: Int,
    ): List<Triple<String, String, app.word.core.circles.CircleCrossLink>> = circles.flatMap { c ->
        runCatching { circlesRepo.crossRefs(c.id).first() }.getOrDefault(emptyList())
            .filter { x ->
                (x.sourceKind == "bible" && x.sourceStart <= end && x.sourceEnd >= start) ||
                    (x.targetKind == "bible" && x.targetStart <= end && x.targetEnd >= start)
            }
            .map { x -> Triple(c.id, c.name, x) }
    }.sortedByDescending { it.third.created ?: 0L }

    fun dismissCrossRefs() {
        crossRefJob?.cancel()
        _state.update { it.copy(crossRefs = null) }
    }

    fun openAddCrossLinkDialog() {
        _state.update { s -> s.copy(crossRefs = s.crossRefs?.copy(showAddDialog = true)) }
    }

    fun dismissAddCrossLinkDialog() {
        _state.update { s -> s.copy(crossRefs = s.crossRefs?.copy(showAddDialog = false)) }
    }

    fun createBibleCrossLink(draft: CrossLinkDraft) {
        val cr = _state.value.crossRefs ?: return
        viewModelScope.launch {
            val source = LinkEndpoint(
                kind = LinkEndpointKind.BIBLE,
                start = cr.verseStart,
                end = cr.verseEnd,
            )
            val cid = draft.circleId
            if (cid != null) {
                circlesRepo.addCrossRef(
                    cid = cid,
                    sourceKind = "bible",
                    sourceBookId = null,
                    sourceSection = null,
                    sourceStart = cr.verseStart,
                    sourceEnd = cr.verseEnd,
                    targetKind = if (draft.target.kind == LinkEndpointKind.BOOK) "book" else "bible",
                    targetBookId = draft.target.bookId,
                    targetSection = draft.target.section,
                    targetStart = draft.target.start,
                    targetEnd = draft.target.end,
                    sourceLabel = cr.label,
                    targetLabel = draft.targetLabel,
                    note = draft.note,
                ).onSuccess {
                    val updatedCircleLinks = loadMatchingCircleLinks(cr.circles, cr.verseStart, cr.verseEnd)
                    _state.update { s ->
                        s.copy(crossRefs = s.crossRefs?.copy(showAddDialog = false, circleLinks = updatedCircleLinks))
                    }
                    _events.send(ReaderEvent.Message("Circle cross-link shared"))
                }.onFailure {
                    _events.send(ReaderEvent.Message(it.message ?: "Couldn't share cross-link"))
                }
            } else {
                bookStudy.createCrossLink(
                    source = source,
                    target = draft.target,
                    sourceLabel = cr.label,
                    targetLabel = draft.targetLabel,
                    note = draft.note,
                )
                val updatedLinks = bookStudy.observeLinksForBible(cr.verseStart, cr.verseEnd).first()
                _state.update { s ->
                    s.copy(crossRefs = s.crossRefs?.copy(showAddDialog = false, myLinks = updatedLinks))
                }
                _events.send(ReaderEvent.Message("Cross-link saved"))
            }
        }
    }

    fun deleteCircleCrossLink(cid: String, xrefId: String) {
        val cr = _state.value.crossRefs ?: return
        viewModelScope.launch {
            circlesRepo.deleteCrossRef(cid, xrefId)
                .onSuccess {
                    val updatedCircleLinks = loadMatchingCircleLinks(cr.circles, cr.verseStart, cr.verseEnd)
                    _state.update { s -> s.copy(crossRefs = s.crossRefs?.copy(circleLinks = updatedCircleLinks)) }
                    _events.send(ReaderEvent.Message("Circle cross-link removed"))
                }
                .onFailure {
                    _events.send(ReaderEvent.Message(it.message ?: "Couldn't remove cross-link"))
                }
        }
    }

    fun deleteCrossLink(id: String) {
        val cr = _state.value.crossRefs ?: return
        viewModelScope.launch {
            bookStudy.deleteCrossLink(id)
            val updatedLinks = bookStudy.observeLinksForBible(cr.verseStart, cr.verseEnd).first()
            _state.update { s -> s.copy(crossRefs = s.crossRefs?.copy(myLinks = updatedLinks)) }
            _events.send(ReaderEvent.Message("Cross-link removed"))
        }
    }

    suspend fun loadSections(bookId: String): List<BookSection> = modules.tableOfContents(bookId)
    suspend fun loadBlocks(bookId: String, sectionIdx: Int): List<BookBlock> = modules.blocks(bookId, sectionIdx)
    suspend fun loadVersePreview(ref: BibleRef): String {
        val end = ref.endId ?: VerseId.of(ref.book, ref.lastChapter, VerseId.END_OF_CHAPTER)
        return bible.snippet(ref.startId, end).text
    }

    // ----- annotations --------------------------------------------------------------------------------------

    /** Applies a highlight colour to the selected verses; null clears. */
    fun highlightSelection(color: HighlightColor?) {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        viewModelScope.launch {
            users.setHighlight(sel, color)
            clearSelection()
        }
    }

    fun toggleBookmarkSelection() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        viewModelScope.launch {
            val added = users.toggleBookmarks(sel)
            _events.send(ReaderEvent.Message(if (added) "Bookmarked" else "Bookmark removed"))
            clearSelection()
        }
    }

    /** New note anchored to the selected verses (first to last). */
    fun noteFromSelection() {
        val sel = _state.value.selection
        if (sel.isEmpty()) return
        val start = sel.minOf { it.value }
        val end = sel.maxOf { it.value }
        viewModelScope.launch {
            _events.send(ReaderEvent.NewNote(NoteKind.VERSE, start, end))
            clearSelection()
        }
    }

    fun addChapterNote() {
        val s = _state.value
        val anchor = chapterAnchor(s.currentBook, s.currentChapter).value
        viewModelScope.launch { _events.send(ReaderEvent.NewNote(NoteKind.CHAPTER, anchor, anchor)) }
    }

    /** Opens the note(s) anchored at [verse]: straight to the editor for one, a chooser for several. */
    fun openNotesAt(verse: VerseId) {
        viewModelScope.launch { showNotes(users.notesCovering(verse), bible.label(verse)) }
    }

    fun openChapterNotes(book: Int = _state.value.currentBook, chapter: Int = _state.value.currentChapter) {
        viewModelScope.launch {
            val title = (bible.book(book)?.name ?: "") + " $chapter"
            showNotes(users.chapterNotes(book, chapter), title)
        }
    }

    private suspend fun showNotes(notes: List<Note>, title: String) {
        when (notes.size) {
            0 -> {}
            1 -> _events.send(ReaderEvent.OpenNote(notes[0].id))
            else -> _state.update { it.copy(notePicker = NotePickerState(title, notes)) }
        }
    }

    fun dismissNotePicker() = _state.update { it.copy(notePicker = null) }

    // ----- audio -------------------------------------------------------------------------------------------

    /** Plays the chapter shown in the title (the Listen action in the top bar). */
    fun listenToCurrentChapter() {
        val s = _state.value
        playback.playChapter(ChapterRef(s.currentBook, s.currentChapter))
    }

    /** Start time of [verse] in its chapter's audio: exact from the timings, else a character-count estimate. */
    private suspend fun startOf(verse: VerseId): Long {
        val ref = ChapterRef(verse.book, verse.chapter)
        timings.startsFor(ref)?.let { starts -> VerseTimings.startOf(starts, verse.verse)?.let { return it } }
        val chapter = bible.chapter(verse.book, verse.chapter) ?: return 0L
        audioCatalog.ensureLoaded()
        val durationMs = audioCatalog.entry(ref)?.durationMs ?: 0L
        val index = chapter.verses.indexOfFirst { it.number == verse.verse }.coerceAtLeast(0)
        return ApproxVerseOffset.offsetMs(chapter.verses.map { it.text }, index, durationMs)
    }

    /**
     * "Listen from here": starts (or seeks) the first selected verse's chapter at that verse's exact start time.
     * Falls back to a proportional estimate only for chapters without timings.
     */
    fun listenFromSelection() {
        val verse = _state.value.selection.minByOrNull { it.value } ?: return
        viewModelScope.launch {
            playback.playChapter(ChapterRef(verse.book, verse.chapter), startOf(verse))
            clearSelection()
        }
    }

    /** "Loop these verses": repeats the selected verses of the first selected verse's chapter. */
    fun loopSelection(repeats: Int) {
        val sel = _state.value.selection
        val first = sel.minByOrNull { it.value } ?: return
        val verses = sel.filter { it.book == first.book && it.chapter == first.chapter }.map { it.verse }
        val lo = verses.min()
        val hi = verses.max()
        val ref = ChapterRef(first.book, first.chapter)
        viewModelScope.launch {
            val starts = timings.startsFor(ref)
            val startMs = starts?.let { VerseTimings.startOf(it, lo) }
            if (starts == null || startMs == null) {
                _events.send(ReaderEvent.Message("Looping needs verse timings, which this chapter does not have."))
                return@launch
            }
            val endMs = VerseTimings.startOf(starts, hi + 1) ?: VerseLoopState.END_OF_CHAPTER
            playback.loopVerses(ref, lo, hi, startMs, endMs, repeats)
            clearSelection()
        }
    }

    fun cancelLoop() = playback.cancelLoop()

    /** Tap on a verse number: while audio is loaded for this chapter (playing or paused), seek to that verse. */
    fun seekToVerse(verse: VerseId) {
        val st = playback.state.value
        if (!st.hasMedia || st.chapter != ChapterRef(verse.book, verse.chapter)) return
        viewModelScope.launch { playback.seekTo(startOf(verse)) }
    }

    private companion object {
        const val MAX_LOADED = 12
        const val KEEP = 5
        const val IDLE_MS = 90_000L
    }
}
