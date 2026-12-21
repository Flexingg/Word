package app.word.feature.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.wordPanel
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import app.word.core.model.habit.HeatCell
import app.word.core.model.habit.Heatmap
import java.time.format.DateTimeFormatter
import java.util.Locale

private val levelAlpha = floatArrayOf(0f, 0.28f, 0.5f, 0.75f, 1f)

private fun heatColor(level: Int, base: Color, accent: Color): Color {
    val a = levelAlpha[level.coerceIn(0, 4)]
    return if (a == 0f) base else accent.copy(alpha = a).compositeOver(base)
}

private fun Color.compositeOver(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
        alpha = 1f,
    )
}

@Composable
fun HeatmapCard(heatmap: Heatmap, modifier: Modifier = Modifier) {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.onSurface
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    val measurer = rememberTextMeasurer()
    val monthFmt = remember { DateTimeFormatter.ofPattern("MMM", Locale.getDefault()) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()) }
    var selected by remember { mutableStateOf<HeatCell?>(null) }
    val weeks = heatmap.weeks
    val cols = weeks.size.coerceAtLeast(1)

    Card(
        modifier.fillMaxWidth().wordPanel(accent, featured = false),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("The last six months", style = MaterialTheme.typography.titleMedium)

            val summary = "Activity calendar. ${heatmap.activeDays} active days, ${heatmap.totalMinutes} minutes in the last six months. " +
                "Tap a day for details."
            BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = summary }) {
                val gap = 3.dp
                val cell = ((maxWidth - gap * (cols - 1)) / cols).coerceIn(6.dp, 18.dp)
                val labelH = 18.dp
                val totalH = labelH + (cell + gap) * 7

                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(totalH)
                        .pointerInput(weeks, cell) {
                            detectTapGestures { pos ->
                                val step = (cell + gap).toPx()
                                val col = (pos.x / step).toInt()
                                val row = ((pos.y - labelH.toPx()) / step).toInt()
                                val hit = weeks.getOrNull(col)?.getOrNull(row)
                                selected = if (hit != null && hit == selected) null else hit
                            }
                        },
                ) {
                    val cellPx = cell.toPx()
                    val step = (cell + gap).toPx()
                    val top = labelH.toPx()
                    val radius = CornerRadius(cellPx * 0.25f)
                    var lastLabelCol = -10
                    var lastMonth = -1
                    weeks.forEachIndexed { c, week ->
                        val first = week.firstOrNull { it != null }
                        if (first != null) {
                            val m = first.date.monthValue
                            if (m != lastMonth && c - lastLabelCol >= 3) {
                                drawMonthLabel(measurer, first.date.format(monthFmt), Offset(c * step, 0f), labelStyle)
                                lastLabelCol = c
                            }
                            lastMonth = m
                        }
                        week.forEachIndexed { r, hc ->
                            if (hc != null) {
                                val topLeft = Offset(c * step, top + r * step)
                                drawRoundRect(heatColor(hc.level, base, accent), topLeft, Size(cellPx, cellPx), radius)
                                if (hc == selected) {
                                    drawRoundRect(outline, topLeft, Size(cellPx, cellPx), radius, style = Stroke(2.dp.toPx()))
                                }
                            }
                        }
                    }
                }
            }

            val sel = selected
            Text(
                text = when {
                    sel == null -> "Tap a day to see your time."
                    sel.minutes <= 0 -> "${sel.date.format(dayFmt)}: a quiet day"
                    else -> "${sel.date.format(dayFmt)}: ${sel.minutes} min"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Less", style = MaterialTheme.typography.labelSmall, color = labelColor)
                for (lv in 0..4) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.size(14.dp).background(heatColor(lv, base, accent), RoundedCornerShape(3.dp)),
                    )
                }
                Text("More", style = MaterialTheme.typography.labelSmall, color = labelColor)
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMonthLabel(
    measurer: TextMeasurer,
    text: String,
    at: Offset,
    style: androidx.compose.ui.text.TextStyle,
) {
    drawText(measurer, text, at, style)
}
