@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.word.feature.audio

import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import app.word.core.designsystem.LivingGlow
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.FluidRadius
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.word.core.designsystem.fluid.FilledTonalButton
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupMenuState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.media.PlayerProgress
import app.word.core.media.SleepTimerLogic
import app.word.core.media.SleepTimerState

/**
 * Full-screen player: title, large progress slider, transport [ButtonGroup], speed and sleep-timer sheets and
 * a "Read along" action. [onReadAlong] opens the reader at the playing chapter.
 */
@Composable
fun FullPlayer(
    onCollapse: () -> Unit,
    onReadAlong: (book: Int, chapter: Int) -> Unit,
    onCarMode: () -> Unit,
    onOpenQueue: () -> Unit,
    sharedScope: SharedTransitionScope,
    visibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()
    val sleep by viewModel.sleep.collectAsStateWithLifecycle()
    val verse by viewModel.verse.collectAsStateWithLifecycle()
    val loop by viewModel.loop.collectAsStateWithLifecycle()
    val followAlong by viewModel.followAlong.collectAsStateWithLifecycle()
    val flagCount by viewModel.flagCount.collectAsStateWithLifecycle()
    val flaggedNow by viewModel.flaggedNow.collectAsStateWithLifecycle()
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }

    // Swipe down to dismiss: the player follows the finger (rubber-banding upward), shrinks and rounds as it goes,
    // and either springs back or collapses depending on distance and release velocity.
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val drag = remember { Animatable(0f) }
    val dismissAt = with(density) { 160.dp.toPx() }
    val dragState = rememberDraggableState { delta ->
        val next = drag.value + delta
        scope.launch { drag.snapTo(if (next < 0f) next * 0.3f else next) }
    }

    with(sharedScope) {
        Surface(
            modifier = modifier
                .fillMaxSize()
                .sharedBounds(rememberSharedContentState(PLAYER_SHARED_KEY), visibilityScope)
                .graphicsLayer {
                    val pull = (drag.value / dismissAt).coerceIn(0f, 1f)
                    translationY = drag.value
                    scaleX = 1f - 0.08f * pull
                    scaleY = 1f - 0.08f * pull
                    shape = RoundedCornerShape(FluidRadius.xl * pull)
                    clip = pull > 0f
                }
                .draggable(
                    dragState,
                    Orientation.Vertical,
                    onDragStopped = { velocity ->
                        if (drag.value > dismissAt || velocity > 2_000f) {
                            onCollapse()
                            drag.snapTo(0f)
                        } else {
                            drag.animateTo(0f, FluidSpring.release(), initialVelocity = velocity)
                        }
                    },
                ),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LivingGlow(active = state.isPlaying)
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCollapse) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Close player")
                    }
                    Text(
                        "Now playing",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                    )
                    IconButton(onClick = onCarMode) {
                        Icon(Icons.Outlined.DirectionsCar, contentDescription = "Car mode")
                    }
                }

                Spacer(Modifier.weight(1f))
                if (!state.hasMedia) {
                    Text("Nothing playing", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Pick a chapter in the Listen tab, or resume where you left off.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Button(onClick = viewModel::togglePlayPause, modifier = Modifier.padding(top = 16.dp)) { Text("Resume listening") }
                    Spacer(Modifier.weight(1f))
                    return@Column
                }

                Text(
                    state.title,
                    style = MaterialTheme.typography.displaySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { contentDescription = "Playing ${state.title}" },
                )
                Text(
                    state.album,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                // Each new verse flows up into place as the previous one drifts away.
                AnimatedContent(
                    verse,
                    transitionSpec = {
                        (slideInVertically(FluidSpring.morph()) { it / 2 } + fadeIn(FluidSpring.gentle()))
                            .togetherWith(slideOutVertically(FluidSpring.morph()) { -it / 2 } + fadeOut(FluidSpring.calm()))
                            .using(SizeTransform(clip = false))
                    },
                    contentKey = { it?.number },
                    label = "verse",
                ) { v ->
                    if (v != null) Text(
                        "v. ${v.number}" + if (v.text.isNotBlank()) " \u2014 ${v.text}" else "",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 12.dp).semantics { contentDescription = "Verse ${v.number}: ${v.text}" },
                    )
                }
                loop?.let { l ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Outlined.Repeat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                "Looping ${l.verseLabel} \u00B7 " + if (l.infinite) "until stopped" else "${l.pass} of ${l.repeats}",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            IconButton(onClick = viewModel::cancelLoop) {
                                Icon(Icons.Outlined.Close, contentDescription = "Stop looping")
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))

                SeekBar(progress = progress, onSeek = viewModel::seekTo)
                PlaybackClock(progress = progress)

                Spacer(Modifier.height(16.dp))
                Transport(
                    isPlaying = state.isPlaying,
                    canPrevious = true,
                    canNext = true,
                    onPrevious = viewModel::previous,
                    onBack = viewModel::skipBack,
                    onPlayPause = viewModel::togglePlayPause,
                    onForward = viewModel::skipForward,
                    onNext = viewModel::next,
                )

                // Verse steps either side of the flag: one tap puts the verse being read into the study queue.
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (verse != null) {
                        TextButton(onClick = viewModel::previousVerse, modifier = Modifier.semantics { contentDescription = "Previous verse" }) {
                            Icon(Icons.Outlined.ChevronLeft, contentDescription = null)
                            Text("Verse")
                        }
                    } else Spacer(Modifier.size(1.dp))
                    FlagButton(flagged = flaggedNow, verseShown = verse != null, onClick = viewModel::toggleFlag)
                    if (verse != null) {
                        TextButton(onClick = viewModel::nextVerse, modifier = Modifier.semantics { contentDescription = "Next verse" }) {
                            Text("Verse")
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null)
                        }
                    } else Spacer(Modifier.size(1.dp))
                }

                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { showSpeed = true },
                        label = { Text(formatSpeed(state.speed)) },
                        leadingIcon = { Icon(Icons.Outlined.Speed, contentDescription = "Playback speed") },
                    )
                    AssistChip(
                        onClick = { showSleep = true },
                        label = { Text(sleepLabel(sleep)) },
                        leadingIcon = { Icon(Icons.Outlined.Bedtime, contentDescription = "Sleep timer") },
                    )
                    FilterChip(
                        selected = followAlong,
                        onClick = { viewModel.setFollowAlong(!followAlong) },
                        label = { Text("Follow along") },
                        leadingIcon = { Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    if (flagCount > 0) {
                        AssistChip(
                            onClick = onOpenQueue,
                            label = { Text("Study queue \u00B7 $flagCount") },
                            leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                    state.chapter?.let { ref ->
                        AssistChip(
                            onClick = { onReadAlong(ref.book, ref.chapter) },
                            label = { Text("Read along") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null) },
                        )
                    }
                }
                Spacer(Modifier.weight(0.6f))
            }
            Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
                FlagToast(viewModel.flagEvents, large = false, modifier = Modifier.padding(top = 60.dp, start = 24.dp, end = 24.dp))
            }
        }
    }

    if (showSpeed) SpeedSheet(state.speed, viewModel::setSpeed) { showSpeed = false }
    if (showSleep) {
        SleepSheet(
            current = sleep,
            onMinutes = { viewModel.sleepMinutes(it); showSleep = false },
            onEndOfChapter = { viewModel.sleepEndOfChapter(); showSleep = false },
            onCancel = { viewModel.cancelSleep(); showSleep = false },
            onDismiss = { showSleep = false },
        )
    }
}

