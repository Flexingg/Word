package app.word.feature.notes

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.FilterChip
import app.word.core.designsystem.fluid.Surface
import app.word.core.markdown.ForceLayout
import app.word.core.markdown.WikiGraph
import app.word.core.markdown.WikiGraph.EdgeKind
import app.word.core.markdown.WikiGraph.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The graph page: the whole wiki (from the wiki home) or the neighbourhood of one note (from its menu). Toggles
 * shape the graph; tapping a node highlights it and its neighbours, tapping it again (or "Open") goes there.
 */
@Composable
internal fun GraphPage(
    viewModel: WikiViewModel,
    top: androidx.compose.ui.unit.Dp,
    onOpenNote: (String) -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    onOpenWiki: (String, String?) -> Unit,
) {
    val ui by viewModel.graph.collectAsStateWithLifecycle()
    val books by viewModel.includeBooks.collectAsStateWithLifecycle()
    val orphans by viewModel.includeOrphans.collectAsStateWithLifecycle()
    val depth by viewModel.depth.collectAsStateWithLifecycle()
    val local = viewModel.arg != null
    val open: (WikiGraph.Node) -> Unit = { n ->
        when (n.kind) {
            Kind.NOTE -> onOpenNote(n.ref)
            Kind.TOPIC -> onOpenWiki("topic", n.label)
            Kind.TAG -> onOpenWiki("tag", n.label.removePrefix("#"))
            Kind.BOOK -> n.ref.toIntOrNull()?.let { onOpenReader(it, 1, null) }
        }
    }
    Column(Modifier.fillMaxSize().padding(top = top)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (local) {
                item { FilterChip(selected = depth == 1, onClick = { viewModel.depth.value = 1 }, label = { Text("1 hop") }) }
                item { FilterChip(selected = depth == 2, onClick = { viewModel.depth.value = 2 }, label = { Text("2 hops") }) }
            } else {
                item { FilterChip(selected = orphans, onClick = { viewModel.includeOrphans.value = !orphans }, label = { Text("Unlinked notes") }) }
            }
            item { FilterChip(selected = books, onClick = { viewModel.includeBooks.value = !books }, label = { Text("Verses by book") }) }
        }
        val graph = ui.graph
        when {
            !ui.loaded -> Unit
            graph == null || graph.nodes.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (local) "Nothing links to or from this note yet." else "Nothing to show yet. Link notes with [[ ]] or tag them with #.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> GraphView(graph, centerId = viewModel.arg?.let { "n:$it" }, onOpen = open, modifier = Modifier.fillMaxSize())
        }
    }
}

/** True when the system's animations are off ("Remove animations"): the layout is then computed in one go. */
@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

private const val MIN_SCALE = 0.15f
private const val MAX_SCALE = 5f

/**
 * Force-directed graph on a Canvas. The layout runs two steps a frame until it settles (all at once off the main
 * thread under reduced motion); pinch zooms about the fingers, drag pans.
 */
