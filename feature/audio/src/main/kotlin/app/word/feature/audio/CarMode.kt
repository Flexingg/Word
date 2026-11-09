package app.word.feature.audio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Icon
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.media.PlayerProgress

/**
 * Car / glance mode for follow-along audio: the spoken verse fills the screen and shrinks to fit, while every
 * control and label is small. Tapping the verse toggles play/pause, so the whole screen is a big touch target
 * and the small buttons are only needed for skipping. Holding anywhere flags the verse being read for later study
 * (the safest gesture while driving: no aiming), as does the flag in the control row. Keeps the screen on while shown.
 */
@Composable
fun CarModeScreen(
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()
    val verse by viewModel.verse.collectAsStateWithLifecycle()
    val flaggedNow by viewModel.flaggedNow.collectAsStateWithLifecycle()

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onExit)

    val reference = when {
        !state.hasMedia -> "Nothing playing"
        verse != null -> "${state.title} · ${verse!!.number}"
        else -> state.title
    }
    val body = when {
        !state.hasMedia -> "Tap to resume listening"
        verse == null -> "" // before the first verse, or a chapter without timings
        else -> verse!!.text
    }

    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = if (state.isPlaying) "Pause" else "Play",
                onLongClickLabel = if (flaggedNow) "Remove flag" else "Flag this verse",
                onLongClick = viewModel::toggleFlag,
                onClick = viewModel::togglePlayPause,
            ),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    reference,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Reading $reference" },
                )
                if (state.hasMedia) {
                    Text(
                        "Hold to flag",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                IconButton(onClick = onExit) {
                    Icon(Icons.Outlined.Close, contentDescription = "Exit car mode", modifier = Modifier.size(20.dp))
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                if (body.isNotBlank()) {
                    FitText(text = body, modifier = Modifier.fillMaxSize())
                } else if (state.hasMedia) {
                    Text(
                        state.title,
                        style = MaterialTheme.typography.displayMedium,
                        fontFamily = ScriptureFontFamily,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Text(
                        body,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress.value.fraction },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallControl(Icons.Outlined.SkipPrevious, "Previous chapter", viewModel::previous)
                SmallControl(Icons.Outlined.ChevronLeft, "Previous verse", viewModel::previousVerse)
                SmallControl(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (state.isPlaying) "Pause" else "Play",
                    viewModel::togglePlayPause,
                )
                IconButton(onClick = viewModel::toggleFlag) {
                    FlagGlyph(
                        flaggedNow,
                        tint = if (flaggedNow) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).semantics { contentDescription = if (flaggedNow) "Remove flag" else "Flag this verse" },
                    )
                }
                SmallControl(Icons.Outlined.ChevronRight, "Next verse", viewModel::nextVerse)
                SmallControl(Icons.Outlined.SkipNext, "Next chapter", viewModel::next)
            }
        }
        FlagToast(
            viewModel.flagEvents,
            large = true,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp, start = 16.dp, end = 16.dp),
        )
    }
}

/** Small glyph inside the standard 48dp touch target. */
@Composable
private fun SmallControl(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Text that starts at [MAX_SP] and shrinks until it fits the available box, so short verses are huge and long
 * ones still fit without scrolling.
 */
@Composable
private fun FitText(text: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        var size by remember(text, maxWidth, maxHeight) { mutableStateOf(MAX_SP.sp) }
        var ready by remember(text, maxWidth, maxHeight) { mutableStateOf(false) }
        Text(
            text,
            fontFamily = ScriptureFontFamily,
            fontSize = size,
            lineHeight = size * 1.2f,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            onTextLayout = { r ->
                if (r.didOverflowHeight && size.value > MIN_SP) size = shrink(size)
                else ready = true
            },
            modifier = Modifier.fillMaxWidth().alpha(if (ready) 1f else 0f),
        )
    }
}

private fun shrink(size: TextUnit): TextUnit = (size.value * 0.9f).coerceAtLeast(MIN_SP).sp

private const val MAX_SP = 96f
private const val MIN_SP = 22f
