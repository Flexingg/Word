package app.word.feature.today

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.word.core.data.VerseOfTheDay
import app.word.core.designsystem.BlobShape
import app.word.core.designsystem.WordTheme
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.Card
import app.word.core.designsystem.wordPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun launchChooser(context: Context, intent: Intent) {
    val chooser = Intent.createChooser(intent, null)
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VerseOfDayCard(
    verse: VerseOfTheDay,
    onReadInContext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val bg = scheme.surfaceContainerHigh.toArgb()
    val fg = scheme.onSurface.toArgb()
    val accent = scheme.primary.toArgb()

    Card(
        modifier = modifier.fillMaxWidth().wordPanel(scheme.secondary, featured = true, motif = BlobShape.COOKIE9),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = scheme.onSurface),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text("Verse of the day", style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
            }
            Text(verse.text, style = WordTheme.scripture.verse)
            Text(verse.label, style = MaterialTheme.typography.titleSmall, color = scheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, verse.shareText)
                        }
                        launchChooser(context, send)
                    },
                    label = { Text("Share text") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                AssistChip(
                    onClick = {
                        scope.launch {
                            val file = runCatching {
                                withContext(Dispatchers.Default) {
                                    writeVerseImage(context, verse.text, verse.label, bg, fg, accent)
                                }
                            }.getOrNull() ?: return@launch
                            val uri = runCatching {
                                FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                            }.getOrNull() ?: return@launch
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_TEXT, verse.shareText)
                                clipData = android.content.ClipData.newRawUri("Verse", uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            launchChooser(context, send)
                        }
                    },
                    label = { Text("Share image") },
                    leadingIcon = { Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                AssistChip(
                    onClick = onReadInContext,
                    label = { Text("Read in context") },
                    leadingIcon = { Icon(Icons.Outlined.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}
