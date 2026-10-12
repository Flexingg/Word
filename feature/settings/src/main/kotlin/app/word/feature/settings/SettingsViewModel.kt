package app.word.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.AudioSettings
import app.word.core.data.AudioSettingsRepository
import app.word.core.data.ReaderSettings
import app.word.core.data.ReaderSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: ReaderSettingsRepository,
    private val audioRepo: AudioSettingsRepository,
) : ViewModel() {
    val reader: StateFlow<ReaderSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings())

    val audio: StateFlow<AudioSettings> =
        audioRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioSettings())

    fun setContinuousPlay(v: Boolean) = viewModelScope.launch { audioRepo.setContinuousPlay(v) }
    fun setDownloadWifiOnly(v: Boolean) = viewModelScope.launch { audioRepo.setDownloadWifiOnly(v) }
    fun setAudioBaseUrl(v: String) = viewModelScope.launch { audioRepo.setBaseUrlOverride(v) }
    fun setAudioExtension(v: String) = viewModelScope.launch { audioRepo.setExtensionOverride(v) }

    fun setFontSize(sp: Float) = viewModelScope.launch { repo.setFontSize(sp) }
    fun setLineHeight(m: Float) = viewModelScope.launch { repo.setLineHeight(m) }
    fun setShowVerseNumbers(v: Boolean) = viewModelScope.launch { repo.setShowVerseNumbers(v) }
    fun setShowHeadings(v: Boolean) = viewModelScope.launch { repo.setShowHeadings(v) }
    fun setStrongsTap(v: Boolean) = viewModelScope.launch { repo.setStrongsTap(v) }
    fun reset() = viewModelScope.launch { repo.reset() }
}
