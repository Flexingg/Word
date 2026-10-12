package app.word.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) : ViewModel() {
    val reader: StateFlow<ReaderSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings())

    fun setFontSize(sp: Float) = viewModelScope.launch { repo.setFontSize(sp) }
    fun setLineHeight(m: Float) = viewModelScope.launch { repo.setLineHeight(m) }
    fun setShowVerseNumbers(v: Boolean) = viewModelScope.launch { repo.setShowVerseNumbers(v) }
    fun setShowHeadings(v: Boolean) = viewModelScope.launch { repo.setShowHeadings(v) }
    fun setStrongsTap(v: Boolean) = viewModelScope.launch { repo.setStrongsTap(v) }
    fun reset() = viewModelScope.launch { repo.reset() }
}
