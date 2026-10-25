@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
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
import app.word.core.designsystem.fluid.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.Slider
import app.word.core.designsystem.fluid.Surface
import androidx.compose.material3.Switch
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
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.scriptureTextStyle

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.reader.collectAsStateWithLifecycle()
    // Local slider state keeps dragging smooth; it is persisted when the gesture ends.
    var fontSize by remember(settings.fontSizeSp) { mutableFloatStateOf(settings.fontSizeSp) }
    var lineHeight by remember(settings.lineHeightMultiplier) { mutableFloatStateOf(settings.lineHeightMultiplier) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    Box(modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HabitSection(viewModel)

        Text("Reader", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))

        ReaderPreview(fontSize, lineHeight, settings)

        SettingSlider(
            label = "Text size",
            valueText = "${fontSize.toInt()} sp",
            value = fontSize,
            range = ReaderSettings.FONT_SIZE_RANGE,
            onChange = { fontSize = it },
            onFinished = { viewModel.setFontSize(fontSize) },
        )
        SettingSlider(
            label = "Line height",
            valueText = "%.1f×".format(lineHeight),
            value = lineHeight,
            range = ReaderSettings.LINE_HEIGHT_RANGE,
            onChange = { lineHeight = it },
            onFinished = { viewModel.setLineHeight(lineHeight) },
        )
        SettingSwitch("Verse numbers", "Small superscript numbers inline", settings.showVerseNumbers, viewModel::setShowVerseNumbers)
        SettingSwitch("Section headings", "Titles such as “The New Birth”", settings.showHeadings, viewModel::setShowHeadings)
        SettingSwitch("Tap words for Strong’s", "Tap a word to open its Hebrew or Greek entry", settings.strongsTapEnabled, viewModel::setStrongsTap)
        SettingSwitch("Follow along", "Highlight and scroll to the verse being read aloud", settings.followAlong, viewModel::setFollowAlong)
        OutlinedButton(onClick = { viewModel.reset() }) { Text("Reset reader settings") }

        val appearance by viewModel.appearance.collectAsStateWithLifecycle()
        Text("Appearance", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        SettingSwitch(
            "Reduce transparency",
            "Make the floating bars and player solid instead of glass",
            appearance.reduceTransparency,
            viewModel::setReduceTransparency,
        )

        val audio by viewModel.audio.collectAsStateWithLifecycle()
        Text("Listening", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        SettingSwitch("Continuous play", "Keep playing into the next chapter and book", audio.continuousPlay, viewModel::setContinuousPlay)
        SettingSwitch("Download on Wi-Fi only", "Wait for an unmetered network before downloading audio", audio.downloadWifiOnly, viewModel::setDownloadWifiOnly)
        Text("Advanced", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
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

        NotesExportSection(viewModel)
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
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, onValueChangeFinished = onFinished)
    }
}

@Composable
internal fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = { onChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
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
