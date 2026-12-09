package app.word.feature.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.circles.BookAction
import app.word.core.circles.BookReaderBridge
import app.word.core.circles.BookReaderLayer
import app.word.core.circles.Circle
import app.word.core.circles.CircleBookPosition
import app.word.core.circles.CircleCrossLink
import app.word.core.circles.CirclesRepository
import app.word.core.data.BibleRepository
import app.word.core.data.BookProgress
import app.word.core.data.BookStudyRepository
import app.word.core.data.Note
import app.word.core.data.ReaderSettings
import app.word.core.data.ReaderSettingsRepository
import app.word.core.data.UserRepository
import app.word.core.model.BibleRef
import app.word.core.model.BookAnchor
import app.word.core.model.CrossLink
import app.word.core.model.HighlightColor
import app.word.core.model.LinkEndpoint
import app.word.core.model.LinkEndpointKind
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import app.word.core.modules.BookBibleRef
import app.word.core.modules.BookBlock
import app.word.core.modules.BookSection
import app.word.core.modules.ModuleInfo
import app.word.core.modules.ModuleRepository
import app.word.core.modules.ModuleType
import app.word.core.tts.BookAudioGenerator
import app.word.core.tts.BookAudioManifest
import app.word.core.tts.BookAudioPackager
import app.word.core.tts.BookAudioPlayer
import app.word.core.tts.BookAudioState
import app.word.core.tts.BookAudioStore
import app.word.core.tts.GenerationProgress
import app.word.core.tts.TtsSettings
import app.word.core.tts.TtsSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RefPreviewState(
    val ref: BookBibleRef,
    val label: String,
    val verseText: String,
)

sealed interface BookReaderEvent {
    data class Copy(val text: String) : BookReaderEvent
    data class Share(val text: String, val subject: String) : BookReaderEvent
    data class Message(val text: String) : BookReaderEvent
}

