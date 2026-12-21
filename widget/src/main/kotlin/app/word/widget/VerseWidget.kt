package app.word.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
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
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import java.time.LocalDate

private data class VerseData(val text: String, val label: String, val uri: String)

class VerseWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(
        setOf(DpSize(110.dp, 110.dp), DpSize(180.dp, 110.dp), DpSize(250.dp, 180.dp)),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = try {
            entryPoint(context).verseOfDay().forDate(LocalDate.now())?.let { v ->
                val verse = v.ref.verseStart
                val q = if (verse != null) "?verse=$verse" else ""
                VerseData(v.text, v.label, "word://reader/${v.ref.book}/${v.ref.chapter}$q")
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val colors = widgetColorProviders(context)
        provideContent { GlanceTheme(colors = colors) { VerseContent(data) } }
    }
}

class VerseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VerseWidget()
}

@Composable
private fun VerseContent(data: VerseData?) {
    val context = LocalContext.current
    val size = LocalSize.current
    val big = size.height >= 180.dp
    val wide = size.width >= 180.dp
    val fontSize = if (big) 17.sp else if (wide) 14.sp else 12.sp
    val maxChars = if (big) 320 else if (wide) 170 else 90
    val intent = deepLink(context, data?.uri ?: "word://today")
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(14.dp)
            .clickable(actionStartActivity(intent)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data == null) {
            Text(
                "Open Word to begin",
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = fontSize, fontWeight = FontWeight.Medium),
            )
        } else {
            Text(
                shorten(data.text, maxChars),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = fontSize),
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                data.label,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = (fontSize.value - 2f).sp, fontWeight = FontWeight.Medium),
            )
        }
    }
}

private fun shorten(text: String, max: Int): String {
    if (text.length <= max) return text
    val cut = text.substring(0, max)
    val at = cut.lastIndexOf(' ')
    return (if (at > max / 2) cut.substring(0, at) else cut).trimEnd(',', ';', ':', ' ') + "..."
}
