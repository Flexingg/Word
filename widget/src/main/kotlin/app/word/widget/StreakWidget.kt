package app.word.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.word.core.model.habit.GoalType

private data class StreakData(
    val streak: Int,
    val grace: Int,
    val fraction: Float,
    val goalText: String,
    val met: Boolean,
)

class StreakWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 110.dp), DpSize(180.dp, 110.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = try {
            val s = entryPoint(context).habit().snapshot()
            val g = s.goalProgress
            val text = when {
                g.target <= 0 -> if (g.met) "Done" else "Today"
                g.type == GoalType.MINUTES -> "${g.current}/${g.target} min"
                g.type == GoalType.CHAPTERS -> "${g.current}/${g.target} ch"
                else -> "${g.current}/${g.target} read"
            }
            StreakData(s.streak.current, s.streak.graceHeld, g.fraction, text, g.met)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val colors = widgetColorProviders(context)
        provideContent { GlanceTheme(colors = colors) { StreakContent(data) } }
    }
}

class StreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}

@Composable
private fun StreakContent(data: StreakData?) {
    val context = LocalContext.current
    val wide = LocalSize.current.width >= 180.dp
    val primary = GlanceTheme.colors.primary.getColor(context).toArgb()
    val track = GlanceTheme.colors.secondaryContainer.getColor(context).toArgb()
    val fraction = data?.fraction ?: 0f
    val ring = remember(primary, track, fraction) { drawRing(fraction, primary, track) }
    val intent = deepLink(context, "word://today")
    val textColor = GlanceTheme.colors.onSurface
    val root = GlanceModifier.fillMaxSize()
        .background(GlanceTheme.colors.widgetBackground)
        .cornerRadius(20.dp)
        .padding(12.dp)
        .clickable(actionStartActivity(intent))

    if (data == null) {
        Column(root, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Open Word to begin", style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium))
        }
        return
    }

    val title = when (data.streak) {
        0 -> "A fresh start"
        1 -> "1 day streak"
        else -> "${data.streak} day streak"
    }
    val sub = when {
        data.grace == 1 -> "1 grace day"
        data.grace > 1 -> "${data.grace} grace days"
        data.met -> "Goal met today"
        else -> ""
    }

    @Composable
    fun Ring() {
        Box(GlanceModifier.size(if (wide) 76.dp else 70.dp), contentAlignment = Alignment.Center) {
            Image(ImageProvider(ring), contentDescription = null, modifier = GlanceModifier.fillMaxSize())
            Text(data.goalText, maxLines = 1, style = TextStyle(color = textColor, fontSize = 11.sp, fontWeight = FontWeight.Medium))
        }
    }

    @Composable
    fun Labels() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                ImageProvider(R.drawable.ic_widget_leaf),
                contentDescription = null,
                modifier = GlanceModifier.size(18.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
            )
            Spacer(GlanceModifier.width(4.dp))
            Text(title, maxLines = 1, style = TextStyle(color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Bold))
        }
        if (sub.isNotEmpty()) {
            Spacer(GlanceModifier.height(2.dp))
            Text(sub, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp))
        }
    }

    if (wide) {
        Row(root, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Ring()
            Spacer(GlanceModifier.width(12.dp))
            Column { Labels() }
        }
    } else {
        Column(root, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Ring()
            Spacer(GlanceModifier.height(4.dp))
            Labels()
        }
    }
}

/** Progress ring drawn with round caps; colors come from the widget theme (fallbacks only if they were unusable). */
private fun drawRing(fraction: Float, progressColor: Int, trackColor: Int): Bitmap {
    val size = 240
    val stroke = 26f
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val inset = stroke / 2f + 2f
    val rect = RectF(inset, inset, size - inset, size - inset)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    paint.color = if (trackColor != 0) trackColor else 0x33888888
    canvas.drawArc(rect, 0f, 360f, false, paint)
    val f = fraction.coerceIn(0f, 1f)
    if (f > 0f) {
        paint.color = if (progressColor != 0) progressColor else 0xFF4C9A5F.toInt()
        canvas.drawArc(rect, -90f, 360f * f, false, paint)
    }
    return bmp
}
