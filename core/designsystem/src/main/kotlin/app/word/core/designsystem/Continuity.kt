@file:OptIn(ExperimentalSharedTransitionApi::class)

package app.word.core.designsystem

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/*
 * Fluid motion: screens are one continuous surface. A card grows into the page it opens and shrinks back into the
 * card on return; pages round their corners while they move, so a page being swiped back reads as a sheet lifting
 * off the one beneath.
 */

/** The app's [SharedTransitionScope], provided by the shell. Null in previews and isolated screens. */
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The navigation transition scope of the page being composed, provided by [FluidPage]. */
val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Container transform: the element tagged [key] on one page morphs into the element with the same key on the next
 * (card into page and back), on the morph spring with a crossfade. A no-op without the shell's scopes.
 */
@Composable
fun Modifier.fluidSharedBounds(key: Any): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalNavAnimatedVisibilityScope.current ?: return this
    if (LocalFluidStyle.current.reduceMotion) return this
    return with(shared) {
        this@fluidSharedBounds.sharedBounds(
            rememberSharedContentState(key),
            visibility,
            enter = fadeIn(FluidSpring.gentle()),
            exit = fadeOut(FluidSpring.calm()),
            boundsTransform = { _, _ -> FluidSpring.morph() },
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(FluidRadius.lg)),
        )
    }
}

/**
 * A navigation page: opaque, with corners that round to [FluidRadius.xl] while it enters, leaves or follows the
 * predictive back gesture, and square again at rest. Provides [LocalNavAnimatedVisibilityScope] for
 * [fluidSharedBounds].
 */
@Composable
fun AnimatedVisibilityScope.FluidPage(content: @Composable () -> Unit) {
    val corner by transition.animateDp(transitionSpec = { FluidSpring.morph() }, label = "pageCorner") { state ->
        if (state == EnterExitState.Visible) 0.dp else FluidRadius.xl
    }
    val page = MaterialTheme.colorScheme.background
    CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (corner > 0.5.dp) Modifier.clip(RoundedCornerShape(corner)) else Modifier)
                .background(page),
        ) { content() }
    }
}
