package app.word.feature.donkey

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cor925.donkey.ui.DonkeyBottomSheet
import com.cor925.donkey.ui.DonkeySettingsScreen

@Composable
fun WordDonkeySettingsRoute(
    onBack: () -> Unit,
    viewModel: WordDonkeyViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val onDeviceStatus by viewModel.onDeviceStatus.collectAsStateWithLifecycle()
    val sheetState by viewModel.sheet.collectAsStateWithLifecycle()
    val testMsg by viewModel.connectionTestMessage.collectAsStateWithLifecycle()
    val onDeviceMsg by viewModel.onDeviceMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "gemma-model.gguf"
            viewModel.importModel(uri.toString(), name)
        }
    }

    DonkeySettingsScreen(
        settings = settings,
        onDeviceStatus = onDeviceStatus,
        onDeviceMessage = onDeviceMsg,
        contextScopes = viewModel.profile.contextScopes,
        connectedPeers = sheetState.connectedPeers,
        connectionTestMessage = testMsg,
        onBack = onBack,
        onToggleEnabled = viewModel::setEnabled,
        onToggleOnDevice = viewModel::setOnDeviceEnabled,
        onDownloadModel = viewModel::downloadModel,
        onImportModelFile = { importPicker.launch(arrayOf("*/*")) },
        onDeleteModel = viewModel::deleteModel,
        onCancelDownload = viewModel::cancelDownload,
        onToggleCloud = viewModel::setCloudEnabled,
        onSelectProvider = viewModel::setCloudProvider,
        onApiKeyChange = viewModel::setApiKey,
        onModelChange = viewModel::setCloudModel,
        onCustomBaseUrlChange = viewModel::setCustomBaseUrl,
        onTestCloud = viewModel::testCloudConnection,
        onToggleTurbo = viewModel::setTurboMode,
        onToggleScope = viewModel::setScopeEnabled,
        onToggleBridgeSharing = viewModel::setBridgeSharing,
    )
}

@Composable
fun WordDonkeySheetHost(
    initialQuery: String = "",
    contextHint: String? = null,
    autoSubmit: Boolean = false,
    onOpenDeepLink: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: WordDonkeyViewModel = hiltViewModel(),
) {
    val state by viewModel.sheet.collectAsStateWithLifecycle()
    LaunchedEffect(initialQuery, contextHint, autoSubmit) {
        viewModel.prepare(initialQuery = initialQuery, contextHint = contextHint, autoSubmit = autoSubmit)
    }
    DonkeyBottomSheet(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onSubmit = { viewModel.submit() },
        onEscalateToCloud = { q -> viewModel.submit(forceCloud = true, overrideQuery = q) },
        onApproveCloud = viewModel::approveCloudHandoff,
        onDeclineCloud = viewModel::declineCloudHandoff,
        onConfirmAction = viewModel::confirmAction,
        onOpenDeepLink = onOpenDeepLink,
        onOpenSettings = {
            onDismiss()
            onOpenSettings()
        },
        onDismiss = onDismiss,
    )
}
