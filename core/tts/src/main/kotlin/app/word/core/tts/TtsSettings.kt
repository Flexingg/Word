package app.word.core.tts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.ttsDataStore: DataStore<Preferences> by preferencesDataStore(name = "tts_settings")

enum class TtsEngineKind(val id: String, val label: String, val subtitle: String) {
    OFFLINE_KOKORO("kokoro", "Offline AI (Kokoro-82M)", "Natural neural voice, 100% offline, ~98 MB one-time download"),
    OPENAI("openai", "OpenAI API", "Bring your own OpenAI (or compatible) API key, pay-per-use"),
    GOOGLE_CLOUD("google", "Google Cloud TTS", "Bring your own Google Cloud API key (Journey & Neural2)"),
    SYSTEM_TTS("system", "Device TTS", "Built-in Android speech engine, zero download"),
    ;

    companion object {
        fun fromId(id: String?): TtsEngineKind = entries.firstOrNull { it.id == id } ?: OFFLINE_KOKORO
    }
}

data class VoiceOption(val id: String, val label: String)

object TtsVoiceCatalog {
    /** Built-in speaker IDs (0..10) for kokoro-int8-en-v0_19. */
    val kokoroVoices: List<Pair<Int, String>> = listOf(
        0 to "Bella (US Female · Warm)",
        1 to "Nicole (US Female · Soft)",
        2 to "Sarah (US Female · Clear)",
        3 to "Sky (US Female · Light)",
        4 to "Adam (US Male · Deep)",
        5 to "Michael (US Male · Warm)",
        6 to "Emma (UK Female · Clear)",
        7 to "Isabella (UK Female · Warm)",
        8 to "George (UK Male · Storyteller)",
        9 to "Lewis (UK Male · Deep)",
        10 to "Default (US Female)",
    )

    val openAiModels: List<VoiceOption> = listOf(
        VoiceOption("gpt-4o-mini-tts", "gpt-4o-mini-tts (Most natural)"),
        VoiceOption("tts-1", "tts-1 (Fast, lower cost)"),
        VoiceOption("tts-1-hd", "tts-1-hd (High definition)"),
    )

    val openAiVoices: List<VoiceOption> = listOf(
        VoiceOption("sage", "Sage (Warm narrator)"),
        VoiceOption("coral", "Coral (Expressive)"),
        VoiceOption("ash", "Ash (Clear male)"),
        VoiceOption("alloy", "Alloy (Balanced)"),
        VoiceOption("ballad", "Ballad (Storyteller)"),
        VoiceOption("echo", "Echo (Deep male)"),
        VoiceOption("fable", "Fable (British)"),
        VoiceOption("nova", "Nova (Warm female)"),
        VoiceOption("onyx", "Onyx (Rich male)"),
        VoiceOption("shimmer", "Shimmer (Soft female)"),
    )

    val googleVoices: List<VoiceOption> = listOf(
        VoiceOption("en-US-Journey-F", "Journey F (US Female · Expressive)"),
        VoiceOption("en-US-Journey-D", "Journey D (US Male · Expressive)"),
        VoiceOption("en-US-Neural2-F", "Neural2 F (US Female)"),
        VoiceOption("en-US-Neural2-D", "Neural2 D (US Male)"),
        VoiceOption("en-GB-Neural2-B", "Neural2 B (UK Male)"),
        VoiceOption("en-GB-Neural2-C", "Neural2 C (UK Female)"),
    )

    fun kokoroVoiceName(id: Int): String =
        kokoroVoices.firstOrNull { it.first == id }?.second ?: "Speaker $id"
}