data class BookReaderUiState(
    val loading: Boolean = true,
    val book: ModuleInfo? = null,
    val toc: List<BookSection> = emptyList(),
    val currentSection: Int = 0,
    val sectionTitle: String = "",
    val blocks: List<BookBlock> = emptyList(),
    val highlights: Map<Int, HighlightColor> = emptyMap(),
    val bookmarks: Set<Int> = emptySet(),
    val autoRefs: Map<Int, List<BookBibleRef>> = emptyMap(),
    val crossLinks: List<CrossLink> = emptyList(),
    val circleLinks: List<Pair<Circle, CircleCrossLink>> = emptyList(),
    val circleLayer: BookReaderLayer = BookReaderLayer(),
    val circles: List<Circle> = emptyList(),
    val circlesAvailable: Boolean = false,
    val notes: List<Note> = emptyList(),
    val selection: Set<Int> = emptySet(),
    val flashBlock: Int? = null,
    val scrollTargetBlock: Int? = null,
    val progress: BookProgress? = null,
    val refPreview: RefPreviewState? = null,
    val showCrossLinkDialog: Boolean = false,
    val parser: ReferenceParser? = null,
    val bibleBookNames: Map<Int, String> = emptyMap(),
    val installedBooks: List<ModuleInfo> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BookReaderViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val modules: ModuleRepository,
    private val bookStudy: BookStudyRepository,
    private val users: UserRepository,
    private val bible: BibleRepository,
    private val circlesRepo: CirclesRepository,
    private val audioPlayer: BookAudioPlayer,
    private val audioGenerator: BookAudioGenerator,
    private val audioStore: BookAudioStore,
    private val audioPackager: BookAudioPackager,
    ttsSettingsStore: TtsSettingsStore,
    settingsRepo: ReaderSettingsRepository,
    handle: SavedStateHandle,
) : ViewModel(), BookReaderBridge {

    val bookId: String = checkNotNull(handle["moduleId"])
    private val argSection: Int = handle.get<Int>("section") ?: 0
    private val argBlock: Int = handle.get<Int>("block") ?: 0

    val settings: StateFlow<ReaderSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, ReaderSettings())

    val audioState: StateFlow<BookAudioState> = audioPlayer.state
    val generationProgress: StateFlow<GenerationProgress?> = audioGenerator.progress
    val audioManifest: StateFlow<BookAudioManifest?> = audioStore.observeManifest(bookId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, audioStore.getManifest(bookId))
    val ttsSettings: StateFlow<TtsSettings> = ttsSettingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, TtsSettings())

    private val sectionFlow = MutableStateFlow(argSection)
    private val _state = MutableStateFlow(BookReaderUiState(circlesAvailable = circlesRepo.available))
    val state: StateFlow<BookReaderUiState> = _state.asStateFlow()

    private val _bookPosition = MutableStateFlow(CircleBookPosition(bookId, argSection, argBlock.takeIf { it > 0 }))
    override val bookPosition: StateFlow<CircleBookPosition> = _bookPosition.asStateFlow()

    private val _pendingBookAction = MutableStateFlow<BookAction?>(null)
    override val pendingBookAction: StateFlow<BookAction?> = _pendingBookAction.asStateFlow()

    private val _events = MutableSharedFlow<BookReaderEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<BookReaderEvent> = _events

    override fun followBookTo(section: Int, block: Int) = goToSection(section, block)
    override fun setBookCircleLayer(layer: BookReaderLayer) {
        _state.update { it.copy(circleLayer = layer) }
    }
    override fun requestBookAction(action: BookAction) {
        _pendingBookAction.value = action
    }
    override fun clearBookAction() {
        _pendingBookAction.value = null
    }

    init {
        if (circlesRepo.available) {
            viewModelScope.launch {
                circlesRepo.circles.catch { emit(emptyList()) }.collect { cs ->
                    _state.update { it.copy(circles = cs) }
                }
            }
            viewModelScope.launch {
                combine(
                    circlesRepo.circles.catch { emit(emptyList()) },
                    sectionFlow,
                ) { cs, sec -> cs to sec }
                    .flatMapLatest { (cs, sec) ->
                        if (cs.isEmpty()) flowOf(emptyList())
                        else combine(
                            cs.map { c ->
                                circlesRepo.crossRefs(c.id).catch { emit(emptyList()) }.map { xrefs ->
                                    xrefs.filter { x ->
                                        (x.sourceKind == "book" && x.sourceBookId == bookId && x.sourceSection == sec) ||
                                            (x.targetKind == "book" && x.targetBookId == bookId && x.targetSection == sec)
                                    }.map { x -> c to x }
                                }
                            },
                        ) { parts -> parts.toList().flatten().sortedByDescending { it.second.created ?: 0L } }
                    }
                    .collect { links -> _state.update { it.copy(circleLinks = links) } }
            }
        }
        viewModelScope.launch {
            val info = modules.module(bookId)
            val toc = modules.tableOfContents(bookId)
            val parser = runCatching { bible.referenceParser() }.getOrNull()
            val names = runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap())
            val initialProgress = bookStudy.observeProgress(bookId).first()
            val initialSec = if (argSection == 0 && argBlock == 0 && initialProgress != null) {
                initialProgress.section.coerceIn(0, (toc.size - 1).coerceAtLeast(0))
            } else {
                argSection.coerceIn(0, (toc.size - 1).coerceAtLeast(0))
            }
            val initialBlk = if (argSection == 0 && argBlock == 0 && initialProgress != null) {
                initialProgress.block
            } else {
                argBlock
            }

            _state.update {
                it.copy(
                    book = info,
                    toc = toc,
                    parser = parser,
                    bibleBookNames = names,
                    installedBooks = modules.modules.value.filter { m -> m.type == ModuleType.BOOK },
                )
            }
            loadSection(initialSec, targetBlock = initialBlk)
        }

        viewModelScope.launch {
            modules.modules.collect { all ->
                val books = all.filter { it.type == ModuleType.BOOK }
                val updated = books.firstOrNull { it.id == bookId }
                _state.update { it.copy(installedBooks = books, book = updated ?: it.book) }
            }
        }

        viewModelScope.launch {
            sectionFlow.flatMapLatest { sec ->
                if (bookId.isBlank()) flowOf(Unit)
                else combine(
                    bookStudy.observeSectionHighlights(bookId, sec),
                    bookStudy.observeSectionBookmarks(bookId, sec),
                    bookStudy.observeLinksForBookSection(bookId, sec),
                    users.observeBookSectionNotes(bookId, sec),
                    bookStudy.observeProgress(bookId),
                ) { highlights, bookmarks, crossLinks, notes, progress ->
                    val hlMap = LinkedHashMap<Int, HighlightColor>()
                    for (h in highlights) {
                        for (b in h.blockStart..h.blockEnd) {
                            hlMap[b] = h.color
                        }
                    }
                    _state.update {
                        it.copy(
                            highlights = hlMap,
                            bookmarks = bookmarks.map { b -> b.block }.toSet(),
                            crossLinks = crossLinks,
                            notes = notes,
                            progress = progress,
                        )
                    }
                }
            }.collect { }
        }
    }

    fun goToSection(sectionIdx: Int, targetBlock: Int = 0) {
        val toc = _state.value.toc
        if (toc.isEmpty()) return
        val clamped = sectionIdx.coerceIn(0, toc.lastIndex)
        viewModelScope.launch {
            loadSection(clamped, targetBlock)
        }
    }

    private suspend fun loadSection(sectionIdx: Int, targetBlock: Int) {
        _state.update { it.copy(loading = true, selection = emptySet()) }
        sectionFlow.value = sectionIdx
        val blocks = modules.blocks(bookId, sectionIdx)
        val refs = modules.refsInSection(bookId, sectionIdx).groupBy { it.blockIdx }
        val tocEntry = _state.value.toc.firstOrNull { it.index == sectionIdx }
        val secTitle = tocEntry?.title ?: "Section ${sectionIdx + 1}"
        _state.update {
            it.copy(
                loading = false,
                currentSection = sectionIdx,
                sectionTitle = secTitle,
                blocks = blocks,
                autoRefs = refs,
                scrollTargetBlock = targetBlock.takeIf { b -> b > 0 },
                flashBlock = targetBlock.takeIf { b -> b > 0 },
            )
        }
        _bookPosition.value = CircleBookPosition(bookId, sectionIdx, targetBlock.takeIf { b -> b > 0 })
        bookStudy.savePosition(
            bookId = bookId,
            section = sectionIdx,
            block = targetBlock.coerceAtLeast(0),
            markSectionRead = true,
        )
        if (targetBlock > 0) {
            viewModelScope.launch {
                delay(1_400)
                _state.update { if (it.flashBlock == targetBlock) it.copy(flashBlock = null) else it }
            }
        }
    }

    fun consumeScrollTarget() {
        _state.update { it.copy(scrollTargetBlock = null) }
    }

    fun toggleSelectBlock(blockIdx: Int) {
        _state.update {
            val next = if (blockIdx in it.selection) it.selection - blockIdx else it.selection + blockIdx
            it.copy(selection = next)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selection = emptySet()) }
    }

    fun highlightSelection(color: HighlightColor?) {
        val s = _state.value
        if (s.selection.isEmpty()) return
        viewModelScope.launch {
            bookStudy.setHighlight(bookId, s.currentSection, s.selection, color)
            clearSelection()
        }
    }

    fun toggleBookmarkSelection() {
        val s = _state.value
        val sel = s.selection.sorted()
        if (sel.isEmpty()) return
        viewModelScope.launch {
            val allBookmarked = sel.all { it in s.bookmarks }
            for (b in sel) {
                val isMarked = b in s.bookmarks
                if (allBookmarked && isMarked) {
                    bookStudy.toggleBookmark(bookId, s.currentSection, b)
                } else if (!allBookmarked && !isMarked) {
                    bookStudy.toggleBookmark(bookId, s.currentSection, b)
                }
            }
            _events.tryEmit(BookReaderEvent.Message(if (allBookmarked) "Bookmark removed" else "Bookmarked"))
            clearSelection()
        }
    }

    fun selectionRangeAndQuote(): Pair<IntRange, String>? {
        val s = _state.value
        val sel = s.selection.sorted()
        if (sel.isEmpty()) return null
        val quote = s.blocks
            .filter { it.blockIdx in s.selection }
            .joinToString("\n\n") { it.text.trim() }
            .take(500)
        return (sel.first()..sel.last()) to quote
    }

    fun currentSourceAnchorLabel(): String {
        val s = _state.value
        val title = s.book?.name.orEmpty().ifBlank { bookId }
        val sel = s.selection.sorted()
        return BookAnchor(
            bookId = bookId,
            bookTitle = title,
            section = s.currentSection,
            sectionTitle = s.sectionTitle,
            start = sel.firstOrNull() ?: 0,
            end = sel.lastOrNull() ?: 0,
        ).formatLabel()
    }

    fun copySelection() {
        val (_, quote) = selectionRangeAndQuote() ?: return
        val label = currentSourceAnchorLabel()
        _events.tryEmit(BookReaderEvent.Copy("$quote\n— $label"))
        _events.tryEmit(BookReaderEvent.Message("Copied"))
        clearSelection()
    }

    fun shareSelection() {
        val (_, quote) = selectionRangeAndQuote() ?: return
        val label = currentSourceAnchorLabel()
        _events.tryEmit(BookReaderEvent.Share("$quote\n— $label", label))
        clearSelection()
    }

    fun tapInlineBibleRef(ref: BookBibleRef) {
        viewModelScope.launch {
            val snippet = runCatching { bible.snippet(VerseId(ref.verseStart), VerseId(ref.verseEnd)) }.getOrNull()
            val label = snippet?.label ?: ref.excerpt
            val text = snippet?.text ?: ""
            _state.update { it.copy(refPreview = RefPreviewState(ref, label, text)) }
        }
    }

    fun dismissRefPreview() {
        _state.update { it.copy(refPreview = null) }
    }

    fun saveAutoRefAsCrossLink(preview: RefPreviewState) {
        val s = _state.value
        viewModelScope.launch {
            val source = LinkEndpoint(
                kind = LinkEndpointKind.BOOK,
                bookId = bookId,
                section = preview.ref.sectionIdx,
                start = preview.ref.blockIdx,
                end = preview.ref.blockIdx,
            )
            val target = LinkEndpoint(
                kind = LinkEndpointKind.BIBLE,
                start = preview.ref.verseStart,
                end = preview.ref.verseEnd,
            )
            val srcLabel = BookAnchor(
                bookId = bookId,
                bookTitle = s.book?.name.orEmpty(),
                section = preview.ref.sectionIdx,
                sectionTitle = preview.ref.sectionTitle.ifBlank { s.sectionTitle },
                start = preview.ref.blockIdx,
                end = preview.ref.blockIdx,
            ).formatLabel()
            bookStudy.createCrossLink(
                source = source,
                target = target,
                sourceLabel = srcLabel,
                targetLabel = preview.label,
            )
            _state.update { it.copy(refPreview = null) }
            _events.tryEmit(BookReaderEvent.Message("Cross-link saved"))
        }
    }

    fun openCrossLinkDialog() {
        _state.update { it.copy(showCrossLinkDialog = true) }
    }

    fun dismissCrossLinkDialog() {
        _state.update { it.copy(showCrossLinkDialog = false) }
    }

    fun saveCrossLinkDraft(draft: CrossLinkDraft) {
        val s = _state.value
        val sel = s.selection.sorted()
        val start = sel.firstOrNull() ?: 0
        val end = sel.lastOrNull() ?: 0
        val source = LinkEndpoint(
            kind = LinkEndpointKind.BOOK,
            bookId = bookId,
            section = s.currentSection,
            start = start,
            end = end,
        )
        val sourceLabel = currentSourceAnchorLabel()
        viewModelScope.launch {
            if (draft.circleId != null) {
                circlesRepo.addCrossRef(
                    cid = draft.circleId,
                    sourceKind = "book",
                    sourceBookId = bookId,
                    sourceSection = s.currentSection,
                    sourceStart = start,
                    sourceEnd = end,
                    targetKind = if (draft.target.kind == LinkEndpointKind.BOOK) "book" else "bible",
                    targetBookId = draft.target.bookId,
                    targetSection = draft.target.section,
                    targetStart = draft.target.start,
                    targetEnd = draft.target.end,
                    sourceLabel = sourceLabel,
                    targetLabel = draft.targetLabel,
                    note = draft.note,
                ).onSuccess {
                    _state.update { it.copy(showCrossLinkDialog = false) }
                    clearSelection()
                    _events.tryEmit(BookReaderEvent.Message("Circle cross-link shared"))
                }.onFailure {
                    _events.tryEmit(BookReaderEvent.Message(it.message ?: "Couldn't share cross-link"))
                }
            } else {
                bookStudy.createCrossLink(
                    source = source,
                    target = draft.target,
                    sourceLabel = sourceLabel,
                    targetLabel = draft.targetLabel,
                    note = draft.note,
                )
                _state.update { it.copy(showCrossLinkDialog = false) }
                clearSelection()
                _events.tryEmit(BookReaderEvent.Message("Cross-link saved"))
            }
        }
    }

    fun deleteCircleCrossLink(cid: String, xrefId: String) {
        viewModelScope.launch {
            circlesRepo.deleteCrossRef(cid, xrefId)
                .onSuccess { _events.tryEmit(BookReaderEvent.Message("Circle cross-link removed")) }
                .onFailure { _events.tryEmit(BookReaderEvent.Message(it.message ?: "Couldn't delete link")) }
        }
    }

    fun requestShareQuote() {
        val (range, quote) = selectionRangeAndQuote() ?: return
        val s = _state.value
        requestBookAction(
            BookAction.ShareQuote(
                bookId = bookId,
                bookTitle = s.book?.name.orEmpty().ifBlank { bookId },
                section = s.currentSection,
                sectionTitle = s.sectionTitle,
                blockStart = range.first,
                blockEnd = range.last,
                quote = quote,
            ),
        )
        clearSelection()
    }

    fun requestCircleNote() {
        val (range, quote) = selectionRangeAndQuote() ?: return
        val s = _state.value
        requestBookAction(
            BookAction.CreateSharedNote(
                bookId = bookId,
                bookTitle = s.book?.name.orEmpty().ifBlank { bookId },
                section = s.currentSection,
                sectionTitle = s.sectionTitle,
                blockStart = range.first,
                blockEnd = range.last,
                quote = quote,
            ),
        )
        clearSelection()
    }

    fun deleteCrossLink(id: String) {
        viewModelScope.launch {
            bookStudy.deleteCrossLink(id)
            _events.tryEmit(BookReaderEvent.Message("Cross-link removed"))
        }
    }

    suspend fun loadSections(otherBookId: String): List<BookSection> = modules.tableOfContents(otherBookId)
    suspend fun loadBlocks(otherBookId: String, sectionIdx: Int): List<BookBlock> = modules.blocks(otherBookId, sectionIdx)
    suspend fun loadVersePreview(ref: BibleRef): String {
        val end = ref.endId ?: VerseId.of(ref.book, ref.lastChapter, VerseId.END_OF_CHAPTER)
        return bible.snippet(ref.startId, end).text
    }

    // ── Audiobook & TTS controls ───────────────────────────────────────────────

    fun toggleAudio() {
        val sec = _state.value.currentSection
        val startBlk = _state.value.blocks.firstOrNull()?.blockIdx ?: 1
        audioPlayer.togglePlayPause(bookId, sec, fallbackBlockIdx = startBlk)
    }

    fun playFromBlock(blockIdx: Int) {
        audioPlayer.play(bookId, _state.value.currentSection, startBlockIdx = blockIdx)
        clearSelection()
    }

    fun skipAudioParagraph(delta: Int) = audioPlayer.skipParagraph(delta)

    fun cycleAudioSpeed() {
        val steps = listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f)
        val cur = audioState.value.speed
        val next = steps.firstOrNull { it > cur + 0.05f } ?: steps.first()
        audioPlayer.setSpeed(next)
    }

    fun stopAudio() = audioPlayer.stop()

    fun clearAudioError() = audioPlayer.clearError()

    fun generateCurrentChapter() {
        audioGenerator.generateChapter(bookId, _state.value.currentSection, force = true)
    }

    fun generateWholeBook() {
        audioGenerator.generateWholeBook(bookId, skipExisting = true)
    }

    fun cancelGeneration() = audioGenerator.cancel()

    fun clearGenerationStatus() = audioGenerator.clearFinished()

    fun bookAudioSizeBytes(): Long = audioStore.bookAudioSizeBytes(bookId)

    fun deleteBookAudio() {
        viewModelScope.launch {
            if (audioState.value.bookId == bookId) audioPlayer.stop()
            audioStore.deleteBookAudio(bookId)
            _events.tryEmit(BookReaderEvent.Message("Saved audiobook deleted"))
        }
    }

    fun exportAudioPack(uri: Uri) {
        viewModelScope.launch {
            val res = runCatching {
                val out = appContext.contentResolver.openOutputStream(uri)
                    ?: error("Could not write to that file.")
                out.use { audioPackager.exportPack(bookId, it) }
            }
            _events.tryEmit(
                BookReaderEvent.Message(
                    res.fold(
                        { n -> "Exported $n chapter${if (n == 1) "" else "s"} to audio pack" },
                        { e -> "Export failed: ${e.message ?: "error"}" },
                    ),
                ),
            )
        }
    }

    fun importAudioPack(uri: Uri) {
        viewModelScope.launch {
            val res = runCatching {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: error("Could not open that file.")
                input.use {
                    audioPackager.importPack(
                        input = it,
                        installedBooks = _state.value.installedBooks,
                        targetBookIdOverride = bookId,
                    )
                }
            }
            _events.tryEmit(
                BookReaderEvent.Message(
                    res.fold(
                        { r -> "Imported ${r.chapterCount} chapter${if (r.chapterCount == 1) "" else "s"} of audio" },
                        { e -> "Import failed: ${e.message ?: "error"}" },
                    ),
                ),
            )
        }
    }
}
