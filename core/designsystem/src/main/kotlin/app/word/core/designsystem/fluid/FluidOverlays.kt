@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.core.designsystem.fluid

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePickerColors
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.PopupProperties
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassColors
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.LocalFluidStyle
import app.word.core.designsystem.fluidGlass
import app.word.core.designsystem.glassColors
import kotlinx.coroutines.delay
import androidx.compose.material3.DatePickerDialog as M3DatePickerDialog
import androidx.compose.material3.DropdownMenu as M3DropdownMenu
import androidx.compose.material3.ModalBottomSheet as M3ModalBottomSheet

/*
 * Fluid overlays. Dialogs and sheets are thick glass over a real blur of the app behind them (Android 12+ cross-window
 * blur), on a light scrim; dialogs spring in from the centre, menus are glass panels that grow from their anchor, and
 * snackbars are glass capsules that open out from the middle.
 */

/** Scrim behind modal glass: light, because the blur already separates the layers. */
@Composable
private fun modalScrim(): Color = Color.Black.copy(alpha = if (LocalFluidStyle.current.dark) 0.40f else 0.18f)

private tailrec fun View.dialogWindow(): Window? = (this as? DialogWindowProvider)?.window ?: (parent as? View)?.dialogWindow()

/**
 * Blurs everything behind the dialog window this is composed in (Android 12+, when the device allows cross-window
 * blur and the user has not asked for reduced transparency). Returns whether the blur is active, so the caller can
 * use a lighter glass wash over it.
 */
@Composable
private fun rememberBlurBehindWindow(radius: Dp = 40.dp, dim: Float? = null): Boolean {
    val view = LocalView.current
    val reduce = LocalFluidStyle.current.reduceTransparency
    val px = with(LocalDensity.current) { radius.roundToPx() }
    var active by remember { mutableStateOf(false) }
    DisposableEffect(view, reduce, px) {
        val window = view.dialogWindow()
        if (window != null) {
            dim?.let(window::setDimAmount)
            if (Build.VERSION.SDK_INT >= 31 && !reduce && window.windowManager.isCrossWindowBlurEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = px }
                active = true
            }
        }
        onDispose { }
    }
    return active
}

/** Glass for a modal surface: the light wash over a window blur, or the stand-alone fill without one. */
private fun GlassColors.modal(blurred: Boolean): Color = if (blurred) tint else fill

// ----- dialogs ----------------------------------------------------------------------------------------------------

/** Material's AlertDialog as a thick glass panel that springs in over a blurred app. Same parameters. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(FluidRadius.xl),
    properties: DialogProperties = DialogProperties(),
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest, modifier = modifier, properties = properties) {
        val blurred = rememberBlurBehindWindow(dim = if (LocalFluidStyle.current.dark) 0.40f else 0.18f)
        val colors = glassColors(GlassLevel.Thick)
        val calm = LocalFluidStyle.current.reduceMotion
        val appear = remember { Animatable(if (calm) 1f else 0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, FluidSpring.release()) }
        Column(
            Modifier
                .widthIn(min = 280.dp, max = 400.dp)
                .graphicsLayer {
                    val p = appear.value
                    alpha = p.coerceIn(0f, 1f)
                    scaleX = 0.84f + 0.16f * p
                    scaleY = 0.84f + 0.16f * p
                }
                .shadow(24.dp, shape, ambientColor = colors.shadow, spotColor = colors.shadow)
                .clip(shape)
                .background(colors.modal(blurred))
                .border(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, colors.edgeBottom)), shape)
                .padding(24.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                icon?.let {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                        Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp)) { it() }
                    }
                }
                title?.let {
                    ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                        Box(Modifier.padding(bottom = 16.dp).align(if (icon != null) Alignment.CenterHorizontally else Alignment.Start)) { it() }
                    }
                }
                text?.let {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) { it() }
                        }
                    }
                }
                Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** Material's DatePickerDialog on thick glass over a blurred app. Same parameters. */
