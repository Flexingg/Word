@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.word.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.word.core.designsystem.FluidGroup
import app.word.core.designsystem.FluidGroupDivider
import app.word.core.designsystem.FluidScaffold
import app.word.core.designsystem.FluidSectionHeader
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.fluid.FilledTonalButton
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.LinearProgressIndicator
import app.word.core.designsystem.fluid.OutlinedButton
import app.word.core.designsystem.fluid.OutlinedTextField
import app.word.core.designsystem.fluid.Slider
import app.word.core.designsystem.fluid.SnackbarHost
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.tts.BookAudioPlayer
import app.word.core.tts.BookAudioState
import app.word.core.tts.KokoroModelManager
import app.word.core.tts.KokoroModelState
import app.word.core.tts.TtsEngine
import app.word.core.tts.TtsEngineKind
import app.word.core.tts.TtsSettings
import app.word.core.tts.TtsSettingsStore
import app.word.core.tts.TtsVoiceCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BookAudioSettingsViewModel @Inject constructor(
    private val settingsStore: TtsSettingsStore,
    private val kokoroManager: KokoroModelManager,
    private val audioPlayer: BookAudioPlayer,
    private val ttsEngine: TtsEngine,
) : ViewModel() {

    val settings: StateFlow<TtsSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, TtsSettings())

    val kokoroState: StateFlow<KokoroModelState> = kokoroManager.state
    val playerState: StateFlow<BookAudioState> = audioPlayer.state

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    fun setEngine(engine: TtsEngineKind) {
        viewModelScope.launch { settingsStore.setEngine(engine) }
    }

    fun setKokoroVoice(voiceId: Int) {
        viewModelScope.launch { settingsStore.setKokoroVoice(voiceId) }
    }

    fun startKokoroDownload() = kokoroManager.startDownload()

    fun cancelKokoroDownload() = kokoroManager.cancelDownload()

    fun deleteKokoroModel() {
        viewModelScope.launch {
            audioPlayer.stop()
            ttsEngine.releaseKokoro()
            kokoroManager.deleteModel()
            _messages.tryEmit("Offline voice model removed")
        }
    }

    fun saveOpenAi(apiKey: String, model: String, voice: String, baseUrl: String) {
        viewModelScope.launch {
            settingsStore.setOpenAiConfig(apiKey, model, voice, baseUrl)
            _messages.tryEmit("OpenAI voice settings saved")
        }
    }

    fun saveGoogle(apiKey: String, model: String, voice: String) {
        viewModelScope.launch {
            settingsStore.setGoogleConfig(apiKey, model, voice)
            _messages.tryEmit("Google Gemini TTS settings saved")
        }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { settingsStore.setSpeechRate(rate) }
    }

    fun testVoice() {
        if (audioPlayer.state.value.isPlaying || audioPlayer.state.value.isLoading) {
            audioPlayer.stop()
        } else {
            audioPlayer.playTestSample()
        }
    }

    fun clearError() = audioPlayer.clearError()
}

