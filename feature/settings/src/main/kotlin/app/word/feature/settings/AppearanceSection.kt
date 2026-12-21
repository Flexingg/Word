@file:OptIn(ExperimentalMaterial3Api::class)

package app.word.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.word.core.data.AppearanceSettings
import app.word.core.designsystem.ConnectedSegmentedRow
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.SeedScheme
import app.word.core.designsystem.fluid.ModalBottomSheet
import app.word.core.designsystem.pressBounce
import app.word.core.designsystem.supportsDeviceColors
import app.word.core.designsystem.wordColorScheme
import app.word.core.model.ColorStyle
import app.word.core.model.ThemeColor
import app.word.core.model.ThemeMode
import app.word.core.model.UiSize

/**
 * Settings > Appearance: theme mode (System / Light / Dark / AMOLED), Salt-style colour tier + 10 Material dynamic
 * schemes picker sheet, wallpaper / built-in / custom seed colour picker with hue & vividness sliders, UI size
 * scale, and glass transparency toggle.
 */
@Composable
internal fun AppearanceSection(appearance: AppearanceSettings, viewModel: SettingsViewModel) {
    val cs = MaterialTheme.colorScheme
    FluidSectionHeader("Appearance")
    FluidGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Theme mode
            Text("Theme", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            ConnectedSegmentedRow(
                options = ThemeMode.entries.map { it to it.label },
                selected = appearance.themeMode,
                onSelect = viewModel::setThemeMode,
            )

            // Colour style
            Text("Colour style", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            ConnectedSegmentedRow(
                options = ColorStyle.entries.filterNot { it.isMaterial }.map { it to it.label },
                selected = appearance.colorStyle,
                onSelect = viewModel::setColorStyle,
            )
            MaterialStylePicker(
                current = appearance.colorStyle,
                source = appearance.themeColor,
                amoled = appearance.themeMode == ThemeMode.AMOLED,
                onSelect = viewModel::setColorStyle,
            )
            Text(
                appearance.colorStyle.description,
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            // Theme colour seed (shown whenever the active style uses a seed)
            AnimatedVisibility(visible = appearance.colorStyle.usesSeed) {
                ThemeColorPicker(
                    color = appearance.themeColor,
                    onColor = viewModel::setThemeColor,
                )
            }

            // Interface size
            Text("Size", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            ConnectedSegmentedRow(
                options = UiSize.entries.map { it to it.label },
                selected = appearance.uiSize,
                onSelect = viewModel::setUiSize,
            ) { size, label, isSelected ->
                // Each choice previews its own relative scale.
                Text(
                    label,
                    color = if (isSelected) cs.onPrimary else cs.onSurface,
                    fontSize = (13.5f * size.scale / appearance.uiSize.scale).sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Text(
                "Smaller sizes fit more on screen. Your phone's own text size still applies.",
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FluidGroupDivider()
        SettingSwitch(
            "Reduce transparency",
            "Make the floating bars, sheets and player solid instead of glass",
            appearance.reduceTransparency,
            viewModel::setReduceTransparency,
        )
    }
}

@Composable
private fun MaterialStylePicker(
    current: ColorStyle,
    source: ThemeColor,
    amoled: Boolean,
    onSelect: (ColorStyle) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f

    Row(
        Modifier
            .fillMaxWidth()
            .pressBounce()
            .clip(MaterialTheme.shapes.large)
            .background(if (current.isMaterial) cs.secondaryContainer else cs.surfaceContainerHigh)
            .clickable(role = Role.Button) { open = true }
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (current.isMaterial) {
            PaletteSample(cs)
        } else {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null, tint = cs.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                if (current.isMaterial) current.label else "Material styles",
                style = MaterialTheme.typography.titleSmall,
                color = if (current.isMaterial) cs.onSecondaryContainer else cs.onSurface,
            )
            Text(
                if (current.isMaterial) "Tap to browse all 10 Material palettes" else "Expressive, Vibrant, Rainbow, Fruit Salad & more",
                style = MaterialTheme.typography.bodySmall,
                color = if (current.isMaterial) cs.onSecondaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = if (current.isMaterial) cs.onSecondaryContainer else cs.onSurfaceVariant,
        )
    }

    if (!open) return
    ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(
            "Material styles",
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            style = MaterialTheme.typography.headlineSmall,
        )
        val styles = remember { ColorStyle.entries.filter { it.isMaterial } }
        LazyColumn(
            Modifier.fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(styles, key = { it.name }) { style ->
                val isSelected = current == style
                val preview = wordColorScheme(
                    darkTheme = dark,
                    amoled = amoled,
                    themeColor = source,
                    colorStyle = style,
                    solid = true,
                )
                val ink = if (isSelected) cs.onPrimaryContainer else cs.onSurface
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressBounce(0.98f)
                        .clip(MaterialTheme.shapes.large)
                        .background(if (isSelected) cs.primaryContainer else cs.surfaceContainer)
                        .selectable(isSelected, role = Role.RadioButton) {
                            onSelect(style)
                            open = false
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PaletteSample(preview)
                    Column(Modifier.weight(1f)) {
                        Text(style.label, style = MaterialTheme.typography.titleMedium, color = ink, fontWeight = FontWeight.SemiBold)
                        Text(
                            style.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) ink.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                        )
                    }
                    if (isSelected) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = ink)
                }
            }
        }
    }
}

/** Preview actual Material role colours: primary, secondary, and tertiary over surfaceContainerHighest. */
@Composable
private fun PaletteSample(scheme: ColorScheme) {
    Canvas(
        Modifier
            .size(48.dp)
            .background(scheme.surfaceContainerHighest, MaterialTheme.shapes.medium)
            .padding(6.dp)
            .clip(CircleShape),
    ) {
        drawRect(scheme.primary)
        val half = Size(size.width / 2f, size.height / 2f)
        drawRect(scheme.secondary, Offset(0f, half.height), half)
        drawRect(scheme.tertiary, Offset(half.width, half.height), half)
    }
}

@Composable
private fun ThemeColorPicker(color: ThemeColor, onColor: (ThemeColor) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val custom = color as? ThemeColor.Custom
    val builtIn = color == ThemeColor.Default || (!supportsDeviceColors && custom == null)
    val options = buildList {
        if (supportsDeviceColors) add(ThemeColor.Device to "Device")
        add(ThemeColor.Default to "Built-in")
        add((custom ?: ThemeColor.Custom(ThemeColor.Presets.first())) to "Custom")
    }
    val selectedOption = when {
        custom != null -> options.last().first
        builtIn -> ThemeColor.Default
        else -> ThemeColor.Device
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Theme colour", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        ConnectedSegmentedRow(
            options = options,
            selected = selectedOption,
            onSelect = onColor,
        )
        Text(
            when (if (builtIn) ThemeColor.Default else color) {
                ThemeColor.Device -> "Colours from your wallpaper."
                ThemeColor.Default -> "Word’s built-in deep teal & gold accent."
                is ThemeColor.Custom -> "Your colour, with matching tones for every surface."
            } + if (!supportsDeviceColors) " Wallpaper colours need Android 12 or later." else "",
            color = cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        // Ready-made swatches
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ThemeColor.Presets) { argb ->
                val c = Color(argb)
                val on = custom?.argb == argb
                Box(
                    Modifier
                        .size(38.dp)
                        .pressBounce(0.86f)
                        .clip(CircleShape)
                        .background(c)
                        .border(if (on) 3.dp else 0.dp, if (on) cs.onSurface else Color.Transparent, CircleShape)
                        .semantics {
                            contentDescription = "Theme colour #%06X".format(argb and 0xFFFFFF)
                            role = Role.RadioButton
                            selected = on
                        }
                        .clickable { onColor(ThemeColor.Custom(argb)) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = null,
                            tint = if (c.luminance() > 0.5f) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(visible = custom != null) {
            if (custom != null) {
                CustomColorSliders(custom.argb) { onColor(ThemeColor.Custom(it)) }
            }
        }
    }
}

/** Hue and vividness sliders; the theme updates when released, while the preview tracks live. */
@Composable
private fun CustomColorSliders(argb: Int, onPick: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val start = remember(argb) { SeedScheme.seedOf(Color(argb)) }
    var hue by remember { mutableFloatStateOf(start.hue) }
    var vivid by remember { mutableFloatStateOf(((start.chroma - 8f) / 92f).coerceIn(0f, 1f)) }
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(argb) {
        hue = start.hue
        vivid = ((start.chroma - 8f) / 92f).coerceIn(0f, 1f)
        moved = false
    }
    val preview = if (moved) SeedScheme.fromHue(hue, vivid) else Color(argb)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(preview))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Pick any colour", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("#%06X".format(preview.toArgb() and 0xFFFFFF), color = cs.onSurfaceVariant, fontSize = 12.sp)
            }
        }
        GradientSlider(
            label = "Hue",
            value = hue / 360f,
            stops = (0..12).map { SeedScheme.fromHue(it * 30f, vivid.coerceAtLeast(0.5f)) },
            thumb = preview,
            onChange = { hue = it * 360f; moved = true },
            onDone = { onPick(SeedScheme.fromHue(hue, vivid).toArgb()) },
        )
        GradientSlider(
            label = "Vividness",
            value = vivid,
            stops = listOf(SeedScheme.fromHue(hue, 0f), SeedScheme.fromHue(hue, 1f)),
            thumb = preview,
            onChange = { vivid = it; moved = true },
            onDone = { onPick(SeedScheme.fromHue(hue, vivid).toArgb()) },
        )
    }
}

@Composable
private fun GradientSlider(
    label: String,
    value: Float,
    stops: List<Color>,
    thumb: Color,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(12.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(stops)),
        )
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(
                thumbColor = thumb,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}
