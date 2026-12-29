package com.example

import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.OperationState
import com.example.core.storage.BrowserFileEntry
import com.example.core.storage.FileFilterKind
import com.example.core.storage.StorageManagerHelper
import com.example.ui.components.AuthRequiredDialog
import com.example.ui.components.DaActionAuthDialog
import com.example.ui.components.InAppFileBrowserSheet
import com.example.ui.components.ModeBadge
import com.example.ui.components.PreFlashConfirmDialog
import com.example.ui.components.ProtectedPartitionDialog
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.screens.DaPayloadScreen
import com.example.ui.screens.FlashHubScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkAppBackgroundBrush
import com.example.ui.theme.MtkRescueTheme
import com.example.ui.viewmodel.ConnectionStepperMapper
import com.example.ui.viewmodel.DaActionType
import com.example.ui.viewmodel.FileBrowserTarget
import com.example.ui.viewmodel.MtkRescueViewModel

private enum class AppNavTab(
    val labelRes: Int,
    val titleRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
    val tag: String
) {
    MONITOR(R.string.nav_monitor, R.string.title_usb_telemetry, Icons.Rounded.Monitor, Icons.Outlined.Monitor, "tab_monitor"),
    DA_FILES(R.string.nav_da_payload, R.string.title_da_payload, Icons.Rounded.Memory, Icons.Outlined.Memory, "tab_da"),
    FLASH(R.string.nav_fastboot, R.string.title_fastboot_flash, Icons.Rounded.Bolt, Icons.Outlined.Bolt, "tab_fastboot"),
    TERMINAL(R.string.nav_terminal, R.string.title_terminal, Icons.Rounded.Terminal, Icons.Outlined.Terminal, "tab_terminal"),
    LOGS(R.string.nav_logs, R.string.title_event_logs, Icons.Rounded.Description, Icons.Outlined.Description, "tab_logs")
}

class MainActivity : ComponentActivity() {
    private val viewModel: MtkRescueViewModel by viewModels()

