package app.word.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.data.AddMemoryResult
import app.word.core.data.BibleRepository
import app.word.core.data.MemoryRepository
import app.word.core.designsystem.fluid.Button
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.scriptureTextStyle
import app.word.core.model.BibleRef
import app.word.core.model.ReferenceParser
import app.word.core.model.VerseId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the verse sheet shows for a tapped reference. [first]..[last] is the range actually loaded (the reference may be cut at 40 verses). */
data class RefSheetUi(val label: String, val text: String, val first: Int, val last: Int, val truncated: Boolean) {
    val found: Boolean get() = text.isNotBlank()
    val book: Int get() = first / 1_000_000
    val chapter: Int get() = first / 1_000 % 1_000
    val verse: Int get() = (first % 1_000).coerceAtLeast(1)
}

/**
 * The verse sheet behind a tapped reference in a catechism answer: the verse text, "Open in reader" and "Memorize this
 * verse". One per screen; [parser] finds the references in answers.
 */
@HiltViewModel
class RefSheetViewModel @Inject constructor(
    private val bible: BibleRepository,
    private val memory: MemoryRepository,
) : ViewModel() {
    val parser: StateFlow<ReferenceParser?> = flow { emit(runCatching { bible.referenceParser() }.getOrNull()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _sheet = MutableStateFlow<RefSheetUi?>(null)
    val sheet: StateFlow<RefSheetUi?> = _sheet.asStateFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun show(ref: BibleRef) {
        viewModelScope.launch {
            val start = ref.startId
            val end = ref.endId ?: start
            val (verses, truncated) = runCatching { bible.verseRange(start, end, MemoryRepository.MAX_VERSES) }.getOrDefault(emptyList<Pair<Int, String>>() to false)
            _sheet.value = if (verses.isEmpty()) RefSheetUi(runCatching { bible.label(start, end) }.getOrDefault("Reference"), "", start.value, start.value, false)
            else RefSheetUi(
                runCatching { bible.label(VerseId(verses.first().first), VerseId(verses.last().first)) }.getOrDefault("Reference"),
                verses.joinToString(" ") { it.second }, verses.first().first, verses.last().first, truncated,
            )
        }
    }

    fun dismiss() { _sheet.value = null }

    fun memorize() {
        val s = _sheet.value ?: return
        viewModelScope.launch {
            _messages.send(
                when (memory.add(s.first, s.last)) {
                    is AddMemoryResult.Added -> "${s.label} added to memory verses"
                    is AddMemoryResult.AlreadyThere -> "${s.label} is already in memory verses"
                },
            )
            _sheet.value = null
        }
    }
}

/** The verse sheet for [viewModel]'s current reference; nothing when none is open. Messages go to [onMessage]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefSheetHost(viewModel: RefSheetViewModel, onOpenReader: (book: Int, chapter: Int, verse: Int) -> Unit, onMessage: (String) -> Unit) {
    LaunchedEffect(viewModel) { viewModel.messages.collect(onMessage) }
    val sheet by viewModel.sheet.collectAsStateWithLifecycle()
    val s = sheet ?: return
    ModalBottomSheet(onDismissRequest = viewModel::dismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(s.label, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(
                    if (s.found) s.text + if (s.truncated) " …" else "" else "This passage is not in the Bible text on this device.",
                    style = scriptureTextStyle(fontSizeSp = 18f, lineHeightMultiplier = 1.5f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.dismiss(); onOpenReader(s.book, s.chapter, s.verse) },
                    modifier = Modifier.weight(1f),
                ) { Text("Open in reader") }
                Button(onClick = viewModel::memorize, modifier = Modifier.weight(1f), enabled = s.found) { Text("Memorize this verse") }
            }
        }
    }
}
