package app.word.feature.donkey

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cor925.donkey.bridge.DonkeyBridgeClient
import com.cor925.donkey.core.ChatHistoryTurn
import com.cor925.donkey.core.CloudLlmClient
import com.cor925.donkey.core.CloudProviderId
import com.cor925.donkey.core.DonkeyAppProfile
import com.cor925.donkey.core.DonkeyProposedAction
import com.cor925.donkey.core.DonkeyRouter
import com.cor925.donkey.core.DonkeySettings
import com.cor925.donkey.core.DonkeySettingsRepository
import com.cor925.donkey.core.DonkeyTurnResult
import com.cor925.donkey.core.OnDeviceEngine
import com.cor925.donkey.core.OnDeviceModelInfo
import com.cor925.donkey.core.OnDeviceStatus
import com.cor925.donkey.ui.DonkeyMessageItem
import com.cor925.donkey.ui.DonkeySheetState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class WordDonkeyViewModel @Inject constructor(
    private val router: DonkeyRouter,
    private val settingsRepo: DonkeySettingsRepository,
    private val onDeviceEngine: OnDeviceEngine,
    private val cloudClient: CloudLlmClient,
    private val bridgeClient: DonkeyBridgeClient,
    val profile: DonkeyAppProfile,
) : ViewModel() {

    val settings: StateFlow<DonkeySettings> = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        DonkeySettings(),
    )

    val onDeviceStatus: StateFlow<OnDeviceStatus> = onDeviceEngine.status.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        OnDeviceStatus.Unsupported("Checking on-device AI…"),
    )

    private val _sheet = MutableStateFlow(DonkeySheetState())
    val sheet: StateFlow<DonkeySheetState> = _sheet.asStateFlow()

    private val _connectionTestMessage = MutableStateFlow<String?>(null)
    val connectionTestMessage: StateFlow<String?> = _connectionTestMessage.asStateFlow()

    private val _onDeviceMessage = MutableStateFlow<String?>(null)
    val onDeviceMessage: StateFlow<String?> = _onDeviceMessage.asStateFlow()

    private var activeContextHint: String? = null

    init {
        refreshPeers()
    }

    fun refreshPeers() {
        viewModelScope.launch {
            val peers = bridgeClient.discoverPeers(profile.appId).map { it.peer.displayName }.distinct()
            _sheet.update { it.copy(connectedPeers = peers) }
        }
    }

    fun prepare(initialQuery: String = "", contextHint: String? = null, autoSubmit: Boolean = false) {
        activeContextHint = contextHint
        _sheet.update {
            it.copy(
                query = initialQuery,
                contextBanner = contextHint?.lines()?.firstOrNull()?.take(120),
                error = null,
            )
        }
        refreshPeers()
        if (autoSubmit && initialQuery.isNotBlank()) {
            submit()
        }
    }

    fun onQueryChange(q: String) {
        _sheet.update { it.copy(query = q, error = null) }
    }

    fun submit(forceCloud: Boolean = false, overrideQuery: String? = null) {
        val q = (overrideQuery ?: _sheet.value.query).trim()
        if (q.isEmpty()) return

        val history = _sheet.value.messages.map { ChatHistoryTurn(it.fromUser, it.text) }
        val userMsg = DonkeyMessageItem(id = UUID.randomUUID().toString(), fromUser = true, text = q)
        _sheet.update {
            it.copy(
                query = if (overrideQuery == null) "" else it.query,
                loading = true,
                messages = if (overrideQuery == null) it.messages + userMsg else it.messages,
                pendingPermission = null,
                needsCloudSetup = null,
                error = null,
            )
        }

        viewModelScope.launch {
            val result = router.ask(
                query = q,
                settings = settings.value,
                history = history,
                contextHint = activeContextHint,
                forceCloud = forceCloud,
            )
            applyResult(q, result)
        }
    }

    fun approveCloudHandoff() {
        val pending = _sheet.value.pendingPermission ?: return
        val history = _sheet.value.messages.map { ChatHistoryTurn(it.fromUser, it.text) }
        _sheet.update { it.copy(loading = true, pendingPermission = null, error = null) }
        viewModelScope.launch {
            val result = router.approveCloudHandoff(pending, settings.value, history)
            applyResult(pending.pendingQuery, result)
        }
    }

    fun declineCloudHandoff() {
        val pending = _sheet.value.pendingPermission ?: return
        _sheet.update { state ->
            val msg = DonkeyMessageItem(
                id = UUID.randomUUID().toString(),
                fromUser = false,
                text = "Kept offline — nothing was sent to ${pending.provider.shortName}.",
                cards = pending.localCards,
            )
            state.copy(pendingPermission = null, messages = state.messages + msg)
        }
    }

    fun confirmAction(action: DonkeyProposedAction) {
        viewModelScope.launch {
            router.executeConfirmedAction(action).fold(
                onSuccess = { confirmation ->
                    _sheet.update { state ->
                        val msg = DonkeyMessageItem(
                            id = UUID.randomUUID().toString(),
                            fromUser = false,
                            text = confirmation,
                        )
                        state.copy(messages = state.messages + msg)
                    }
                },
                onFailure = { err ->
                    _sheet.update { it.copy(error = err.message ?: "Action failed.") }
                },
            )
        }
    }

    private fun applyResult(originalQuery: String, result: DonkeyTurnResult) {
        _sheet.update { state ->
            when (result) {
                is DonkeyTurnResult.Answered -> state.copy(
                    loading = false,
                    messages = state.messages + DonkeyMessageItem(
                        id = UUID.randomUUID().toString(),
                        fromUser = false,
                        text = result.text,
                        source = result.source,
                        engineLabel = result.engineLabel,
                        cards = result.cards,
                        actions = result.actions,
                        canEscalateToCloud = result.canEscalateToCloud,
                        originalQuery = originalQuery,
                    ),
                )
                is DonkeyTurnResult.AwaitingCloudPermission -> state.copy(
                    loading = false,
                    pendingPermission = result,
                )
                is DonkeyTurnResult.NeedsCloudSetup -> state.copy(
                    loading = false,
                    needsCloudSetup = result,
                )
                is DonkeyTurnResult.Error -> state.copy(
                    loading = false,
                    error = result.message,
                )
            }
        }
    }

    // Settings actions
    fun setEnabled(v: Boolean) { viewModelScope.launch { settingsRepo.setEnabled(v) } }
    fun setOnDeviceEnabled(v: Boolean) { viewModelScope.launch { settingsRepo.setOnDeviceEnabled(v) } }
    fun setCloudEnabled(v: Boolean) { viewModelScope.launch { settingsRepo.setCloudEnabled(v) } }
    fun setCloudProvider(p: CloudProviderId) { viewModelScope.launch { settingsRepo.setCloudProvider(p) } }
    fun setApiKey(p: CloudProviderId, key: String) { settingsRepo.setApiKey(p, key) }
    fun setCloudModel(p: CloudProviderId, m: String) { viewModelScope.launch { settingsRepo.setCloudModel(p, m) } }
    fun setCustomBaseUrl(url: String) { viewModelScope.launch { settingsRepo.setCustomBaseUrl(url) } }
    fun setTurboMode(v: Boolean) { viewModelScope.launch { settingsRepo.setTurboMode(v) } }
    fun setBridgeSharing(v: Boolean) { viewModelScope.launch { settingsRepo.setBridgeSharingEnabled(v) } }
    fun setScopeEnabled(scopeId: String, enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setScopeEnabled(scopeId, enabled, profile.contextScopes) }
    }

    fun downloadModel(model: OnDeviceModelInfo, authToken: String? = null) {
        _onDeviceMessage.value = null
        viewModelScope.launch {
            onDeviceEngine.downloadModel(model, authToken).onFailure { err ->
                _onDeviceMessage.value = err.message ?: "Download failed."
            }
        }
    }

    fun importModel(uriString: String, displayName: String) {
        _onDeviceMessage.value = null
        viewModelScope.launch {
            onDeviceEngine.importModelFromUri(uriString, displayName).onFailure { err ->
                _onDeviceMessage.value = err.message ?: "Import failed."
            }
        }
    }

    fun deleteModel() {
        _onDeviceMessage.value = null
        viewModelScope.launch {
            onDeviceEngine.deleteModel().onFailure { err ->
                _onDeviceMessage.value = err.message ?: "Delete failed."
            }
        }
    }

    fun cancelDownload() {
        onDeviceEngine.cancelDownload()
        _onDeviceMessage.value = "Download cancelled."
    }

    fun testCloudConnection() {
        val cfg = settings.value.activeCloudConfig() ?: return
        _connectionTestMessage.value = "Testing ${cfg.provider.shortName}…"
        viewModelScope.launch {
            cloudClient.testConnection(cfg).fold(
                onSuccess = { models ->
                    _connectionTestMessage.value = "Connected (${models.size} models available)"
                },
                onFailure = { err ->
                    _connectionTestMessage.value = err.message ?: "Connection failed"
                },
            )
        }
    }
}
