package app.word.feature.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp

/**
 * A circular arrow around a bold "15": the ring opens at the top, where a rounded arrowhead points the way it
 * skips (clockwise for forward, mirrored for back). Drawn in a 24-unit grid so it stays crisp at any size, in
 * [LocalContentColor] so it follows the button's colours and disabled state.
 */
@Composable
fun SkipGlyph(forward: Boolean, modifier: Modifier = Modifier, seconds: Int = 15) {
    val color = LocalContentColor.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val fontSize = with(LocalDensity.current) { (minOf(maxWidth, maxHeight) * 0.34f).toSp() }
        Canvas(Modifier.fillMaxSize()) {
            val u = size.minDimension / 24f
            scale(if (forward) 1f else -1f, 1f) {
                val c = Offset(size.width / 2, size.height / 2 + 0.5f * u)
                val r = 9f * u
                val stroke = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
                // Clockwise from just right of the top (-60°) round to the top (-90°), leaving a gap for the head.
                drawArc(
                    color, startAngle = -60f, sweepAngle = 330f, useCenter = false,
                    topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r), style = stroke,
                )
                // Arrowhead at the top of the ring, pointing clockwise (right), into the gap.
                val tip = Offset(c.x + 2.6f * u, c.y - r)
                val head = Path().apply {
                    moveTo(tip.x - 3.2f * u, tip.y - 3.2f * u)
                    lineTo(tip.x, tip.y)
                    lineTo(tip.x - 3.2f * u, tip.y + 3.2f * u)
                }
                drawPath(head, color, style = stroke)
                drawLine(color, Offset(c.x - 0.5f * u, c.y - r), tip, strokeWidth = 2f * u, cap = StrokeCap.Round)
            }
        }
        Text(
            "$seconds",
            color = color,
            style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, letterSpacing = (-0.3).sp),
            modifier = Modifier.padding(top = maxHeight / 24),
        )
    }
}