private fun sleepLabel(s: SleepTimerState): String = when (s) {
    SleepTimerState.Off -> "Sleep timer"
    SleepTimerState.EndOfChapter -> "End of chapter"
    is SleepTimerState.Countdown -> formatClock(s.remainingMs) + " left"
}

/**
 * Large expressive progress slider. Compose Material3 has no seekable wavy variant (the wavy indicators are
 * display-only), so this is a Slider with a tall touch target; dragging only seeks on release.
 */
@Composable
private fun SeekBar(progress: State<PlayerProgress>, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val current = progress.value
    val durationMs = current.durationMs
    val fraction = if (durationMs > 0) (current.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Slider(
        value = if (dragging) dragValue else fraction,
        onValueChange = { dragging = true; dragValue = it },
        onValueChangeFinished = {
            onSeek((dragValue * progress.value.durationMs).toLong())
            dragging = false
        },
        enabled = durationMs > 0,
        modifier = Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "Seek" },
    )
}

@Composable
private fun PlaybackClock(progress: State<PlayerProgress>) {
    val posSec by remember { derivedStateOf { progress.value.positionMs / 1000 } }
    val durSec by remember { derivedStateOf { progress.value.durationMs / 1000 } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatClock(posSec * 1000), style = MaterialTheme.typography.labelLarge)
        Text(
            "-" + formatClock((durSec - posSec).coerceAtLeast(0) * 1000),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun Transport(
    isPlaying: Boolean,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onForward: () -> Unit,
    onNext: () -> Unit,
) {
    val sources = remember { List(5) { MutableInteractionSource() } }
    ButtonGroup(
        overflowIndicator = { menuState -> ButtonGroupDefaults.OverflowIndicator(menuState) },
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween, Alignment.CenterHorizontally),
    ) {
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(onClick = onPrevious, enabled = canPrevious, interactionSource = sources[0], modifier = Modifier.height(56.dp).animateWidth(sources[0])) {
                    Icon(Icons.Outlined.SkipPrevious, contentDescription = "Previous chapter")
                }
            },
            menuContent = { state -> OverflowAction("Previous chapter", state, onPrevious) },
        )
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(onClick = onBack, interactionSource = sources[1], modifier = Modifier.height(56.dp).animateWidth(sources[1])) {
                    SkipIcon(forward = false, "Back 15 seconds")
                }
            },
            menuContent = { state -> OverflowAction("Back 15 seconds", state, onBack) },
        )
        customItem(
            buttonGroupContent = {
                FilledIconButton(onClick = onPlayPause, interactionSource = sources[2], modifier = Modifier.height(72.dp).animateWidth(sources[2])) {
                    AnimatedContent(
                        isPlaying,
                        transitionSpec = {
                            (scaleIn(FluidSpring.release(), initialScale = 0.5f) + fadeIn(FluidSpring.gentle()))
                                .togetherWith(scaleOut(FluidSpring.calm(), targetScale = 0.5f) + fadeOut(FluidSpring.calm()))
                        },
                        label = "playPause",
                    ) { playing ->
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Play",
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            },
            menuContent = { state -> OverflowAction(if (isPlaying) "Pause" else "Play", state, onPlayPause) },
        )
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(onClick = onForward, interactionSource = sources[3], modifier = Modifier.height(56.dp).animateWidth(sources[3])) {
                    SkipIcon(forward = true, "Forward 15 seconds")
                }
            },
            menuContent = { state -> OverflowAction("Forward 15 seconds", state, onForward) },
        )
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(onClick = onNext, enabled = canNext, interactionSource = sources[4], modifier = Modifier.height(56.dp).animateWidth(sources[4])) {
                    Icon(Icons.Outlined.SkipNext, contentDescription = "Next chapter")
                }
            },
            menuContent = { state -> OverflowAction("Next chapter", state, onNext) },
        )
    }
}

