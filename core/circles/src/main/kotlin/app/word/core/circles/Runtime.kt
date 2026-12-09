package app.word.core.circles

import app.word.core.data.BibleRepository
import app.word.core.model.HighlightColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Reference text for verse ranges ("John 3:16-18") using the bundled book names. */
@Singleton
class VerseLabels @Inject constructor(private val bible: BibleRepository) {
    @Volatile private var names: Map<Int, String>? = null

    suspend fun names(): Map<Int, String> = names ?: runCatching { bible.books().associate { it.id to it.name } }.getOrDefault(emptyMap()).also { if (it.isNotEmpty()) names = it }

    suspend fun label(r: VerseRange): String {
        val n = names()
        return Extras.rangeLabel(r) { n[it] ?: "Book $it" }
    }
}

/** A circle's study that the user is leading or following in the reader. */
data class StudyRef(val cid: String, val sid: String)

/**
 * Follow-me state that must outlive a screen (S4): which study the user leads or follows, and whether a follower
 * stepped away from the leader ("Back to leader" clears it).
 */
@Singleton
class FollowSession @Inject constructor() {
    data class State(val leading: StudyRef? = null, val following: StudyRef? = null, val away: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** The circle whose members' highlights the reader shows (S5), or null for none. */
    val layerCircle = MutableStateFlow<String?>(null)

    fun startLeading(ref: StudyRef) { _state.value = State(leading = ref) }
    fun stopLeading() { _state.value = _state.value.copy(leading = null) }
    fun startFollowing(ref: StudyRef) { _state.value = State(following = ref) }
    fun stopFollowing() { _state.value = State() }
    fun setAway(away: Boolean) { _state.value = _state.value.copy(away = away) }
}

/** One person's highlight over a verse range, for the reader's circle layer. */
data class LayerRange(val range: VerseRange, val color: HighlightColor, val uid: String)

/** What the reader's circle layer shows: highlight colours per verse range, and margin notes per verse. */
data class ReaderLayer(val ranges: List<LayerRange> = emptyList(), val margin: Map<Int, List<Pair<String, String>>> = emptyMap())

/** The verse-menu actions of Circles that need a dialog, requested by the reader and handled by the Circles overlay. */
sealed interface VerseAction {
    val range: VerseRange
    data class Share(override val range: VerseRange) : VerseAction
    data class VerseOfWeek(override val range: VerseRange) : VerseAction
}

/** The reader's position, for leading a study. [verse] is the first selected verse, if any. */
data class CircleReaderPosition(val book: Int, val chapter: Int, val verse: Int?)

/**
 * What the Circles overlay may do in the reader, without the Circles module depending on the reader. The reader's
 * view model implements it.
 */
interface ReaderBridge {
    val position: StateFlow<CircleReaderPosition>
    fun followTo(book: Int, chapter: Int, verse: Int?)
    fun setCircleLayer(layer: ReaderLayer)
    val pendingAction: StateFlow<VerseAction?>
    fun requestAction(action: VerseAction)
    fun clearAction()
}

/** One member's highlight over a paragraph range in a shared circle book. */
data class BookLayerRange(val section: Int, val blockStart: Int, val blockEnd: Int, val color: HighlightColor, val uid: String)

/** Circle overlay highlight data shown inside [BookReaderScreen]. */
data class BookReaderLayer(
    val ranges: List<BookLayerRange> = emptyList(),
    val margin: Map<Int, List<Pair<String, String>>> = emptyMap(),
)

/** Book paragraph actions routed to the Circles overlay. */
sealed interface BookAction {
    val bookId: String
    val bookTitle: String
    val section: Int
    val sectionTitle: String
    val blockStart: Int
    val blockEnd: Int
    val quote: String

    data class ShareQuote(
        override val bookId: String,
        override val bookTitle: String,
        override val section: Int,
        override val sectionTitle: String,
        override val blockStart: Int,
        override val blockEnd: Int,
        override val quote: String,
    ) : BookAction

    data class CreateSharedNote(
        override val bookId: String,
        override val bookTitle: String,
        override val section: Int,
        override val sectionTitle: String,
        override val blockStart: Int,
        override val blockEnd: Int,
        override val quote: String,
    ) : BookAction
}

/** Current position in the book reader, used by Circles follow-me & book layers. */
data class CircleBookPosition(val bookId: String, val section: Int, val block: Int?)

/** Bridge implemented by BookReaderViewModel for Circles overlay interaction. */
interface BookReaderBridge {
    val bookPosition: StateFlow<CircleBookPosition>
    fun followBookTo(section: Int, block: Int)
    fun setBookCircleLayer(layer: BookReaderLayer)
    val pendingBookAction: StateFlow<BookAction?>
    fun requestBookAction(action: BookAction)
    fun clearBookAction()
}

internal fun HighlightColor.Companion.orYellow(id: String?): HighlightColor = fromId(id) ?: HighlightColor.YELLOW
