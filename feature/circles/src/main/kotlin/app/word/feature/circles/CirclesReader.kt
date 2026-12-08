@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.word.feature.circles

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.circles.Circle
import app.word.core.circles.Extras
import app.word.core.circles.LayerRange
import app.word.core.circles.ReaderBridge
import app.word.core.circles.ReaderLayer
import app.word.core.circles.Study
import app.word.core.circles.StudyRef
import app.word.core.circles.VerseAction
import app.word.core.circles.VerseRange
import app.word.core.designsystem.LocalTopChromePadding
import app.word.core.designsystem.fluid.AlertDialog
import app.word.core.designsystem.fluid.DropdownMenu
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.TextButton
import app.word.core.model.HighlightColor
import app.word.core.model.VerseId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Items for the reader's selection menu: share the verses to a circle, or make them the verse of the week. */
@Composable
fun ColumnScope.CirclesReaderMenu(bridge: ReaderBridge, range: VerseRange, dismiss: () -> Unit, vm: CirclesReaderViewModel = hiltViewModel()) {
    val circles by vm.circles.collectAsStateWithLifecycle()
    if (!vm.available || circles.isEmpty()) return
    HorizontalDivider()
    DropdownMenuItem(text = { Text("Share to circle…") }, onClick = { dismiss(); bridge.requestAction(VerseAction.Share(range)) })
    DropdownMenuItem(text = { Text("Verse of the week…") }, onClick = { dismiss(); bridge.requestAction(VerseAction.VerseOfWeek(range)) })
}

/**
 * Drawn over the reader: the Circles button (circle highlights layer, follow a leader), the Follow-me banner, and the
 * dialogs of the verse-menu actions. While leading, the reader's position is written at most once per 2 s.
 */
@Composable
fun BoxScope.CirclesReaderOverlay(bridge: ReaderBridge, vm: CirclesReaderViewModel = hiltViewModel()) {
    if (!vm.available) return
    val circles by vm.circles.collectAsStateWithLifecycle()
    val session by vm.session.state.collectAsStateWithLifecycle()
    val layerCircle by vm.session.layerCircle.collectAsStateWithLifecycle()
    val action by bridge.pendingAction.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var margin by remember { mutableStateOf(false) }

    // ----- leading: write the position, throttled --------------------------------------------------------------
    val leading = session.leading
    LaunchedEffect(leading) {
        if (leading == null) return@LaunchedEffect
        vm.announceLeading(leading) // `follow` activity once, when leading starts
        try {
            bridge.position.collect { pos ->
                val whole = VerseRange(VerseId.of(pos.book, pos.chapter, 1).value, VerseId.of(pos.book, pos.chapter, VerseId.END_OF_CHAPTER).value)
                vm.writeFollow(leading, whole, pos.verse?.let { VerseId.of(pos.book, pos.chapter, it).value })
                delay(Extras.FOLLOW_THROTTLE_MS) // StateFlow keeps only the latest position meanwhile
            }
        } finally {
            withContext(NonCancellable) { vm.clearFollow(leading) }
        }
    }

    // ----- following: jump to the leader's passage --------------------------------------------------------------
    val following = session.following
    var leaderName by remember { mutableStateOf("") }
    var lastJump by remember { mutableStateOf<Triple<Int, Int, Int>?>(null) }
    var jumpedAt by remember { mutableStateOf(0L) }
    LaunchedEffect(following) {
        if (following == null) return@LaunchedEffect
        vm.study(following).collect { s ->
            val f = s?.follow
            if (f == null || f.uid == vm.myUid || !Extras.followLive(f, System.currentTimeMillis())) return@collect
            leaderName = f.name
            if (!vm.session.state.value.away) {
                val t = Extras.followTarget(f)
                lastJump = t; jumpedAt = System.currentTimeMillis()
                bridge.followTo(t.first, t.second, t.third)
            }
        }
    }
    LaunchedEffect(following) {
        if (following == null) return@LaunchedEffect
        bridge.position.collect { pos ->
            val j = lastJump ?: return@collect
            // Reading somewhere else (after the jump has settled) means stepping away from the leader.
            if (System.currentTimeMillis() - jumpedAt > 3_000 && (pos.book != j.first || pos.chapter != j.second) && !vm.session.state.value.away) vm.session.setAway(true)
        }
    }

    // ----- circle highlights layer -----------------------------------------------------------------------------
    var marginNotes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(layerCircle) {
        val cid = layerCircle
        if (cid == null) { bridge.setCircleLayer(ReaderLayer()); marginNotes = emptyList(); return@LaunchedEffect }
        combine(vm.layers(cid), vm.members(cid), vm.circle(cid)) { layers, members, circle -> Triple(layers, members, circle) }.collect { (layers, members, circle) ->
            val order = circle?.members ?: members.map { it.uid }
            val names = members.associate { it.uid to it.displayName }
            val ranges = layers.filter { it.uid != vm.myUid }.flatMap { l ->
                val color = HighlightColor.fromId(Extras.personColor(l.uid, order)) ?: HighlightColor.YELLOW
                Extras.parseLayerItems(l.items).map { (r, _) -> LayerRange(r, color, l.uid) }
            }
            bridge.setCircleLayer(ReaderLayer(ranges))
            marginNotes = layers.filter { it.uid != vm.myUid }.flatMap { l -> l.margin.entries.mapNotNull { (k, text) -> k.toIntOrNull()?.let { v -> "${names[l.uid] ?: "Member"}|$v" to text } } }
        }
    }
    DisposableEffect(Unit) { onDispose { bridge.setCircleLayer(ReaderLayer()) } }

    // ----- banner and the Circles button -----------------------------------------------------------------------
    Column(Modifier.align(Alignment.TopCenter).padding(top = LocalTopChromePadding.current + 4.dp).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (leading != null) Banner("You're leading. Followers' readers jump to yours.", "Stop") { vm.session.stopLeading() }
        if (following != null) {
            if (session.away) Banner("Following ${leaderName.ifBlank { "the leader" }}, but you stepped away.", "Back to leader", secondary = "Stop", onSecondary = { vm.session.stopFollowing() }) {
                vm.session.setAway(false)
                lastJump?.let { jumpedAt = System.currentTimeMillis(); bridge.followTo(it.first, it.second, it.third) }
            } else Banner("Following ${leaderName.ifBlank { "the leader" }}", "Stop") { vm.session.stopFollowing() }
        }
    }
    if (circles.isNotEmpty()) {
        Column(Modifier.align(Alignment.TopEnd).padding(top = LocalTopChromePadding.current + 4.dp, end = 4.dp)) {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.Groups, "Circles in the reader") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Text("Circle highlights", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                DropdownMenuItem(text = { Text("Off") }, leadingIcon = { RadioButton(layerCircle == null, onClick = null) }, onClick = { menu = false; vm.session.layerCircle.value = null })
                circles.forEach { c ->
                    DropdownMenuItem(text = { Text(c.name) }, leadingIcon = { RadioButton(layerCircle == c.id, onClick = null) }, onClick = { menu = false; vm.session.layerCircle.value = c.id })
                }
                if (layerCircle != null && marginNotes.isNotEmpty()) DropdownMenuItem(text = { Text("Margin notes (${marginNotes.size})") }, onClick = { menu = false; margin = true })
                HorizontalDivider()
                LeadersMenu(circles, vm) { ref, s ->
                    menu = false
                    vm.session.startFollowing(ref)
                    s.follow?.let { val t = Extras.followTarget(it); bridge.followTo(t.first, t.second, t.third) }
                }
            }
        }
    }
    if (margin) MarginSheet(marginNotes, vm) { margin = false }

    // ----- verse-menu dialogs -----------------------------------------------------------------------------------
    action?.let { a ->
        VerseActionDialog(a, circles, onDismiss = bridge::clearAction) { cid, comment ->
            bridge.clearAction()
            scope.launch {
                val r = when (a) { is VerseAction.Share -> vm.share(cid, a.range, comment); is VerseAction.VerseOfWeek -> vm.setVerseOfWeek(cid, a.range) }
                Toast.makeText(context, if (r.isSuccess) (if (a is VerseAction.Share) "Shared" else "Verse of the week set") else (r.exceptionOrNull()?.message ?: "Couldn't do that"), Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: String, secondary: String? = null, onSecondary: () -> Unit = {}, onAction: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = onAction) { Text(action) }
            if (secondary != null) TextButton(onClick = onSecondary) { Text(secondary) }
        }
    }
}

