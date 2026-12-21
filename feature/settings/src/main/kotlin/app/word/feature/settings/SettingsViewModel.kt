package app.word.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.word.core.data.AppearanceSettings
import app.word.core.data.AppearanceSettingsRepository
import app.word.core.data.AudioSettings
import app.word.core.data.AudioSettingsRepository
import app.word.core.data.HabitRepository
import app.word.core.data.HabitSettings
import app.word.core.data.HabitSettingsRepository
import app.word.core.data.ReaderSettings
import app.word.core.data.ReminderTimeMode
import app.word.core.model.habit.DailyGoal
import app.word.core.model.habit.GoalType
import app.word.core.model.habit.ReminderTimeLearner
import app.word.core.model.habit.StreakRule
import java.time.LocalTime
import app.word.core.data.ReaderSettingsRepository
import app.word.core.data.VaultSettings
import app.word.core.data.VaultSettingsRepository
import app.word.core.data.backup.BackupException
import app.word.core.data.backup.BackupService
import app.word.core.data.backup.RestoreMode
import app.word.core.data.backup.RestorePreview
import app.word.core.data.vault.VaultSyncScheduler
import android.net.Uri
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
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
    private val appearanceRepo: AppearanceSettingsRepository,
    private val vaultRepo: VaultSettingsRepository,
    private val scheduler: VaultSyncScheduler,
    private val backup: BackupService,
    private val habitRepo: HabitSettingsRepository,
    private val habit: HabitRepository,
) : ViewModel() {
    val vault: StateFlow<VaultSettings> =
        vaultRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultSettings())

    private val _restore = MutableStateFlow<RestorePreview?>(null)

    /** A backup file waiting for the user to confirm replace / merge. */
    val pendingRestore = _restore.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** The user picked a folder; the caller has already persisted the permission. */
    fun setVaultFolder(uri: Uri) = viewModelScope.launch {
        vaultRepo.setTree(uri.toString())
        vaultRepo.setEnabled(true)
        scheduler.requestSync(delaySeconds = 1, force = true)
    }

    fun setVaultEnabled(on: Boolean) = viewModelScope.launch { vaultRepo.setEnabled(on) }

    /** Also read edits made in the folder back into the app. Turning it on checks the folder soon. */
    fun setVaultTwoWay(on: Boolean) = viewModelScope.launch {
        vaultRepo.setTwoWay(on)
        if (on) scheduler.requestSync(delaySeconds = 1)
    }
    fun syncNow() { scheduler.syncNow(); _messages.trySend("Sync started") }
    fun forgetVault() = viewModelScope.launch { vaultRepo.setTree(null) }

    fun exportZip(uri: Uri) = viewModelScope.launch {
        _messages.send(try { "Exported ${backup.exportZip(uri)} files" } catch (e: Exception) { "Export failed: ${e.message}" })
    }

    fun exportBackup(uri: Uri) = viewModelScope.launch {
        _messages.send(try { backup.exportBackup(uri); "Backup saved" } catch (e: Exception) { "Backup failed: ${e.message}" })
    }

    fun inspectBackup(uri: Uri) = viewModelScope.launch {
        try {
            _restore.value = backup.inspect(uri)
        } catch (e: BackupException) {
            _messages.send(e.message ?: "Unreadable backup")
        } catch (e: Exception) {
            _messages.send("Could not read the file: ${e.message}")
        }
    }

    fun cancelRestore() = _restore.update { null }

    fun restore(mode: RestoreMode) {
        val p = _restore.value ?: return
        _restore.value = null
        viewModelScope.launch {
            _messages.send(try { backup.restore(p, mode).summary } catch (e: Exception) { "Restore failed: ${e.message}" })
        }
    }

    val reader: StateFlow<ReaderSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings())

    val audio: StateFlow<AudioSettings> =
        audioRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioSettings())

    val appearance: StateFlow<AppearanceSettings> =
        appearanceRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppearanceSettings())

    fun setThemeMode(v: app.word.core.model.ThemeMode) = viewModelScope.launch { appearanceRepo.setThemeMode(v) }
    fun setThemeColor(v: app.word.core.model.ThemeColor) = viewModelScope.launch { appearanceRepo.setThemeColor(v) }
    fun setColorStyle(v: app.word.core.model.ColorStyle) = viewModelScope.launch { appearanceRepo.setColorStyle(v) }
    fun setUiSize(v: app.word.core.model.UiSize) = viewModelScope.launch { appearanceRepo.setUiSize(v) }
    fun setReduceTransparency(v: Boolean) = viewModelScope.launch { appearanceRepo.setReduceTransparency(v) }

    fun setContinuousPlay(v: Boolean) = viewModelScope.launch { audioRepo.setContinuousPlay(v) }
    fun setDownloadWifiOnly(v: Boolean) = viewModelScope.launch { audioRepo.setDownloadWifiOnly(v) }
    fun setAudioBaseUrl(v: String) = viewModelScope.launch { audioRepo.setBaseUrlOverride(v) }
    fun setAudioExtension(v: String) = viewModelScope.launch { audioRepo.setExtensionOverride(v) }

    fun setFontSize(sp: Float) = viewModelScope.launch { repo.setFontSize(sp) }
    fun setLineHeight(m: Float) = viewModelScope.launch { repo.setLineHeight(m) }
    fun setShowVerseNumbers(v: Boolean) = viewModelScope.launch { repo.setShowVerseNumbers(v) }
    fun setShowHeadings(v: Boolean) = viewModelScope.launch { repo.setShowHeadings(v) }
    fun setStrongsTap(v: Boolean) = viewModelScope.launch { repo.setStrongsTap(v) }
    fun setFollowAlong(v: Boolean) = viewModelScope.launch { repo.setFollowAlong(v) }
    fun setMarginNotes(v: Boolean) = viewModelScope.launch { repo.setMarginNotes(v) }
    fun reset() = viewModelScope.launch { repo.reset() }

    // ----- habits ---------------------------------------------------------------------------------------------

    val habitSettings: StateFlow<HabitSettings> =
        habitRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HabitSettings())

    /** The time the automatic reminder would use right now, and whether it is learned or the 07:30 fallback. */
    val learnedReminder = MutableStateFlow(app.word.core.model.habit.LearnedTime(ReminderTimeLearner.FALLBACK, false))

    fun refreshLearnedReminder() {
        viewModelScope.launch {
            val starts = habit.recentSessionStarts(ReminderTimeLearner.WINDOW_DAYS)
            learnedReminder.value = ReminderTimeLearner.learn(starts, java.time.ZoneId.systemDefault(), System.currentTimeMillis())
        }
    }

    fun setGoalType(type: GoalType) = viewModelScope.launch {
        val cur = habitRepo.current().goal
        val value = when (type) {
            GoalType.MINUTES -> if (cur.type == GoalType.MINUTES) cur.value else 5
            GoalType.CHAPTERS -> if (cur.type == GoalType.CHAPTERS) cur.value else 1
            GoalType.PLAN -> 1
        }
        habitRepo.setGoal(DailyGoal(type, value))
    }

    fun setGoalValue(value: Int) = viewModelScope.launch {
        habitRepo.setGoal(habitRepo.current().goal.copy(value = value))
    }

    fun setStreakRule(rule: StreakRule) = viewModelScope.launch { habitRepo.setStreakRule(rule) }
    fun setRemindersEnabled(on: Boolean) = viewModelScope.launch { habitRepo.setRemindersEnabled(on) }
    fun setReminderMode(mode: ReminderTimeMode) = viewModelScope.launch { habitRepo.setReminderMode(mode) }
    fun setFixedReminder(t: LocalTime) = viewModelScope.launch { habitRepo.setFixedReminder(t) }
    fun setWeeklySummary(on: Boolean) = viewModelScope.launch { habitRepo.setWeeklySummary(on) }
}