/**
 * Flags the verse being read for later study. Tonal and labelled so it is easy to find and hit while listening;
 * it fills in (with a little pop) once the verse is in the queue, and tapping again takes it out.
 */
@Composable
internal fun FlagButton(flagged: Boolean, verseShown: Boolean, onClick: () -> Unit) {
    val what = if (verseShown) "verse" else "chapter"
    FilledTonalButton(
        onClick = onClick,
        colors = if (flagged) ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ) else ButtonDefaults.filledTonalButtonColors(),
        modifier = Modifier.semantics {
            contentDescription = if (flagged) "Remove this $what from the study queue" else "Flag this $what to study later"
        },
    ) {
        FlagGlyph(flagged, Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(if (flagged) "Flagged" else "Flag $what")
    }
}

@Composable
private fun OverflowAction(label: String, state: ButtonGroupMenuState, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = { onClick(); state.dismiss() })
}

/** The ±15 s skip glyph (see [SkipGlyph]), announced as [description]. */
@Composable
private fun SkipIcon(forward: Boolean, description: String) {
    SkipGlyph(forward, Modifier.size(32.dp).semantics { contentDescription = description })
}

@Composable
private fun SpeedSheet(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    var value by remember(speed) { mutableFloatStateOf(speed) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).navigationBarsPadding()) {
            Text("Playback speed", style = MaterialTheme.typography.titleLarge)
            Text(formatSpeed(value), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Slider(
                value = value,
                onValueChange = { value = (Math.round(it * 20) / 20f) },
                onValueChangeFinished = { onSpeed(value) },
                valueRange = 0.5f..2.5f,
                steps = 39,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                    FilterChip(selected = value == s, onClick = { value = s; onSpeed(s) }, label = { Text(formatSpeed(s)) })
                }
            }
            Text(
                "Pitch is preserved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SleepSheet(
    current: SleepTimerState,
    onMinutes: (Int) -> Unit,
    onEndOfChapter: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var custom by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).navigationBarsPadding()) {
            Text("Sleep timer", style = MaterialTheme.typography.titleLarge)
            Text(
                "Playback fades out over the last 10 seconds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimerLogic.PRESET_MINUTES.forEach { m ->
                    FilterChip(selected = false, onClick = { onMinutes(m) }, label = { Text("$m min") })
                }
                FilterChip(
                    selected = current == SleepTimerState.EndOfChapter,
                    onClick = onEndOfChapter,
                    label = { Text("End of chapter") },
                )
            }
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it.filter(Char::isDigit).take(3) },
                    label = { Text("Custom (minutes)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { custom.toIntOrNull()?.let(onMinutes) }, enabled = custom.toIntOrNull()?.let { it > 0 } == true) { Text("Start") }
            }
            if (current != SleepTimerState.Off) {
                TextButton(onClick = onCancel, modifier = Modifier.padding(top = 8.dp)) { Text("Turn off timer") }
            }
        }
    }
}
