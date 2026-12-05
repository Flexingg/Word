@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.settings

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.rememberAppearState
import app.word.core.designsystem.fluidAppear
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.LocalTopChromePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import app.word.core.designsystem.fluid.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import app.word.core.designsystem.fluid.Slider
import app.word.core.designsystem.fluid.Surface
import app.word.core.designsystem.fluid.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.data.ReaderSettings
import app.word.core.model.Labs
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.scriptureTextStyle

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    /** Opens the Labs memory verses deck; null leaves the Labs section out. */
    onOpenMemory: (() -> Unit)? = null,
    /** Opens the Labs module library; null leaves the entry out. */
    onOpenLibrary: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.reader.collectAsStateWithLifecycle()
    // Local slider state keeps dragging smooth; it is persisted when the gesture ends.
    var fontSize by remember(settings.fontSizeSp) { mutableFloatStateOf(settings.fontSizeSp) }
    var lineHeight by remember(settings.lineHeightMultiplier) { mutableFloatStateOf(settings.lineHeightMultiplier) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    Box(modifier.fillMaxSize()) {
    val appear = rememberAppearState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(top = LocalTopChromePadding.current).padding(horizontal = 16.dp).padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AccountSection()

        HabitSection(viewModel, appear)

        FluidSectionHeader("Reader", Modifier.fluidAppear(appear, "reader", 3))
        ReaderPreview(fontSize, lineHeight, settings)
        FluidGroup {
            SettingSlider(
                label = "Text size",
                valueText = "${fontSize.toInt()} sp",
                value = fontSize,
                range = ReaderSettings.FONT_SIZE_RANGE,
                onChange = { fontSize = it },
                onFinished = { viewModel.setFontSize(fontSize) },
            )
            FluidGroupDivider()
            SettingSlider(
                label = "Line height",
                valueText = "%.1f×".format(lineHeight),
                value = lineHeight,
                range = ReaderSettings.LINE_HEIGHT_RANGE,
                onChange = { lineHeight = it },
                onFinished = { viewModel.setLineHeight(lineHeight) },
            )
        }
        FluidGroup {
            SettingSwitch("Verse numbers", "Small superscript numbers inline", settings.showVerseNumbers, viewModel::setShowVerseNumbers)
            FluidGroupDivider()
            SettingSwitch("Section headings", "Titles such as “The New Birth”", settings.showHeadings, viewModel::setShowHeadings)
            FluidGroupDivider()
            SettingSwitch("Tap words for Strong’s", "Tap a word to open its Hebrew or Greek entry", settings.strongsTapEnabled, viewModel::setStrongsTap)
            FluidGroupDivider()
            SettingSwitch("Follow along", "Highlight and scroll to the verse being read aloud", settings.followAlong, viewModel::setFollowAlong)
            if (Labs.enabled) {
                FluidGroupDivider()
                SettingSwitch("Margin notes (Labs)", "Show notes beside or under the verses they belong to", settings.marginNotes, viewModel::setMarginNotes)
            }
        }
        FilledTonalButton(onClick = { viewModel.reset() }, modifier = Modifier.padding(start = 4.dp)) { Text("Reset reader settings") }

        val appearance by viewModel.appearance.collectAsStateWithLifecycle()
        FluidSectionHeader("Appearance")
        FluidGroup {
            SettingSwitch(
                "Reduce transparency",
                "Make the floating bars, sheets and player solid instead of glass",
                appearance.reduceTransparency,
                viewModel::setReduceTransparency,
            )
        }

        val audio by viewModel.audio.collectAsStateWithLifecycle()
        FluidSectionHeader("Listening")
        FluidGroup {
            SettingSwitch("Continuous play", "Keep playing into the next chapter and book", audio.continuousPlay, viewModel::setContinuousPlay)
            FluidGroupDivider()
            SettingSwitch("Download on Wi-Fi only", "Wait for an unmetered network before downloading audio", audio.downloadWifiOnly, viewModel::setDownloadWifiOnly)
        }
        FluidSectionHeader("Advanced audio")
        FluidGroup {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OverrideField(
                    label = "Audio base URL",
                    hint = "Empty uses the built-in default",
                    value = audio.baseUrlOverride,
                    onCommit = viewModel::setAudioBaseUrl,
                )
                OverrideField(
                    label = "Preferred audio format",
                    hint = "opus (default); mp3 is the automatic fallback",
                    value = audio.extensionOverride,
                    onCommit = viewModel::setAudioExtension,
                )
            }
        }

        NotesExportSection(viewModel)

        LabsSection(onOpenMemory)
        LibraryEntry(onOpenLibrary)

        // Only builds that ship the launcher provider (foss) offer launcher access; the Play build leaves it out.
        val launcherContext = LocalContext.current
        val launcherSupport = remember {
            launcherContext.packageManager.resolveContentProvider("${launcherContext.packageName}.omalauncher", 0) != null
        }
        val launchers by viewModel.launchers.collectAsStateWithLifecycle()
        if (launcherSupport) {
        FluidSectionHeader("Launchers")
        FluidGroup {
            Text(
                if (launchers.isEmpty()) {
                    "Launchers like Omalauncher can show your streak, today's goal, the verse of the day and where to continue in their widgets. One that asks shows up here; nothing is shared until you turn it on."
                } else {
                    "These launchers asked to show your streak, goal, verse of the day and where to continue in their widgets."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            launchers.forEach { app ->
                FluidGroupDivider()
                SettingSwitch(
                    app.label,
                    if (app.allowed) "Can read your reading summary" else "Asked to read your reading summary",
                    app.allowed,
                ) { viewModel.allowLauncher(app.pkg, it) }
            }
        }
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ReaderPreview(fontSize: Float, lineHeight: Float, settings: ReaderSettings) {
    val style = scriptureTextStyle(fontSize, lineHeight)
    val numberColor = MaterialTheme.colorScheme.primary
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            if (settings.showHeadings) {
                Text(
                    "The New Birth",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = ScriptureFontFamily, fontWeight = FontWeight.SemiBold,
                        fontSize = (fontSize * 1.15f).sp,
                    ),
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Text(
                buildAnnotatedString {
                    if (settings.showVerseNumbers) {
                        withStyle(
                            SpanStyle(
                                fontSize = 0.62.em, fontWeight = FontWeight.SemiBold, color = numberColor,
                                baselineShift = BaselineShift.Superscript,
                            ),
                        ) { append("16") }
                        append(" ")
                    }
                    append("For God so loved the world that ")
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("He") }
                    append(" gave His one and only Son, that everyone who believes in Him shall not perish but have eternal life.")
                },
                style = style,
            )
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, onValueChangeFinished = onFinished)
    }
}

/** A row of a settings group: the whole row toggles, with the switch as its visible state. */
@Composable
internal fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(checked, role = Role.Switch) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The row handles the toggle; the switch only shows it.
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun OverrideField(label: String, hint: String, value: String, onCommit: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        supportingText = { Text(hint) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && text != value) onCommit(text) },
    )
}
