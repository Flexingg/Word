@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)

package app.word.feature.audio

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.LuminousProgress
import app.word.core.designsystem.fluid.FilledIconButton
import app.word.core.designsystem.fluidPress
import app.word.core.designsystem.fluidGlass
import app.word.core.media.PlayerProgress

/** Shared-element key linking the mini-player and the full player. */
const val PLAYER_SHARED_KEY = "player-container"

/**
 * Compact glass capsule floating above the nav island. Renders nothing until something has been loaded.
 * [sharedScope] / [visibilityScope] drive the container-transform to the full player.
 */
@Composable
fun MiniPlayer(
    onExpand: () -> Unit,
    sharedScope: SharedTransitionScope,
    visibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()
    if (!state.hasMedia) return

    val shape = RoundedCornerShape(FluidRadius.lg)
    with(sharedScope) {
        val source = remember { MutableInteractionSource() }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(
                modifier
                    .fillMaxWidth()
                    .sharedBounds(rememberSharedContentState(PLAYER_SHARED_KEY), visibilityScope)
                    .fluidPress(source, haptics = false)
                    .fluidGlass(shape, GlassLevel.Regular, elevation = 12.dp)
                    .clickable(source, LocalIndication.current, onClickLabel = "Open player", role = Role.Button, onClick = onExpand),
            ) {
                Row(
                    Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        PlaybackClock(progress)
                    }
                    FilledIconButton(onClick = viewModel::togglePlayPause) {
                        AnimatedContent(
                            state.isPlaying,
                            transitionSpec = {
                                (scaleIn(FluidSpring.release(), initialScale = 0.6f) + fadeIn(FluidSpring.gentle()))
                                    .togetherWith(scaleOut(FluidSpring.calm(), targetScale = 0.6f) + fadeOut(FluidSpring.calm()))
                            },
                            label = "playPause",
                        ) { playing ->
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                            )
                        }
                    }
                }
                LuminousProgress(
                    progress = { progress.value.fraction },
                    modifier = Modifier
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 6.dp)
                        .semantics { contentDescription = "Playback progress" },
                    thickness = 3.dp,
                )
            }
        }
    }
}

@Composable
private fun PlaybackClock(
    progress: State<PlayerProgress>,
    modifier: Modifier = Modifier,
) {
    val posSec by remember { derivedStateOf { progress.value.positionMs / 1000 } }
    val durSec by remember { derivedStateOf { progress.value.durationMs / 1000 } }
    Text(
        "${formatClock(posSec * 1000)} / ${formatClock(durSec * 1000)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier,
    )
}
