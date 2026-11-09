package app.word.feature.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.BibleRepository
import app.word.core.data.UserRepository
import app.word.core.data.VerseFlag
import app.word.core.data.VerseTimingsRepository
import app.word.core.media.PlaybackController
import app.word.core.model.ChapterRef
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One verse in the study queue, with its reference and text ready to show. */
data class FlagItem(val flag: VerseFlag, val label: String, val text: String)

data class FlagQueueState(val loaded: Boolean = false, val items: List<FlagItem> = emptyList())

/** The study queue: verses flagged while listening, newest first. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FlagQueueViewModel @Inject constructor(
    private val users: UserRepository,
    private val bible: BibleRepository,
    private val timings: VerseTimingsRepository,
    private val controller: PlaybackController,
) : ViewModel() {
    val state: StateFlow<FlagQueueState> = users.flags.mapLatest { flags ->
        FlagQueueState(
            loaded = true,
            items = flags.map { f ->
                val label = bible.label(f.verse).removeSuffix(":0")
                val text = if (f.verse.verse == 0) "" else bible.verse(f.verse)?.text.orEmpty()
                FlagItem(f, label, text)
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FlagQueueState())

    private val _removed = MutableSharedFlow<FlagItem>(extraBufferCapacity = 4)

    /** Emits a just-removed item so the screen can offer Undo. */
    val removed: SharedFlow<FlagItem> = _removed.asSharedFlow()

    init { controller.connect() }

    /** Done with this verse: takes it out of the queue. */
    fun done(item: FlagItem) {
        viewModelScope.launch {
            users.removeFlag(item.flag.verse)
            _removed.emit(item)
        }
    }

    fun undo(item: FlagItem) {
        viewModelScope.launch { users.restoreFlag(item.flag) }
    }

    /** Plays the chapter from the start of the flagged verse (or where it was flagged, without verse timings). */
    fun listen(item: FlagItem) {
        val v = item.flag.verse
        val chapter = ChapterRef(v.book, v.chapter)
        viewModelScope.launch {
            val starts = if (v.verse > 0) timings.startsFor(chapter) else null
            val position = starts?.getOrNull(v.verse - 1)?.toLong() ?: item.flag.positionMs ?: 0L
            controller.playChapter(chapter, position)
        }
    }
}
