package app.word.feature.circles

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.circles.BookAction
import app.word.core.circles.BookLayerRange
import app.word.core.circles.BookReaderBridge
import app.word.core.circles.BookReaderLayer
import app.word.core.circles.BookRef
import app.word.core.circles.Circle
import app.word.core.circles.CirclesRepository
import app.word.core.circles.Extras
import app.word.core.circles.FollowSession
import app.word.core.circles.Member
import app.word.core.circles.MemberLayer
import app.word.core.circles.SharedBookQuote
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton
import app.word.core.model.HighlightColor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CirclesBookReaderViewModel @Inject constructor(
    private val repo: CirclesRepository,
    val session: FollowSession,
) : ViewModel() {
    val available = repo.available
    val circles: StateFlow<List<Circle>> = repo.circles.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val myUid: String? get() = repo.me?.uid

    fun bookLayers(cid: String, bookId: String): Flow<List<MemberLayer>> = repo.bookLayers(cid, bookId)
    fun members(cid: String): Flow<List<Member>> = repo.members(cid)
    fun circle(cid: String): Flow<Circle?> = repo.circle(cid)

    suspend fun shareQuote(cid: String, action: BookAction.ShareQuote, comment: String): Result<Unit> =
        repo.shareBookQuote(
            cid,
            SharedBookQuote(
                bookId = action.bookId,
                bookTitle = action.bookTitle,
                section = action.section,
                sectionTitle = action.sectionTitle,
                start = action.blockStart,
                end = action.blockEnd,
                quote = action.quote,
                comment = comment,
            ),
        )

    suspend fun createSharedNote(cid: String, action: BookAction.CreateSharedNote, title: String): Result<String> {
        val body = if (action.quote.isNotBlank()) "> ${action.quote.replace("\n", "\n> ")}\n\n" else ""
        val fallbackTitle = action.sectionTitle.ifBlank { action.bookTitle }.ifBlank { "Shared book note" }
        return repo.createBookNote(
            cid = cid,
            title = title.ifBlank { fallbackTitle },
            bookRef = BookRef(
                bookId = action.bookId,
                bookTitle = action.bookTitle,
                section = action.section,
                sectionTitle = action.sectionTitle,
                start = action.blockStart,
                end = action.blockEnd,
                quote = action.quote.take(500),
            ),
            body = body,
        )
    }
}

/**
 * Circles integration overlaid on [BookReaderScreen]: Circle book highlight layer selector at top-end,
 * plus Share-quote and Create-shared-note dialogs triggered from the paragraph selection toolbar.
 */
@Composable
fun BoxScope.CirclesBookReaderOverlay(
    bridge: BookReaderBridge,
    onOpenCircleNote: (cid: String, nid: String) -> Unit,
    vm: CirclesBookReaderViewModel = hiltViewModel(),
) {
    if (!vm.available) return
    val circles by vm.circles.collectAsStateWithLifecycle()
    val layerCircle by vm.session.layerCircle.collectAsStateWithLifecycle()
    val pos by bridge.bookPosition.collectAsStateWithLifecycle()
    val action by bridge.pendingBookAction.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(layerCircle, pos.bookId) {
        val cid = layerCircle
        if (cid == null || pos.bookId.isBlank()) {
            bridge.setBookCircleLayer(BookReaderLayer())
            return@LaunchedEffect
        }
        combine(
            vm.bookLayers(cid, pos.bookId),
            vm.members(cid),
            vm.circle(cid),
        ) { layers, members, circle -> Triple(layers, members, circle) }.collect { (layers, members, circle) ->
            val order = circle?.members ?: members.map { it.uid }
            val ranges = layers.filter { it.uid != vm.myUid }.flatMap { l ->
                val color = HighlightColor.fromId(Extras.personColor(l.uid, order)) ?: HighlightColor.YELLOW
                Extras.parseBookLayerItems(l.items).map { span ->
                    BookLayerRange(span.section, span.blockStart, span.blockEnd, color, l.uid)
                }
            }
            bridge.setBookCircleLayer(BookReaderLayer(ranges))
        }
    }
    DisposableEffect(Unit) { onDispose { bridge.setBookCircleLayer(BookReaderLayer()) } }

    if (circles.isNotEmpty()) {
        Column(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)) {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.Groups, "Circles in the book reader")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Text(
                    "Circle book highlights",
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
                DropdownMenuItem(
                    text = { Text("Off") },
                    leadingIcon = { RadioButton(layerCircle == null, onClick = null) },
                    onClick = { menu = false; vm.session.layerCircle.value = null },
                )
                circles.forEach { c ->
                    DropdownMenuItem(
                        text = { Text(c.name) },
                        leadingIcon = { RadioButton(layerCircle == c.id, onClick = null) },
                        onClick = { menu = false; vm.session.layerCircle.value = c.id },
                    )
                }
            }
        }
    }

    action?.let { act ->
        BookCircleActionDialog(
            action = act,
            circles = circles,
            onDismiss = bridge::clearBookAction,
            onConfirmShare = { cid, comment ->
                bridge.clearBookAction()
                scope.launch {
                    val r = vm.shareQuote(cid, act as BookAction.ShareQuote, comment)
                    Toast.makeText(
                        context,
                        if (r.isSuccess) "Shared with circle" else (r.exceptionOrNull()?.message ?: "Couldn't share quote"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onConfirmNote = { cid, title ->
                bridge.clearBookAction()
                scope.launch {
                    val r = vm.createSharedNote(cid, act as BookAction.CreateSharedNote, title)
                    r.onSuccess { nid -> onOpenCircleNote(cid, nid) }
                        .onFailure {
                            Toast.makeText(context, it.message ?: "Couldn't create note", Toast.LENGTH_SHORT).show()
                        }
                }
            },
        )
    }
}

@Composable
private fun BookCircleActionDialog(
    action: BookAction,
    circles: List<Circle>,
    onDismiss: () -> Unit,
    onConfirmShare: (cid: String, comment: String) -> Unit,
    onConfirmNote: (cid: String, title: String) -> Unit,
) {
    var picked by remember(circles) { mutableStateOf(circles.firstOrNull()?.id) }
    var input by remember(action) {
        mutableStateOf(
            when (action) {
                is BookAction.ShareQuote -> ""
                is BookAction.CreateSharedNote -> "${action.bookTitle.ifBlank { "Book" }} · ${action.sectionTitle.ifBlank { "§${action.section + 1}" }}"
            },
        )
    }
    val isShare = action is BookAction.ShareQuote
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isShare) "Share quote to circle" else "Create shared circle note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                circles.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = c.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = picked == c.id, onClick = { picked = c.id })
                        Text(c.name)
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(if (isShare) 500 else 200) },
                    label = { Text(if (isShare) "Comment (optional)" else "Note title") },
                    minLines = if (isShare) 2 else 1,
                    singleLine = !isShare,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cid = picked ?: return@TextButton
                    if (isShare) onConfirmShare(cid, input) else onConfirmNote(cid, input)
                },
                enabled = picked != null && (isShare || input.isNotBlank()),
            ) {
                Text(if (isShare) "Share" else "Create")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
