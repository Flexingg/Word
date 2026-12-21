package app.word.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import app.word.core.data.LastMode
import kotlinx.coroutines.flow.first

private data class ContinueData(val verb: String, val place: String)

class ContinueWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = try {
            val ep = entryPoint(context)
            val t = ep.continues().target.first()
            val name = ep.bible().book(t.book)?.name
            if (name == null) null else {
                val verb = when {
                    t.fresh -> "Begin reading"
                    t.mode == LastMode.LISTEN -> "Continue listening"
                    else -> "Continue reading"
                }
                ContinueData(verb, "$name ${t.chapter}")
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val colors = widgetColorProviders(context)
        provideContent { GlanceTheme(colors = colors) { ContinueContent(data) } }
    }
}

class ContinueWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ContinueWidget()
}

@Composable
private fun ContinueContent(data: ContinueData?) {
    val context = LocalContext.current
    val intent = deepLink(context, if (data != null) "word://continue" else "word://today")
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(14.dp)
            .clickable(actionStartActivity(intent)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data == null) {
            Text("Open Word to begin", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium))
        } else {
            Text(data.verb, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium))
            Spacer(GlanceModifier.height(2.dp))
            Text(data.place, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold))
        }
    }
}

class StudyShortcutsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val colors = widgetColorProviders(context)
        provideContent {
            GlanceTheme(colors = colors) {
                Column(
                    modifier = GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for ((label, route) in listOf("Search Scripture" to "search", "Review memory" to "memory", "Your progress" to "progress")) {
                        Text(label, modifier = GlanceModifier.clickable(actionStartActivity(deepLink(context, "word://$route"))).padding(9.dp),
                            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium))
                    }
                }
            }
        }
    }
}

class StudyShortcutsReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StudyShortcutsWidget()
}
