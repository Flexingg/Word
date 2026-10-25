package app.word.feature.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.model.habit.BookCoverage
import app.word.core.model.habit.CellState
import app.word.core.model.habit.CoverageTotals

private fun stateWord(s: CellState) = when (s) {
    CellState.NONE -> "not yet"
    CellState.READ -> "read"
    CellState.LISTENED -> "listened"
    CellState.BOTH -> "read and listened"
}

/** Read = rounded square, listened = circle, both = rounded square with an inner dot, none = muted square. */
@Composable
fun CoverageCell(
    state: CellState,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    number: Int? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (state) {
        CellState.NONE -> scheme.surfaceVariant to scheme.onSurfaceVariant
        CellState.READ -> scheme.primary to scheme.onPrimary
        CellState.LISTENED -> scheme.secondary to scheme.onSecondary
        CellState.BOTH -> scheme.tertiary to scheme.onTertiary
    }
    val shape = if (state == CellState.LISTENED) CircleShape else RoundedCornerShape(6.dp)
    Box(modifier.size(size).clip(shape).background(bg), contentAlignment = Alignment.Center) {
        if (number != null) {
            Text(number.toString(), color = fg, fontSize = 10.sp, lineHeight = 10.sp, textAlign = TextAlign.Center)
        }
        if (state == CellState.BOTH) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(5.dp)
                    .background(scheme.onTertiary, CircleShape),
            )
        }
    }
}

@Composable
fun CoverageLegend(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            CellState.NONE to "Ahead",
            CellState.READ to "Read",
            CellState.LISTENED to "Listened",
            CellState.BOTH to "Both",
        ).forEach { (s, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CoverageCell(s, 16.dp)
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun TestamentHeader(title: String, totals: CoverageTotals, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(
                "${totals.any} / ${totals.chapters}  (${(totals.fraction * 100).toInt()}%)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(progress = { totals.fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookCoverageRow(
    coverage: BookCoverage,
    onChapter: (book: Int, chapter: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = coverage.totals
    val name = coverage.book.name
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (t.complete) {
                Icon(
                    Icons.Outlined.Eco,
                    contentDescription = "$name complete",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp).size(18.dp),
                )
            }
            Text(
                "${t.any} / ${t.chapters}  (${(t.fraction * 100).toInt()}%)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        // Each 32 dp cell sits in a 48 dp touch target, so no extra spacing is needed.
        FlowRow {
            coverage.cells.forEachIndexed { i, state ->
                val chapter = i + 1
                CoverageCell(
                    state = state,
                    size = 32.dp,
                    number = chapter,
                    modifier = Modifier
                        .semantics { contentDescription = "$name $chapter, ${stateWord(state)}" }
                        .clickable(role = Role.Button) { onChapter(coverage.book.id, chapter) }
                        .minimumInteractiveComponentSize(),
                )
            }
        }
    }
}