data class TtsSettings(
    val engine: TtsEngineKind = TtsEngineKind.OFFLINE_KOKORO,
    val kokoroVoiceId: Int = 0,
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini-tts",
    val openAiVoice: String = "sage",
    val openAiBaseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val googleApiKey: String = "",
    val googleVoice: String = "en-US-Journey-F",
    val speechRate: Float = 1.0f,
) {
    val activeVoiceLabel: String
        get() = when (engine) {
            TtsEngineKind.OFFLINE_KOKORO -> "Kokoro · ${TtsVoiceCatalog.kokoroVoiceName(kokoroVoiceId)}"
            TtsEngineKind.OPENAI -> "OpenAI · $openAiVoice ($openAiModel)"
            TtsEngineKind.GOOGLE_CLOUD -> "Google · $googleVoice"
            TtsEngineKind.SYSTEM_TTS -> "Device TTS"
        }

    companion object {
        const val DEFAULT_OPENAI_BASE_URL = "https://api.openai.com/v1"
        val SPEED_RANGE = 0.6f..2.0f
    }
}

@Singleton
class TtsSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val ENGINE = stringPreferencesKey("engine")
        val KOKORO_VOICE = intPreferencesKey("kokoro_voice_id")
        val OPENAI_KEY = stringPreferencesKey("openai_api_key")
        val OPENAI_MODEL = stringPreferencesKey("openai_model")
        val OPENAI_VOICE = stringPreferencesKey("openai_voice")
        val OPENAI_BASE_URL = stringPreferencesKey("openai_base_url")
        val GOOGLE_KEY = stringPreferencesKey("google_api_key")
        val GOOGLE_VOICE = stringPreferencesKey("google_voice")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
    }

    val settings: Flow<TtsSettings> = context.ttsDataStore.data.map { p ->
        TtsSettings(
            engine = TtsEngineKind.fromId(p[Keys.ENGINE]),
            kokoroVoiceId = (p[Keys.KOKORO_VOICE] ?: 0).coerceIn(0, 10),
            openAiApiKey = p[Keys.OPENAI_KEY].orEmpty(),
            openAiModel = p[Keys.OPENAI_MODEL]?.ifBlank { "gpt-4o-mini-tts" } ?: "gpt-4o-mini-tts",
            openAiVoice = p[Keys.OPENAI_VOICE]?.ifBlank { "sage" } ?: "sage",
            openAiBaseUrl = p[Keys.OPENAI_BASE_URL]?.ifBlank { TtsSettings.DEFAULT_OPENAI_BASE_URL }
                ?: TtsSettings.DEFAULT_OPENAI_BASE_URL,
            googleApiKey = p[Keys.GOOGLE_KEY].orEmpty(),
            googleVoice = p[Keys.GOOGLE_VOICE]?.ifBlank { "en-US-Journey-F" } ?: "en-US-Journey-F",
            speechRate = (p[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(TtsSettings.SPEED_RANGE.start, TtsSettings.SPEED_RANGE.endInclusive),
        )
    }

    suspend fun current(): TtsSettings = settings.first()

    suspend fun setEngine(engine: TtsEngineKind) {
        context.ttsDataStore.edit { it[Keys.ENGINE] = engine.id }
    }

    suspend fun setKokoroVoice(voiceId: Int) {
        context.ttsDataStore.edit { it[Keys.KOKORO_VOICE] = voiceId.coerceIn(0, 10) }
    }

    suspend fun setOpenAiConfig(apiKey: String, model: String, voice: String, baseUrl: String) {
        context.ttsDataStore.edit {
            it[Keys.OPENAI_KEY] = apiKey.trim()
            it[Keys.OPENAI_MODEL] = model.trim().ifBlank { "gpt-4o-mini-tts" }
            it[Keys.OPENAI_VOICE] = voice.trim().ifBlank { "sage" }
            it[Keys.OPENAI_BASE_URL] = baseUrl.trim().trimEnd('/').ifBlank { TtsSettings.DEFAULT_OPENAI_BASE_URL }
        }
    }

    suspend fun setGoogleConfig(apiKey: String, voice: String) {
        context.ttsDataStore.edit {
            it[Keys.GOOGLE_KEY] = apiKey.trim()
            it[Keys.GOOGLE_VOICE] = voice.trim().ifBlank { "en-US-Journey-F" }
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.ttsDataStore.edit {
            it[Keys.SPEECH_RATE] = rate.coerceIn(TtsSettings.SPEED_RANGE.start, TtsSettings.SPEED_RANGE.endInclusive)
        }
    }
}