    private val pickDaLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onDaFilePicked(it) }
    }

    private val pickAuthLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onAuthFilePicked(it) }
    }

    private val pickCertLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onCertFilePicked(it) }
    }

    private val pickPreloaderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onPreloaderFilePicked(it) }
    }

    private val pickPayloadLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onBromPayloadPicked(it) }
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onImagePicked(it) }
    }

    private val pickScatterLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onScatterFilePicked(it) }
    }

    private val pickScatterTreeLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.onScatterTreePicked(it) }
    }

    private var pendingTerminalTokenCallback: ((String?) -> Unit)? = null

    private val pickTerminalFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val token = uri?.let { viewModel.attachTerminalPickedUri(it) }
        pendingTerminalTokenCallback?.invoke(token)
        pendingTerminalTokenCallback = null
    }

    private val exportLogsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        uri?.let { viewModel.writeLogsToUri(it) }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onStart()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAllFilesAccess()
    }

    override fun onStop() {
        viewModel.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        viewModel.onStop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUsbAttachIntent(intent)
    }

    private fun handleUsbAttachIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = IntentCompat.getParcelableExtra(
                intent,
                UsbManager.EXTRA_DEVICE,
                UsbDevice::class.java
            )
            device?.let { viewModel.onUsbAttached(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleUsbAttachIntent(intent)
        }
        setContent {
            val useDynamicColor by viewModel.useDynamicColor.collectAsStateWithLifecycle()
            MtkRescueTheme(useDynamicColor = useDynamicColor) {
                MtkRescueApp(
                    viewModel = viewModel,
                    useDynamicColor = useDynamicColor,
                    onToggleDynamicColor = { viewModel.setDynamicColor(!useDynamicColor) },
                    onPickDa = { pickDaLauncher.launch(arrayOf("*/*")) },
                    onPickAuth = { pickAuthLauncher.launch(arrayOf("*/*")) },
                    onPickCert = { pickCertLauncher.launch(arrayOf("*/*")) },
                    onPickPreloader = { pickPreloaderLauncher.launch(arrayOf("*/*")) },
                    onPickPayload = { pickPayloadLauncher.launch(arrayOf("*/*")) },
                    onPickImage = { pickImageLauncher.launch(arrayOf("*/*")) },
                    onPickScatterFolder = { pickScatterTreeLauncher.launch(null) },
                    onPickScatterFile = { pickScatterLauncher.launch(arrayOf("text/*", "application/xml", "*/*")) },
                    onPickTerminalSaf = { cb ->
                        pendingTerminalTokenCallback = cb
                        pickTerminalFileLauncher.launch(arrayOf("*/*"))
                    },
                    onRequestAllFilesAccess = {
                        try {
                            startActivity(StorageManagerHelper.buildAllFilesAccessIntent(this))
                        } catch (_: Exception) {
                            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    },
                    onExportLogs = { exportLogsLauncher.launch("mtk_rescue_log.txt") }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MtkRescueApp(
    viewModel: MtkRescueViewModel,
    useDynamicColor: Boolean,
    onToggleDynamicColor: () -> Unit,
    onPickDa: () -> Unit,
    onPickAuth: () -> Unit,
    onPickCert: () -> Unit,
    onPickPreloader: () -> Unit,
    onPickPayload: () -> Unit,
    onPickImage: () -> Unit,
    onPickScatterFolder: () -> Unit,
    onPickScatterFile: () -> Unit,
    onPickTerminalSaf: ((String?) -> Unit) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onExportLogs: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tabs = AppNavTab.entries
    var selectedTab by rememberSaveable { mutableStateOf(AppNavTab.MONITOR) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showDaInfoDialog by rememberSaveable { mutableStateOf(false) }
    var autoScrollLogs by rememberSaveable { mutableStateOf(true) }
    var insertedTerminalToken by remember { mutableStateOf<String?>(null) }

    val snapshot by viewModel.usbSnapshot.collectAsStateWithLifecycle()
    val telemetry by viewModel.mtkTelemetry.collectAsStateWithLifecycle()
    val opState by viewModel.operationState.collectAsStateWithLifecycle()
    val attemptSummary by viewModel.attemptSummary.collectAsStateWithLifecycle()
    val attemptHistory by viewModel.attemptHistory.collectAsStateWithLifecycle()
    val lastTransferDetail by viewModel.lastTransferDetail.collectAsStateWithLifecycle()
    val daInspection by viewModel.daInspection.collectAsStateWithLifecycle()
    val daParams by viewModel.daParams.collectAsStateWithLifecycle()
    val authFile by viewModel.authFile.collectAsStateWithLifecycle()
    val certFile by viewModel.certFile.collectAsStateWithLifecycle()
    val preloaderFile by viewModel.preloaderFile.collectAsStateWithLifecycle()
    val bromPayloadFile by viewModel.bromPayloadFile.collectAsStateWithLifecycle()
    val bromPayloadAddrHex by viewModel.bromPayloadAddrHex.collectAsStateWithLifecycle()
    val xflashMap by viewModel.xflashMap.collectAsStateWithLifecycle()
    val fastbootState by viewModel.fastbootState.collectAsStateWithLifecycle()
    val scatterState by viewModel.scatterState.collectAsStateWithLifecycle()
    val bootControlState by viewModel.bootControlState.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val terminalHistory by viewModel.terminalHistory.collectAsStateWithLifecycle()
    val attachedTerminalFiles by viewModel.attachedTerminalFiles.collectAsStateWithLifecycle()
    val terminalCwd by viewModel.terminalCwd.collectAsStateWithLifecycle()
    val hasAllFilesAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val recentFiles by viewModel.recentFiles.collectAsStateWithLifecycle()
    val fileBrowserTarget by viewModel.fileBrowserTarget.collectAsStateWithLifecycle()
    val vbmetaPatchModal by viewModel.vbmetaPatchModal.collectAsStateWithLifecycle()
    val dangerLockModal by viewModel.dangerLockModal.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val attemptLogs by viewModel.attemptLogs.collectAsStateWithLifecycle()
    val pendingDaAction by viewModel.pendingDaAction.collectAsStateWithLifecycle()
    val authPrompt by viewModel.authPrompt.collectAsStateWithLifecycle()
    val protectedModal by viewModel.protectedModal.collectAsStateWithLifecycle()
    val preFlashModal by viewModel.preFlashModal.collectAsStateWithLifecycle()
    val testModeEnabled by viewModel.testModeEnabled.collectAsStateWithLifecycle()
    val autoHandshakeArmed by viewModel.autoHandshakeArmed.collectAsStateWithLifecycle()
    val armedAttachCycle by viewModel.armedAttachCycle.collectAsStateWithLifecycle()
    val pastedLogInput by viewModel.pastedLogInput.collectAsStateWithLifecycle()
    val parsedLogResult by viewModel.parsedLogResult.collectAsStateWithLifecycle()

    val stepper = remember(snapshot, telemetry, opState, attemptSummary) {
        ConnectionStepperMapper.compute(snapshot, telemetry, opState, attemptSummary)
    }
    val daProtocolLabel = daInspection?.format?.label ?: "—"
    val storageLabel = scatterState.result?.identity?.storage?.takeIf { it != "Unknown" } ?: "—"

    // Keep screen awake strictly while an active USB download/flash coroutine is running.
    val view = LocalView.current
    val keepAwake = opState is OperationState.Running || autoHandshakeArmed
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose {
            view.keepScreenOn = false
        }
    }

    val rootBackgroundModifier = if (useDynamicColor) {
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    } else {
        Modifier
            .fillMaxSize()
            .background(MtkAppBackgroundBrush)
    }

    Box(modifier = rootBackgroundModifier) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = sem.bottomBarBg.copy(alpha = 0.92f)
                    ),
                    title = {
                        Text(
                            text = stringResource(selectedTab.titleRes),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(end = 2.dp)
                        ) {
                            ModeBadge(mode = snapshot.mode, isConnected = snapshot.isConnected)
                            when (selectedTab) {
                                AppNavTab.DA_FILES -> {
                                    IconButton(
                                        onClick = { showDaInfoDialog = true },
                                        modifier = Modifier.testTag("open_da_info_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = "DA and Signing Information",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                AppNavTab.LOGS -> {
                                    IconButton(
                                        onClick = { autoScrollLogs = !autoScrollLogs },
                                        modifier = Modifier.testTag("toggle_log_autoscroll_button")
                                    ) {
                                        Icon(
                                            imageVector = if (autoScrollLogs) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (autoScrollLogs) "Pause log auto-scroll" else "Resume log auto-scroll",
                                            tint = if (autoScrollLogs) MaterialTheme.colorScheme.onSurface else sem.blue,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = viewModel::clearLogs,
                                        modifier = Modifier.testTag("clear_logs_topbar_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteSweep,
                                            contentDescription = "Clear live logs",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                else -> {
                                    IconButton(
                                        onClick = { showSettingsSheet = true },
                                        modifier = Modifier.testTag("open_settings_sheet_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Settings,
                                            contentDescription = "Open Settings & Offline Log Parser",
                                            tint = if (testModeEnabled) MaterialTheme.colorScheme.tertiary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                )
            },
            bottomBar = {
                Column {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = sem.bottomBarDivider
                    )
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = sem.bottomBarBg,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEach { tab ->
                            val active = selectedTab == tab
                            val labelText = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = active,
                                onClick = { selectedTab = tab },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = sem.blue,
                                    selectedTextColor = sem.blue,
                                    indicatorColor = sem.blueContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                icon = {
                                    Icon(
                                        imageVector = if (active) tab.activeIcon else tab.inactiveIcon,
                                        contentDescription = labelText
                                    )
                                },
                                label = {
                                    Text(
                                        text = labelText,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                    when (tab) {
                        AppNavTab.MONITOR -> MonitorScreen(
                            snapshot = snapshot,
                            telemetry = telemetry,
                            stepper = stepper,
                            daProtocolLabel = daProtocolLabel,
                            storageLabel = storageLabel,
                            operationState = opState,
                            attemptSummary = attemptSummary,
                            frozenTransferNote = lastTransferDetail,
                            testModeEnabled = testModeEnabled,
                            parsedLogResult = parsedLogResult,
                            autoHandshakeArmed = autoHandshakeArmed,
                            armedAttachCycle = armedAttachCycle,
                            onConnectHandshake = viewModel::connectAndHandshake,
                            onProbePreloader = viewModel::probePreloaderToFastboot,
                            onCancel = { viewModel.cancelActiveOperation(reason = "Cancelled from Monitor") },
                            onDisconnect = viewModel::disconnectUsb,
                            onRescan = viewModel::rescanUsb,
                            onDismissStatus = viewModel::dismissOperationError
                        )
                        AppNavTab.DA_FILES -> DaPayloadScreen(
                            daInspection = daInspection,
                            daParams = daParams,
                            targetConfig = telemetry.targetConfig,
                            authFile = authFile,
                            certFile = certFile,
                            preloaderFile = preloaderFile,
                            bromPayloadFile = bromPayloadFile,
                            bromPayloadAddrHex = bromPayloadAddrHex,
                            xflashMap = xflashMap,
                            operationState = opState,
                            onPickDa = { viewModel.openFileBrowser(FileBrowserTarget.DA_BIN) },
                            onPickAuth = { viewModel.openFileBrowser(FileBrowserTarget.AUTH_FILE) },
                            onPickCert = onPickCert,
                            onPickPreloader = onPickPreloader,
                            onPickPayload = onPickPayload,
                            onClearDa = viewModel::clearDaFile,
                            onClearAuth = viewModel::clearAuthFile,
                            onClearPreloader = viewModel::clearPreloaderFile,
                            onSelectDaEntry = viewModel::selectDaEntry,
                            onUpdateDaParams = viewModel::updateDaParams,
                            onUpdatePayloadAddr = viewModel::updateBromPayloadAddr,
                            onSendDa = { viewModel.requestDaAction(DaActionType.SEND_DA) },
                            onJumpDa = { viewModel.requestDaAction(DaActionType.JUMP_DA) },
                            onSendAuth = { viewModel.requestDaAction(DaActionType.SEND_AUTH) },
                            onSendCert = { viewModel.requestDaAction(DaActionType.SEND_CERT) },
                            onUploadPayload = viewModel::executeUploadBromPayload,
                            onImportXFlashJson = viewModel::importXFlashJson,
                            onExportXFlashJson = viewModel::exportXFlashJson,
                            onResetXFlashMap = viewModel::resetXFlashMap,
                            onCancel = { viewModel.cancelActiveOperation(reason = "Cancelled from DA tab") },
                            onDismissStatus = viewModel::dismissOperationError
                        )
                        AppNavTab.FLASH -> FlashHubScreen(
                            fastbootState = fastbootState,
                            scatterState = scatterState,
                            bootControlState = bootControlState,
                            deviceMode = snapshot.mode,
                            isConnected = snapshot.isConnected,
                            operationState = opState,
                            frozenTransferNote = lastTransferDetail,
                            onPickImage = { viewModel.openFileBrowser(FileBrowserTarget.FLASH_IMAGE) },
                            onPickScatterFolder = onPickScatterFolder,
                            onPickScatterFile = { viewModel.openFileBrowser(FileBrowserTarget.SCATTER_FILE) },
                            onSelectBasePartition = viewModel::setBasePartition,
                            onSelectSlot = viewModel::setSlotSuffix,
                            onCustomPartitionChange = viewModel::setCustomPartition,
                            onDataSafeModeChange = viewModel::setDataSafeMode,
                            onVbmetaToggle = viewModel::setVbmetaDisableVerityNote,
                            onBootImage = { viewModel.requestBootImage() },
                            onFlashSingle = viewModel::requestFlashSelectedPartition,
                            onErasePartition = viewModel::requestErasePartition,
                            onReadGetvarAll = viewModel::readFastbootVars,
                            onRebootCommand = viewModel::rebootFastboot,
                            onToggleAdvanced = viewModel::setAdvancedUnlocked,
                            onScatterModeChange = viewModel::setScatterMode,
                            onFirmwareUpgradeToggle = viewModel::setFirmwareUpgradeUnlocked,
                            onScatterFilterChange = viewModel::setScatterFilter,
                            onScatterSearchChange = viewModel::setScatterSearch,
                            onScatterTogglePartition = viewModel::toggleScatterPartition,
                            onScatterSelectRecommended = viewModel::selectRecommendedScatter,
                            onScatterClearSelection = viewModel::clearScatterSelection,
                            onScatterReviewFlash = viewModel::requestScatterReview,
                            onScatterDismissReview = viewModel::dismissScatterReview,
                            onScatterConfirmFlash = viewModel::confirmScatterReviewAndFlash,
                            onRefreshBootControl = viewModel::refreshBootControl,
                            onSetSlotActive = viewModel::setSlotActive,
                            onCancelOp = { viewModel.cancelActiveOperation(reason = "Cancelled from Flash tab") },
                            onDismissStatus = viewModel::dismissOperationError
                        )
                        AppNavTab.TERMINAL -> TerminalScreen(
                            snapshot = snapshot,
                            fastbootVars = fastbootState.vars,
                            lines = terminalLines,
                            history = terminalHistory,
                            attachedFiles = attachedTerminalFiles,
                            cwd = terminalCwd,
                            operationState = opState,
                            insertedToken = insertedTerminalToken,
                            onConsumeInsertedToken = { insertedTerminalToken = null },
                            onExecuteCommand = viewModel::executeTerminalCommand,
                            onClearTerminal = viewModel::clearTerminal,
                            onOpenFileBrowser = { viewModel.openFileBrowser(FileBrowserTarget.TERMINAL) },
                            onRemoveAttachedFile = viewModel::removeTerminalFile,
                            onCancelRunning = { viewModel.cancelActiveOperation(reason = "Cancelled from Terminal") },
                            onRescanUsb = viewModel::rescanUsb,
                            onRebootCommand = viewModel::rebootFastboot
                        )
                        AppNavTab.LOGS -> LogsScreen(
                            entries = logs,
                            attemptEntries = attemptLogs,
                            attemptSummary = attemptSummary,
                            attemptHistory = attemptHistory,
                            frozenTransferNote = lastTransferDetail,
                            testModeEnabled = testModeEnabled,
                            autoScrollEnabled = autoScrollLogs,
                            exportTextProvider = viewModel::exportFullLogText,
                            exportAttemptReportProvider = viewModel::exportAttemptReportText,
                            onExportLogs = onExportLogs,
                            onClearLogs = viewModel::clearLogs
                        )
                    }
                }
            }
        }
    }

    if (showDaInfoDialog) {
        AlertDialog(
            onDismissRequest = { showDaInfoDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    text = "External DA & Signing Info",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            },
            text = {
                Text(
                    text = "MtkRescue never bundles or fabricates proprietary Download Agents, exploit payloads, or signing keys.\n\n" +
                        "Select your own real DA binary (.bin) via Android's document picker. If target_config reports DAA (0x04) or SLA (0x02), " +
                        "Preloader/BROM will reject unsigned DAs unless a vendor-signed DA or matching .auth / certificate file is provided.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showDaInfoDialog = false },
                    modifier = Modifier.testTag("dismiss_da_info_button")
                ) {
                    Text("Got it")
                }
            }
        )
    }

    DaActionAuthDialog(
        modal = pendingDaAction,
        onConfirm = viewModel::confirmPendingDaAction,
        onCancel = viewModel::cancelPendingDaAction
    )

    AuthRequiredDialog(
        state = authPrompt,
        onPickAuthFile = onPickAuth,
        onCancel = viewModel::dismissAuthPrompt
    )

    ProtectedPartitionDialog(
        modal = protectedModal,
        onConfirm = viewModel::confirmProtectedModal,
        onDismiss = viewModel::dismissProtectedModal
    )

    PreFlashConfirmDialog(
        modal = preFlashModal,
        onConfirm = viewModel::confirmPreFlashModal,
        onDismiss = viewModel::dismissPreFlashModal
    )

    SettingsBottomSheet(
        visible = showSettingsSheet,
        useDynamicColor = useDynamicColor,
        testModeEnabled = testModeEnabled,
        pastedLogInput = pastedLogInput,
        parsedLogResult = parsedLogResult,
        onToggleDynamicColor = onToggleDynamicColor,
        onToggleTestMode = viewModel::setTestModeEnabled,
        onPastedLogChange = viewModel::updatePastedLogInput,
        onLoadSampleLog = viewModel::loadSampleLogFormat,
        onParseLog = viewModel::parsePastedLog,
        onDismiss = { showSettingsSheet = false }
    )

    val browserFilter = when (fileBrowserTarget) {
        FileBrowserTarget.DA_BIN -> FileFilterKind.BIN
        FileBrowserTarget.AUTH_FILE -> FileFilterKind.AUTH
        FileBrowserTarget.SCATTER_FILE -> FileFilterKind.SCATTER
        FileBrowserTarget.FLASH_IMAGE, FileBrowserTarget.TERMINAL -> FileFilterKind.IMG
        FileBrowserTarget.NONE -> FileFilterKind.ALL
    }
    val browserTitle = when (fileBrowserTarget) {
        FileBrowserTarget.TERMINAL -> "Attach File to Terminal"
        FileBrowserTarget.FLASH_IMAGE -> "Select Partition Image (.img)"
        FileBrowserTarget.DA_BIN -> "Select Download Agent (.bin)"
        FileBrowserTarget.AUTH_FILE -> "Select Auth / Cert File"
        FileBrowserTarget.SCATTER_FILE -> "Select Scatter File"
        FileBrowserTarget.NONE -> "Select File"
    }
    InAppFileBrowserSheet(
        visible = fileBrowserTarget != FileBrowserTarget.NONE,
        title = browserTitle,
        hasAllFilesAccess = hasAllFilesAccess,
        initialFilter = browserFilter,
        maxDownloadSizeBytes = fastbootState.maxDownloadSizeBytes,
        recentFiles = recentFiles,
        onRequestAllFilesAccess = onRequestAllFilesAccess,
        onFallbackSafPicker = {
            val target = fileBrowserTarget
            viewModel.closeFileBrowser()
            when (target) {
                FileBrowserTarget.TERMINAL -> onPickTerminalSaf { tok -> insertedTerminalToken = tok }
                FileBrowserTarget.FLASH_IMAGE -> onPickImage()
                FileBrowserTarget.DA_BIN -> onPickDa()
                FileBrowserTarget.AUTH_FILE -> onPickAuth()
                FileBrowserTarget.SCATTER_FILE -> onPickScatterFile()
                FileBrowserTarget.NONE -> Unit
            }
        },
        onFileSelected = { uri, name, path, sizeBytes, magicBadge, mismatchWarning ->
            val entry = BrowserFileEntry(
                path = path,
                name = name,
                parentFolder = java.io.File(path).parentFile?.name.orEmpty(),
                isDirectory = false,
                sizeBytes = sizeBytes,
                lastModifiedMs = System.currentTimeMillis(),
                magic = com.example.core.storage.MagicDetection(
                    kind = com.example.core.storage.FileMagicKind.UNKNOWN,
                    badge = magicBadge
                ),
                mismatchWarning = mismatchWarning,
                uriString = uri.toString()
            )
            val tok = viewModel.onBrowserFilePicked(entry)
            if (tok != null) {
                insertedTerminalToken = tok
            }
        },
        onDismiss = viewModel::closeFileBrowser
    )

    vbmetaPatchModal?.let { modal ->
        AlertDialog(
            onDismissRequest = viewModel::dismissVbmetaPatch,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text("Confirm vbmeta Temp Patch", style = MaterialTheme.typography.titleMedium)
            },
            text = {
                val flags = buildList {
                    if (modal.disableVerity) add("--disable-verity (0x01)")
                    if (modal.disableVerification) add("--disable-verification (0x02)")
                }.joinToString("\n• ")
                Text(
                    text = "Target: ${modal.partition}\nSource: ${modal.fileName}\n\n" +
                        "Flags to set on byte 0x7B:\n• $flags\n\n" +
                        "MtkRescue will patch a temporary cache copy only. Your original file on storage will NOT be modified.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmVbmetaPatch,
                    modifier = Modifier.testTag("confirm_vbmeta_patch_button")
                ) {
                    Text("Patch Copy & Flash", color = sem.warning, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissVbmetaPatch) {
                    Text("Cancel")
                }
            }
        )
    }

    dangerLockModal?.let { modal ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDangerLock,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    text = "DANGER: Bootloader Relock",
                    style = MaterialTheme.typography.titleMedium,
                    color = sem.danger,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = modal.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmDangerLock,
                    modifier = Modifier.testTag("confirm_flashing_lock_button")
                ) {
                    Text("Send '${modal.command}'", color = sem.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDangerLock) {
                    Text("Cancel")
                }
            }
        )
    }
}