@Composable
internal fun GraphView(
    graph: WikiGraph,
    centerId: String?,
    onOpen: (WikiGraph.Node) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val layout = remember(graph) { ForceLayout(graph.nodes.size, graph.edges) }
    var tick by remember(graph) { mutableIntStateOf(0) }
    var scale by remember(graph) { mutableFloatStateOf(1f) }
    var pan by remember(graph) { mutableStateOf(Offset.Zero) }
    var selected by remember(graph) { mutableIntStateOf(-1) }
    val measurer = rememberTextMeasurer(cacheSize = 256)

    LaunchedEffect(layout, reduced) {
        if (reduced) {
            withContext(Dispatchers.Default) { layout.settle() }
        } else {
            while (!layout.settled) {
                withFrameNanos { }
                layout.step(); layout.step()
                tick++
            }
        }
        tick++
    }

    val highlighted: Set<Int> = remember(graph, selected) {
        if (selected < 0) emptySet() else graph.neighbours(selected).toSet() + selected
    }
    val labelOrder = remember(graph) { graph.nodes.indices.sortedByDescending { graph.nodes[it].degree } }
    val nodeColors = mapOf(
        Kind.NOTE to scheme.primary, Kind.TOPIC to scheme.tertiary, Kind.TAG to scheme.secondary, Kind.BOOK to scheme.onSurfaceVariant,
    )
    val edgeColors = mapOf(
        EdgeKind.LINK to scheme.outline, EdgeKind.TAG to scheme.secondary, EdgeKind.VERSE to scheme.onSurfaceVariant,
    )
    val labelStyle = TextStyle(fontSize = 12.sp, color = scheme.onSurface)
    val labelWidth = with(density) { 140.dp.roundToPx() }
    fun radius(i: Int): Float = with(density) { (5.dp.toPx() + sqrt(graph.nodes[i].degree.toFloat()) * 1.6.dp.toPx()) }

    Box(modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(graph) {
                    detectTransformGestures { centroid, drag, zoom, _ ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val next = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                        // Keep the world point under the fingers where it is while scaling, then follow the drag.
                        val world = (centroid - center - pan) / scale
                        pan = centroid - center - world * next + drag
                        scale = next
                    }
                }
                .pointerInput(graph) {
                    detectTapGestures { tap ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val world = (tap - center - pan) / scale
                        var best = -1
                        var bestDist = Float.MAX_VALUE
                        for (i in graph.nodes.indices) {
                            val d = hypot(layout.x[i] - world.x, layout.y[i] - world.y)
                            val reach = (radius(i) + 12.dp.toPx()) / scale
                            if (d <= reach && d < bestDist) { best = i; bestDist = d }
                        }
                        if (best >= 0 && best == selected) onOpen(graph.nodes[best]) else selected = best
                    }
                },
        ) {
            tick // redraw as the layout moves
            val center = Offset(size.width / 2f, size.height / 2f)
            fun at(i: Int) = center + pan + Offset(layout.x[i], layout.y[i]) * scale
            val dim = selected >= 0

            for (e in graph.edges) {
                val lit = !dim || (e.a in highlighted && e.b in highlighted && (e.a == selected || e.b == selected))
                drawLine(
                    edgeColors.getValue(e.kind).copy(alpha = if (lit) 0.55f else 0.1f),
                    at(e.a), at(e.b), strokeWidth = (if (lit && dim) 2.dp else 1.dp).toPx(),
                )
            }
            for (i in graph.nodes.indices) {
                val n = graph.nodes[i]
                val color = nodeColors.getValue(n.kind)
                val faded = dim && i !in highlighted
                val r = radius(i) * scale.coerceIn(0.6f, 1.6f)
                drawCircle(color.copy(alpha = if (faded) 0.2f else 1f), r, at(i))
                if (i == selected || n.id == centerId) {
                    drawCircle(scheme.onSurface, r + 3.dp.toPx(), at(i), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            }
            // Labels: every highlighted node, plus the best connected ones while zoomed in enough to read them.
            var drawn = 0
            for (i in labelOrder) {
                val showAlways = i in highlighted
                if (!showAlways && (dim || scale < 0.7f || drawn >= 60)) continue
                val p = at(i)
                if (p.x < -50 || p.y < -20 || p.x > size.width + 50 || p.y > size.height + 20) continue
                val text = measurer.measure(
                    graph.nodes[i].label, labelStyle, overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = labelWidth),
                )
                drawText(text, topLeft = Offset(p.x - text.size.width / 2f, p.y + radius(i) * scale.coerceIn(0.6f, 1.6f) + 2.dp.toPx()))
                drawn++
            }
        }
        selected.takeIf { it >= 0 }?.let { i ->
            val n = graph.nodes[i]
            SelectionCard(n, neighbours = graph.neighbours(i).size, onOpen = { onOpen(n) }, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun SelectionCard(node: WikiGraph.Node, neighbours: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().padding(16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(node.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${node.kind.name.lowercase().replaceFirstChar { it.uppercase() }} · $neighbours ${if (neighbours == 1) "connection" else "connections"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onOpen) { Text("Open") }
        }
    }
}