@Composable
fun DatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(FluidRadius.xl),
    colors: DatePickerColors = DatePickerDefaults.colors(containerColor = glassColors(GlassLevel.Thick).fill),
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    content: @Composable ColumnScope.() -> Unit,
) {
    M3DatePickerDialog(onDismissRequest, confirmButton, modifier, dismissButton, shape, 0.dp, colors, properties) {
        rememberBlurBehindWindow(dim = if (LocalFluidStyle.current.dark) 0.40f else 0.18f)
        content()
    }
}

// ----- sheets -----------------------------------------------------------------------------------------------------

/** Material's ModalBottomSheet as a thick glass sheet with a slim grabber over a blurred app. Same parameters. */
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    sheetGesturesEnabled: Boolean = true,
    shape: Shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = glassColors(GlassLevel.Thick)
    var blurred by remember { mutableStateOf(false) }
    M3ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.border(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, Color.Transparent)), shape),
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        sheetGesturesEnabled = sheetGesturesEnabled,
        shape = shape,
        containerColor = colors.modal(blurred),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        scrimColor = modalScrim(),
        dragHandle = { Grabber() },
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        val windowBlur = rememberBlurBehindWindow()
        LaunchedEffect(windowBlur) { blurred = windowBlur }
        content()
    }
}

@Composable
private fun Grabber() {
    val calm = LocalFluidStyle.current.reduceMotion
    val stretch = remember { Animatable(if (calm) 1f else 0.55f) }
    LaunchedEffect(calm) {
        if (calm) stretch.snapTo(1f)
        else stretch.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 500f))
    }
    Box(
        Modifier
            .padding(vertical = 14.dp)
            .size(width = 44.dp, height = 5.dp)
            .graphicsLayer { scaleX = stretch.value }
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)),
    )
}

// ----- menus ------------------------------------------------------------------------------------------------------

/** Material's DropdownMenu as a glass panel with a contour glow; it grows from its anchor on Material's springs. */
@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = glassColors(GlassLevel.Thick)
    M3DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        scrollState = scrollState,
        properties = properties,
        shape = RoundedCornerShape(FluidRadius.lg),
        containerColor = colors.fill,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(colors.edgeTop, colors.edgeBottom))),
        content = content,
    )
}

// ----- snackbars --------------------------------------------------------------------------------------------------

/**
 * Snackbars as glass capsules: each one opens out from the centre with a small overshoot and folds away on dismissal.
 * Timeouts follow Material (and the accessibility timeout preference).
 */
@Composable
fun SnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    val current = hostState.currentSnackbarData
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        val base = when (current.visuals.duration) {
            SnackbarDuration.Indefinite -> return@LaunchedEffect
            SnackbarDuration.Long -> 10_000L
            SnackbarDuration.Short -> 4_000L
        }
        val hasAction = current.visuals.actionLabel != null
        delay(accessibility?.calculateRecommendedTimeoutMillis(base, containsIcons = true, containsText = true, containsControls = hasAction) ?: base)
        current.dismiss()
    }
    AnimatedContent(
        targetState = current,
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            (expandHorizontally(FluidSpring.morph(), expandFrom = Alignment.CenterHorizontally) +
                scaleIn(FluidSpring.release(), initialScale = 0.8f) + fadeIn(FluidSpring.gentle()))
                .togetherWith(scaleOut(FluidSpring.calm(), targetScale = 0.9f) + fadeOut(FluidSpring.calm()))
                .using(SizeTransform(clip = false))
        },
        label = "snackbar",
    ) { data -> if (data != null) FluidSnackbar(data) }
}

@Composable
private fun FluidSnackbar(data: SnackbarData) {
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .widthIn(max = 560.dp)
            .fluidGlass(CircleShape, GlassLevel.Thick, elevation = 16.dp)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            data.visuals.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
        )
        data.visuals.actionLabel?.let { label ->
            TextButton(onClick = data::performAction) { Text(label) }
        }
    }
}
