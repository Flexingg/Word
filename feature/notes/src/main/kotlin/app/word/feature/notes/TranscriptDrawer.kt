package app.word.feature.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.GlassSurface

/**
 * Floating live sermon transcript drawer with a rolling buffer. Tapping any sentence inserts it into the note.
 */
@Composable
fun TranscriptDrawer(
    state: SpeechState,
    onToggleListening: () -> Unit,
    onClear: () -> Unit,
    onInsertSentence: (String) -> Unit,
    onInsertAll: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var minimized by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    val transition = rememberInfiniteTransition(label = "pulse")
    val recordingDotColor by transition.animateColor(
        initialValue = Color.Red,
        targetValue = Color.Red.copy(alpha = 0.2f),
        animationSpec = infiniteRepeatable(tween(800), repeatMode = RepeatMode.Reverse),
        label = "recDot",
    )

    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(FluidRadius.lg),
        level = GlassLevel.Thick,
        elevation = 16.dp,
    ) {
        Column(Modifier.padding(12.dp)) {
            // Header bar
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.clickable { minimized = !minimized },
                ) {
                    if (state.isListening) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(recordingDotColor),
                        )
                    } else {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(scheme.outline),
                        )
                    }
                    Text(
                        if (state.isListening) "Live sermon transcript" else "Transcript paused",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        "(${state.sentences.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleListening, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (state.isListening) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                            contentDescription = if (state.isListening) "Pause transcription" else "Resume transcription",
                            tint = if (state.isListening) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { minimized = !minimized }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (minimized) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = if (minimized) "Expand" else "Minimize",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close transcript", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Expanded body
            if (!minimized) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = scheme.outlineVariant.copy(alpha = 0.5f))

                if (state.sentences.isEmpty() && state.partialText.isEmpty()) {
                    Text(
                        if (state.isListening) "Listening for speech... Tap any sentence to paste it into your note."
                        else "Microphone paused. Tap the mic to resume listening.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.sentences.size, state.partialText) {
                        if (state.sentences.isNotEmpty()) {
                            listState.animateScrollToItem(state.sentences.size - 1)
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(state.sentences) { _, sentence ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(scheme.surfaceContainerLow)
                                    .clickable { onInsertSentence(sentence) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    sentence,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    Icons.Outlined.AddComment,
                                    contentDescription = "Insert sentence into note",
                                    tint = scheme.primary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .padding(start = 6.dp),
                                )
                            }
                        }

                        if (state.partialText.isNotBlank()) {
                            item {
                                Text(
                                    state.partialText + "…",
                                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                    color = scheme.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    // Action buttons
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onClear,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Clear", fontSize = 12.sp)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    val latest = state.sentences.lastOrNull()
                                    if (!latest.isNullOrBlank()) onInsertSentence(latest)
                                },
                                enabled = state.sentences.isNotEmpty(),
                            ) {
                                Text("Insert latest", fontSize = 12.sp)
                            }

                            FilledTonalButton(
                                onClick = {
                                    val all = state.sentences.joinToString(" ")
                                    if (all.isNotBlank()) onInsertAll(all)
                                },
                                enabled = state.sentences.isNotEmpty(),
                            ) {
                                Text("Insert all", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