@Composable
fun BookAudioSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BookAudioSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val kokoroState by viewModel.kokoroState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(playerState.error) {
        val err = playerState.error ?: return@LaunchedEffect
        snackbar.showSnackbar(err)
        viewModel.clearError()
    }

    var speed by remember(settings.speechRate) { mutableFloatStateOf(settings.speechRate) }
    var openAiKey by remember(settings.openAiApiKey) { mutableStateOf(settings.openAiApiKey) }
    var openAiModel by remember(settings.openAiModel) { mutableStateOf(settings.openAiModel) }
    var openAiVoice by remember(settings.openAiVoice) { mutableStateOf(settings.openAiVoice) }
    var openAiBaseUrl by remember(settings.openAiBaseUrl) { mutableStateOf(settings.openAiBaseUrl) }
    var showOpenAiKey by remember { mutableStateOf(false) }

    var googleKey by remember(settings.googleApiKey) { mutableStateOf(settings.googleApiKey) }
    var googleModel by remember(settings.googleModel) { mutableStateOf(settings.googleModel) }
    var googleVoice by remember(settings.googleVoice) { mutableStateOf(settings.googleVoice) }
    var showGoogleKey by remember { mutableStateOf(false) }

    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    FluidScaffold(
        modifier = modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        topBar = {
            FluidTopBar(topBarScroll) {
                TopAppBar(
                    colors = fluidTopAppBarColors(),
                    title = { Text("Audiobook & TTS") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    scrollBehavior = topBarScroll,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Choose how imported books are read aloud or generated into offline audiobooks. Generated books can be exported as .wordaudio.zip packs and shared with family.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )

            FluidSectionHeader("Voice engine")
            FluidGroup {
                TtsEngineKind.entries.forEachIndexed { idx, kind ->
                    if (idx > 0) FluidGroupDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setEngine(kind) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.engine == kind,
                            onClick = { viewModel.setEngine(kind) },
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(kind.label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                kind.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Engine-specific configuration card
            when (settings.engine) {
                TtsEngineKind.OFFLINE_KOKORO -> {
                    FluidSectionHeader("Offline AI model (Kokoro-82M)")
                    FluidGroup {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (val st = kokoroState) {
                                KokoroModelState.NotDownloaded -> {
                                    Text(
                                        "One-time ~98 MB download. Runs 100% locally on your phone with no API keys or internet needed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    FilledTonalButton(onClick = viewModel::startKokoroDownload) {
                                        Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Download Kokoro-82M (~98 MB)")
                                    }
                                }
                                is KokoroModelState.Downloading -> {
                                    Text(
                                        "Downloading model… ${formatSize(st.bytesDownloaded)} / ${formatSize(st.totalBytes)}",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth())
                                    TextButton(onClick = viewModel::cancelKokoroDownload) { Text("Cancel") }
                                }
                                KokoroModelState.Extracting -> {
                                    Text("Extracting neural voice files…", style = MaterialTheme.typography.labelLarge)
                                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                is KokoroModelState.Ready -> {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "Ready offline (${formatSize(st.sizeBytes)})",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        TextButton(onClick = viewModel::deleteKokoroModel) {
                                            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Delete")
                                        }
                                    }
                                }
                                is KokoroModelState.Error -> {
                                    Text(
                                        st.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    FilledTonalButton(onClick = viewModel::startKokoroDownload) {
                                        Text("Retry download")
                                    }
                                }
                            }

                            Text("Voice", style = MaterialTheme.typography.titleSmall)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                TtsVoiceCatalog.kokoroVoices.forEach { (id, label) ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { viewModel.setKokoroVoice(id) }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = settings.kokoroVoiceId == id,
                                            onClick = { viewModel.setKokoroVoice(id) },
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(label, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }

                TtsEngineKind.OPENAI -> {
                    FluidSectionHeader("OpenAI (or compatible) API")
                    FluidGroup {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = openAiKey,
                                onValueChange = { openAiKey = it },
                                label = { Text("API key") },
                                placeholder = { Text("sk-...") },
                                singleLine = true,
                                visualTransformation = if (showOpenAiKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showOpenAiKey = !showOpenAiKey }) {
                                        Icon(
                                            if (showOpenAiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (showOpenAiKey) "Hide key" else "Show key",
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Text("Model", style = MaterialTheme.typography.titleSmall)
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TtsVoiceCatalog.openAiModels.forEach { opt ->
                                    FilterChip(
                                        selected = openAiModel == opt.id,
                                        onClick = { openAiModel = opt.id },
                                        label = { Text(opt.label) },
                                    )
                                }
                            }

                            Text("Voice", style = MaterialTheme.typography.titleSmall)
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TtsVoiceCatalog.openAiVoices.forEach { opt ->
                                    FilterChip(
                                        selected = openAiVoice == opt.id,
                                        onClick = { openAiVoice = opt.id },
                                        label = { Text(opt.label) },
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = openAiBaseUrl,
                                onValueChange = { openAiBaseUrl = it },
                                label = { Text("Base URL") },
                                supportingText = { Text("Default: https://api.openai.com/v1 (or any OpenAI-compatible TTS endpoint)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { viewModel.saveOpenAi(openAiKey, openAiModel, openAiVoice, openAiBaseUrl) },
                                ) { Text("Save OpenAI settings") }
                            }
                            Text(
                                "Stored locally on this device only — never synced to Firestore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                TtsEngineKind.GOOGLE_CLOUD -> {
                    FluidSectionHeader("Google Gemini TTS (AI Studio)")
                    FluidGroup {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = googleKey,
                                onValueChange = { googleKey = it },
                                label = { Text("Gemini API key") },
                                placeholder = { Text("AIza...") },
                                supportingText = { Text("Create a key at aistudio.google.com/apikey (free tier & pay-as-you-go)") },
                                singleLine = true,
                                visualTransformation = if (showGoogleKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showGoogleKey = !showGoogleKey }) {
                                        Icon(
                                            if (showGoogleKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (showGoogleKey) "Hide key" else "Show key",
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Text("Model", style = MaterialTheme.typography.titleSmall)
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TtsVoiceCatalog.googleModels.forEach { opt ->
                                    FilterChip(
                                        selected = googleModel == opt.id,
                                        onClick = { googleModel = opt.id },
                                        label = { Text(opt.label) },
                                    )
                                }
                            }

                            Text("Voice", style = MaterialTheme.typography.titleSmall)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                TtsVoiceCatalog.googleVoices.forEach { opt ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { googleVoice = opt.id }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = googleVoice == opt.id,
                                            onClick = { googleVoice = opt.id },
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(opt.label, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = { viewModel.saveGoogle(googleKey, googleModel, googleVoice) },
                            ) { Text("Save Gemini TTS settings") }
                            Text(
                                "Stored locally on this device only — never synced to Firestore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                TtsEngineKind.SYSTEM_TTS -> {
                    FluidSectionHeader("Device TTS")
                    FluidGroup {
                        Text(
                            "Uses your Android system Text-to-Speech engine. No downloads or API keys required.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }

            FluidSectionHeader("Playback")
            FluidGroup {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Speech speed", style = MaterialTheme.typography.titleMedium)
                        Text("%.2f×".format(speed), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = speed,
                        onValueChange = { speed = it },
                        valueRange = TtsSettings.SPEED_RANGE,
                        onValueChangeFinished = { viewModel.setSpeechRate(speed) },
                    )
                    Spacer(Modifier.padding(top = 4.dp))
                    val testing = playerState.isPlaying || playerState.isLoading
                    OutlinedButton(
                        onClick = {
                            // Auto-save API fields before testing if user edited them
                            when (settings.engine) {
                                TtsEngineKind.OPENAI -> viewModel.saveOpenAi(openAiKey, openAiModel, openAiVoice, openAiBaseUrl)
                                TtsEngineKind.GOOGLE_CLOUD -> viewModel.saveGoogle(googleKey, googleModel, googleVoice)
                                else -> {}
                            }
                            viewModel.testVoice()
                        },
                    ) {
                        Icon(if (testing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                playerState.isLoading -> "Synthesizing sample…"
                                playerState.isPlaying -> "Stop sample"
                                else -> "Test voice"
                            },
                        )
                    }
                }
            }
        }
    }
}