/** Studies that someone is leading right now, across the user's circles. */
@Composable
private fun LeadersMenu(circles: List<Circle>, vm: CirclesReaderViewModel, onPick: (StudyRef, Study) -> Unit) {
    val live by produceState(emptyList<Triple<Circle, Study, Long>>(), circles) {
        if (circles.isEmpty()) { value = emptyList(); return@produceState }
        combine(circles.map { c -> vm.studies(c.id).map { list -> list.map { Triple(c, it, 0L) } } }) { parts -> parts.toList().flatten() }.collect { value = it }
    }
    val now = System.currentTimeMillis()
    val leading = live.filter { (_, s, _) -> s.follow != null && s.follow!!.uid != vm.myUid && Extras.followLive(s.follow, now) }
    if (leading.isEmpty()) {
        Text("Nobody is leading right now", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else leading.forEach { (c, s, _) ->
        DropdownMenuItem(text = { Text("Follow ${s.follow!!.name.ifBlank { "leader" }}: ${s.title} (${c.name})") }, onClick = { onPick(StudyRef(c.id, s.id), s) })
    }
}

@Composable
private fun MarginSheet(notes: List<Pair<String, String>>, vm: CirclesReaderViewModel, onDismiss: () -> Unit) {
    val labelFor by produceState(emptyMap<Int, String>(), notes) { value = notes.associate { (k, _) -> val v = k.substringAfter('|').toInt(); v to vm.label(VerseRange(v, v)) } }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Margin notes", style = MaterialTheme.typography.titleLarge)
            notes.sortedBy { it.first.substringAfter('|').toInt() }.forEach { (k, text) ->
                Column {
                    Text("${labelFor[k.substringAfter('|').toInt()] ?: ""} · ${k.substringBefore('|')}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun VerseActionDialog(action: VerseAction, circles: List<Circle>, onDismiss: () -> Unit, onConfirm: (cid: String, comment: String) -> Unit) {
    var picked by remember(circles) { mutableStateOf(circles.firstOrNull()?.id) }
    var comment by remember { mutableStateOf("") }
    val share = action is VerseAction.Share
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (share) "Share to circle" else "Verse of the week") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                circles.forEach { c ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = picked == c.id, onClick = { picked = c.id })
                        Text(c.name)
                    }
                }
                if (share) OutlinedTextField(value = comment, onValueChange = { comment = it.take(500) }, label = { Text("Comment (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { picked?.let { onConfirm(it, comment) } }, enabled = picked != null) { Text(if (share) "Share" else "Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
