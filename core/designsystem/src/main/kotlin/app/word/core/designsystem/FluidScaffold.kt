@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState

/**
 * Height of the floating top chrome over a screen whose content runs beneath it. Scrolling content should add this
 * to its top content padding (the bottom equivalent is [LocalBottomChromePadding]).
 */
val LocalTopChromePadding = compositionLocalOf { 0.dp }

/**
 * A [Scaffold] whose content runs edge to edge beneath its bars and is the blur source for them: the top bar frosts
 * over the page as it scrolls under, and any glass in [bottomBar] or [floatingActionButton] blurs it too.
 *
 * Unlike [Scaffold], apply [content]'s padding as *content padding* (to a list or scroll column), not as a modifier,
 * so the page can slide under the glass.
 */
@Composable
fun FluidScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    hazeState: HazeState = rememberHazeState(),
    content: @Composable (PaddingValues) -> Unit,
) {
    val glassOverPage: (@Composable () -> Unit) -> @Composable () -> Unit = { slot ->
        { CompositionLocalProvider(LocalHazeState provides hazeState) { slot() } }
    }
    Scaffold(
        modifier = modifier,
        topBar = glassOverPage(topBar),
        bottomBar = glassOverPage(bottomBar),
        snackbarHost = glassOverPage(snackbarHost),
        floatingActionButton = glassOverPage(floatingActionButton),
        containerColor = containerColor,
        contentWindowInsets = contentWindowInsets,
    ) { padding ->
        Box(Modifier.fillMaxSize().glassSource(hazeState)) {
            // Glass inside the page must not sample the page it is part of.
            CompositionLocalProvider(LocalHazeState provides null) { content(padding) }
        }
    }
}

/** How far below the bar the blur keeps dissolving into the page. */
private val TopBarFeather = 28.dp

/**
 * Glass backdrop for a Material top app bar (pass [fluidTopAppBarColors] to the bar so it stays transparent). At rest
 * the bar sits directly on the page; as content scrolls under it the glass fades in, with a blur that is strongest
 * at the top and feathers out below the bar's edge instead of ending in a hard band.
 */
@Composable
fun FluidTopBar(scrollBehavior: TopAppBarScrollBehavior?, bar: @Composable () -> Unit) {
    val target = scrollBehavior?.state?.let { maxOf(it.overlappedFraction, it.collapsedFraction) } ?: 0f
    val reveal by animateFloatAsState(if (target > 0.01f) 1f else 0f, FluidSpring.gentle(), label = "topBarGlass")
    val featherMask = Brush.verticalGradient(0f to Color.Black, 0.72f to Color.Black, 1f to Color.Transparent)
    Layout(
        content = {
            Box(
                Modifier
                    .graphicsLayer { alpha = reveal }
                    .fluidGlass(
                        RectangleShape,
                        GlassLevel.Thick,
                        progressive = HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0.35f),
                        mask = featherMask,
                        contour = false,
                    ),
            )
            bar()
        },
    ) { measurables, constraints ->
        val barPlaceable = measurables[1].measure(constraints)
        val feather = TopBarFeather.roundToPx()
        val glassPlaceable = measurables[0].measure(
            Constraints.fixed(barPlaceable.width, barPlaceable.height + feather),
        )
        // Reported size is the bar's own; the feathered glass hangs below it over the page.
        layout(barPlaceable.width, barPlaceable.height) {
            glassPlaceable.place(0, 0)
            barPlaceable.place(0, 0)
        }
    }
}

/** Transparent bar colours for use inside [FluidTopBar], which draws the glass. */
@Composable
fun fluidTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
)
