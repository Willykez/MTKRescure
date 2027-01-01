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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.diagnostics.CrashGuard
import com.example.core.model.OperationState
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import com.example.core.settings.ThemeMode
import com.example.core.settings.AppAppearanceState
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.core.storage.BrowserFileEntry
import com.example.core.storage.FileFilterKind
import com.example.core.storage.StorageManagerHelper
import com.example.ui.components.AuthRequiredDialog
import com.example.ui.components.DaActionAuthDialog
import com.example.ui.components.DaAuthSheetProps
import com.example.core.adb.AdbSessionState
import com.example.ui.components.FloatingTabBar
import com.example.ui.components.FloatingTabItem
import com.example.ui.components.InAppFileBrowserSheet
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.LocalLiquidChromeBackdrop
import com.example.ui.components.LocalLiquidGlassBackdrop
import com.example.ui.components.DeviceListSheet
import com.example.ui.components.ModeBadge
import com.example.ui.components.PreFlashConfirmDialog
import com.example.ui.components.ProtectedPartitionDialog
import com.example.ui.components.RebootMenuSheet
import com.example.ui.components.SafetyRescueSheet
import com.example.ui.components.TextPreviewSheet
import com.example.ui.components.SlaChallengeDialog
import com.example.ui.components.liquidGlassBackdropSource
import com.example.ui.components.rememberLiquidGlassBackdrop
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.FlashHubScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.screens.TargetFilesSheet
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkRescueTheme
import com.example.ui.theme.MtkThemeBackdrop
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
    DEVICE(R.string.nav_device, R.string.title_device, Icons.Rounded.Monitor, Icons.Outlined.Monitor, "tab_device"),
    FLASH(R.string.nav_flash, R.string.title_flash, Icons.Rounded.Bolt, Icons.Outlined.Bolt, "tab_flash"),
    CONSOLE(R.string.nav_console, R.string.title_console, Icons.Rounded.Terminal, Icons.Outlined.Terminal, "tab_console")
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

    private val pickGsiLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onGsiImagePicked(it) }
    }

    private val pickRomVbmetaLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onRomVbmetaPicked(it) }
    }

    private val pickRomFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.onRomFolderTreePicked(it) }
    }

    private val pickRomZipLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onRomZipPicked(it) }
    }

    private val pickSideloadZipLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onAdbSideloadUriPicked(it) }
    }

    private val exportDeviceVarsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        uri?.let { viewModel.writeDeviceVarsToUri(it) }
    }

    private val importChipProfilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importChipProfilesFromUri(it) }
    }

    private val exportChipProfilesLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportChipProfilesToUri(it) }
    }

    private var pendingSlaChallengeBytes: ByteArray? = null

    private val exportSlaChallengeLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = pendingSlaChallengeBytes
        pendingSlaChallengeBytes = null
        if (uri != null && bytes != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
        }
    }

    private val pickSignedSlaBinLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.onSignedSlaBinPicked(it) }
    }

    private val importLegacyDaMapLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importLegacyDaMapFromUri(it) }
    }

    private val importMtkErrorsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importMtkErrorCatalogFromUri(it) }
    }

    private val importSlaKeyringLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importSlaKeyringFromUri(it) }
    }

    private val pickPreloaderFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let { viewModel.indexPreloaderFolderFromUri(it) }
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
        CrashGuard.install(applicationContext)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleUsbAttachIntent(intent)
        }
        setContent {
            val appearance by viewModel.appearanceState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val resolvedDark = when (appearance.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.AMOLED_BLACK -> true
            }
            // Dynamically sync system bar icon polarity so status bar clock is never white-on-white in Light mode
            LaunchedEffect(resolvedDark) {
                val barStyle = if (resolvedDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            MtkRescueTheme(appearance = appearance) {
                MtkRescueApp(
                    viewModel = viewModel,
                    appearance = appearance,
                    onPickDa = { pickDaLauncher.launch(arrayOf("*/*")) },
                    onPickAuth = { pickAuthLauncher.launch(arrayOf("*/*")) },
                    onPickCert = { pickCertLauncher.launch(arrayOf("*/*")) },
                    onPickPreloader = { pickPreloaderLauncher.launch(arrayOf("*/*")) },
                    onPickPayload = { pickPayloadLauncher.launch(arrayOf("*/*")) },
                    onPickImage = { pickImageLauncher.launch(arrayOf("*/*")) },
                    onPickScatterFolder = { pickScatterTreeLauncher.launch(null) },
                    onPickScatterFile = { pickScatterLauncher.launch(arrayOf("text/*", "application/xml", "*/*")) },
                    onPickGsiSaf = { pickGsiLauncher.launch(arrayOf("*/*")) },
                    onPickRomVbmetaSaf = { pickRomVbmetaLauncher.launch(arrayOf("*/*")) },
                    onPickRomFolderSaf = { pickRomFolderLauncher.launch(null) },
                    onPickRomZipSaf = { pickRomZipLauncher.launch(arrayOf("application/zip", "*/*")) },
                    onPickSideloadZipSaf = { pickSideloadZipLauncher.launch(arrayOf("application/zip", "*/*")) },
                    onExportDeviceVars = { exportDeviceVarsLauncher.launch("mtk_device_vars.txt") },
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
                    onExportLogs = { exportLogsLauncher.launch("mtk_rescue_log.txt") },
                    onImportChipProfiles = {
                        importChipProfilesLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onExportChipProfiles = { exportChipProfilesLauncher.launch("chip_profiles.json") },
                    onExportSlaChallenge = { ctx ->
                        pendingSlaChallengeBytes = ctx.challengeBytes
                        exportSlaChallengeLauncher.launch("sla_challenge_${ctx.hwCodeHex.ifBlank { "mtk" }}.bin")
                    },
                    onPickSignedSlaBin = { pickSignedSlaBinLauncher.launch(arrayOf("*/*")) },
                    onImportLegacyDaMap = { importLegacyDaMapLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onImportErrorCatalog = { importMtkErrorsLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onImportSlaKeyring = { importSlaKeyringLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onPickPreloaderFolder = { pickPreloaderFolderLauncher.launch(null) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MtkRescueApp(
    viewModel: MtkRescueViewModel,
    appearance: AppAppearanceState,
    onPickDa: () -> Unit,
    onPickAuth: () -> Unit,
    onPickCert: () -> Unit,
    onPickPreloader: () -> Unit,
    onPickPayload: () -> Unit,
    onPickImage: () -> Unit,
    onPickScatterFolder: () -> Unit,
    onPickScatterFile: () -> Unit,
    onPickGsiSaf: () -> Unit,
    onPickRomVbmetaSaf: () -> Unit,
    onPickRomFolderSaf: () -> Unit,
    onPickRomZipSaf: () -> Unit,
    onPickSideloadZipSaf: () -> Unit,
    onExportDeviceVars: () -> Unit,
    onPickTerminalSaf: ((String?) -> Unit) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onExportLogs: () -> Unit,
    onImportChipProfiles: () -> Unit,
    onExportChipProfiles: () -> Unit,
    onExportSlaChallenge: (com.example.core.mtk.SlaChallengeContext) -> Unit,
    onPickSignedSlaBin: () -> Unit,
    onImportLegacyDaMap: () -> Unit = {},
    onImportErrorCatalog: () -> Unit = {},
    onImportSlaKeyring: () -> Unit = {},
    onPickPreloaderFolder: () -> Unit = {}
) {
    val sem = LocalTelemetryColors.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tabs = AppNavTab.entries
    var selectedTab by rememberSaveable { mutableStateOf(AppNavTab.DEVICE) }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }
    var showSetupScreen by rememberSaveable { mutableStateOf(false) }
    var showDeviceListSheet by remember { mutableStateOf(false) }
    var showRebootSheet by remember { mutableStateOf(false) }
    var autoScrollLogs by rememberSaveable { mutableStateOf(true) }
    var insertedTerminalToken by remember { mutableStateOf<String?>(null) }
    var floatingNavHeightDp by remember { mutableStateOf(88.dp) }

    val snapshot by viewModel.usbSnapshot.collectAsStateWithLifecycle()
    val allUsbDevices by viewModel.allUsbDevices.collectAsStateWithLifecycle()
    val quickSnippets by viewModel.quickSnippets.collectAsStateWithLifecycle()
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
    val xmlV6Schema by viewModel.xmlV6Schema.collectAsStateWithLifecycle()
    val activeDaProtocol by viewModel.activeDaProtocol.collectAsStateWithLifecycle()
    val daStorageInfo by viewModel.daStorageInfo.collectAsStateWithLifecycle()
    val authInspection by viewModel.authInspection.collectAsStateWithLifecycle()
    val certInspection by viewModel.certInspection.collectAsStateWithLifecycle()
    val authHistory by viewModel.authHistory.collectAsStateWithLifecycle()
    val slaChallengePrompt by viewModel.slaChallengePrompt.collectAsStateWithLifecycle()
    val slaChallengeError by viewModel.slaChallengeError.collectAsStateWithLifecycle()
    val fastbootState by viewModel.fastbootState.collectAsStateWithLifecycle()
    val scatterState by viewModel.scatterState.collectAsStateWithLifecycle()
    val bootControlState by viewModel.bootControlState.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val terminalHistory by viewModel.terminalHistory.collectAsStateWithLifecycle()
    val attachedTerminalFiles by viewModel.attachedTerminalFiles.collectAsStateWithLifecycle()
    val terminalCwd by viewModel.terminalCwd.collectAsStateWithLifecycle()
    val adbState by viewModel.adbState.collectAsStateWithLifecycle()
    val adbKeyFingerprint by viewModel.adbKeyFingerprint.collectAsStateWithLifecycle()
    val chipProfilesCustomCount by viewModel.chipProfilesCustomCount.collectAsStateWithLifecycle()
    val legacyDaMap by viewModel.legacyDaMap.collectAsStateWithLifecycle()
    val errorCatalogUserCount by viewModel.errorCatalogUserCount.collectAsStateWithLifecycle()
    val slaKeyringCount by viewModel.slaKeyringCount.collectAsStateWithLifecycle()
    val preloaderIndexCount by viewModel.preloaderIndexCount.collectAsStateWithLifecycle()
    val partitionTableReport by viewModel.partitionTableReport.collectAsStateWithLifecycle()
    val targetFilesVisible by viewModel.targetFilesVisible.collectAsStateWithLifecycle()
    val targetFilesPath by viewModel.targetFilesPath.collectAsStateWithLifecycle()
    val targetFilesEntries by viewModel.targetFilesEntries.collectAsStateWithLifecycle()
    val targetFilesLoading by viewModel.targetFilesLoading.collectAsStateWithLifecycle()
    val targetFilesStatus by viewModel.targetFilesStatus.collectAsStateWithLifecycle()
    val targetFilesProgress by viewModel.targetFilesProgress.collectAsStateWithLifecycle()
    val adbSideloadFile by viewModel.adbSideloadFile.collectAsStateWithLifecycle()
    val adbDeviceInfo by viewModel.adbDeviceInfo.collectAsStateWithLifecycle()
    val adbSideloadStatus by viewModel.adbSideloadStatus.collectAsStateWithLifecycle()
    val adbPreviewSource by viewModel.adbPreviewSource.collectAsStateWithLifecycle()
    val safetyRescueVisible by viewModel.safetyRescueVisible.collectAsStateWithLifecycle()
    val rootStockImage by viewModel.rootStockImage.collectAsStateWithLifecycle()
    val rootPatchedImage by viewModel.rootPatchedImage.collectAsStateWithLifecycle()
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
    val romGsiState by viewModel.romGsiState.collectAsStateWithLifecycle()
    val autoHandshakeArmed by viewModel.autoHandshakeArmed.collectAsStateWithLifecycle()
    val armedAttachCycle by viewModel.armedAttachCycle.collectAsStateWithLifecycle()
    val unreadCrashReport by viewModel.unreadCrashReport.collectAsStateWithLifecycle()

    val stepper = remember(snapshot, telemetry, opState, attemptSummary) {
        ConnectionStepperMapper.compute(snapshot, telemetry, opState, attemptSummary)
    }
    val daProtocolLabel = daInspection?.recommendedProtocol?.label ?: activeDaProtocol.label
    val storageLabel = daStorageInfo?.storageType?.takeIf { it != "Unknown" && it.isNotBlank() }
        ?: scatterState.result?.identity?.storage?.takeIf { it != "Unknown" }
        ?: "—"

    // Keep screen awake strictly while an active USB download/flash coroutine is running.
    val view = LocalView.current
    val keepAwake = opState is OperationState.Running || autoHandshakeArmed
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose {
            view.keepScreenOn = false
        }
    }

    // Subtle haptics on USB attach and operation error/cancel completion
    LaunchedEffect(snapshot.mode) {
        if (appearance.hapticsEnabled && snapshot.mode != com.example.core.model.DeviceMode.DISCONNECTED) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LaunchedEffect(opState) {
        if (appearance.hapticsEnabled && (opState is OperationState.Failed || opState is OperationState.Success)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val isIosGlass = appearance.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val allowMotion = appearance.motionLevel == MotionLevel.FULL
    val bottomBarClearance = floatingNavHeightDp

    if (!appearance.hasCompletedSetup || showSetupScreen) {
        SetupScreen(
            onRequestAllFilesAccess = onRequestAllFilesAccess,
            onContinue = {
                viewModel.setHasCompletedSetup(true)
                showSetupScreen = false
            },
            isReopenedFromSettings = appearance.hasCompletedSetup && showSetupScreen
        )
        return
    }

    MtkRescueTheme(
        appearance = appearance,
        extraBottomPadding = bottomBarClearance
    ) {
        val wallpaperBackdrop = rememberLiquidGlassBackdrop()
        val pageBackdrop = rememberLiquidGlassBackdrop()
        androidx.compose.runtime.CompositionLocalProvider(
            LocalBottomBarClearance provides bottomBarClearance,
            LocalLiquidGlassBackdrop provides wallpaperBackdrop,
            LocalLiquidChromeBackdrop provides pageBackdrop
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Full page recorded into pageBackdrop (aurora + scrolling Scaffold) for FloatingTabBar
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlassBackdropSource(pageBackdrop)
                ) {
                    // Pure aurora recorded into wallpaperBackdrop (zero foreground UI -> zero recursion!)
                    MtkThemeBackdrop(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlassBackdropSource(wallpaperBackdrop)
                    ) {}
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = Color.Transparent,
                        topBar = {
                            TopAppBar(
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = Color.Transparent,
                                    scrolledContainerColor = sem.bottomBarBg.copy(alpha = if (isIosGlass) 0.70f else 0.92f)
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
                                        modifier = Modifier.padding(end = 4.dp)
                                    ) {
                                        ModeBadge(
                                            mode = snapshot.mode,
                                            isConnected = snapshot.isConnected,
                                            deviceCount = allUsbDevices.size,
                                            onClick = {
                                                if (appearance.hapticsEnabled) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                viewModel.rescanUsb()
                                                showDeviceListSheet = true
                                            },
                                            modifier = Modifier.testTag("top_bar_status_pill")
                                        )
                                        IconButton(
                                            onClick = {
                                                if (appearance.hapticsEnabled) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                showSettingsScreen = true
                                            },
                                            modifier = Modifier.testTag("open_settings_sheet_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Settings,
                                                contentDescription = "Open Settings",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            Crossfade(
                                targetState = selectedTab,
                                animationSpec = tween(if (allowMotion) 180 else 0),
                                label = "tab_crossfade"
                            ) { tab ->
                                when (tab) {
                                    AppNavTab.DEVICE -> MonitorScreen(
                                        snapshot = snapshot,
                                        telemetry = telemetry,
                                        stepper = stepper,
                                        daProtocolLabel = daProtocolLabel,
                                        storageLabel = storageLabel,
                                        operationState = opState,
                                        attemptSummary = attemptSummary,
                                        frozenTransferNote = lastTransferDetail,
                                        autoHandshakeArmed = autoHandshakeArmed,
                                        armedAttachCycle = armedAttachCycle,
                                        unreadCrashReport = unreadCrashReport,
                                        onDismissCrashReport = viewModel::dismissCrashReport,
                                        onConnectHandshake = viewModel::connectAndHandshake,
                                        onProbePreloader = viewModel::probePreloaderToFastboot,
                                        onCancel = { viewModel.cancelActiveOperation(reason = "Cancelled from Device") },
                                        onDisconnect = viewModel::disconnectUsb,
                                        onRescan = viewModel::rescanUsb,
                                        onDismissStatus = viewModel::dismissOperationError,
                                        onOpenRescueGuide = viewModel::openSafetyRescue,
                                        onOpenTargetFiles = { viewModel.openTargetFiles() },
                                        fastbootVars = fastbootState.vars,
                                        maxDownloadSizeBytes = fastbootState.maxDownloadSizeBytes,
                                        onReadGetvarAll = viewModel::executeUnifiedReadInfo,
                                        onOpenRebootMenu = { showRebootSheet = true },
                                        adbState = adbState,
                                        adbDeviceInfo = adbDeviceInfo
                                    )
                                    AppNavTab.FLASH -> FlashHubScreen(
                                        fastbootState = fastbootState,
                                        scatterState = scatterState,
                                        bootControlState = bootControlState,
                                        romGsiState = romGsiState,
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
                                        onPickGsiImage = { viewModel.openFileBrowser(FileBrowserTarget.GSI_IMAGE) },
                                        onClearGsiImage = viewModel::clearGsiImage,
                                        onDecompressGsiGzip = viewModel::decompressGsiGzip,
                                        onComputeGsiSha256 = viewModel::computeGsiSha256,
                                        onGsiTargetSlotChange = viewModel::setGsiTargetSlot,
                                        onRunGsiPreflight = viewModel::runGsiPreflight,
                                        onPickRomVbmeta = { viewModel.openFileBrowser(FileBrowserTarget.ROM_VBMETA) },
                                        onClearRomVbmeta = viewModel::clearRomVbmeta,
                                        onToggleAvbVerity = viewModel::setAvbDisableVerity,
                                        onToggleAvbVerification = viewModel::setAvbDisableVerification,
                                        onRebootFastbootd = { viewModel.rebootFastboot("reboot-fastboot") },
                                        onAddOrUpdateLogicalAction = viewModel::addOrUpdateLogicalAction,
                                        onRemoveLogicalAction = viewModel::removeLogicalAction,
                                        onOpenReviewGsiPlan = viewModel::openReviewGsiPlan,
                                        onPickRomFolder = onPickRomFolderSaf,
                                        onToggleRomFolderImage = viewModel::toggleRomFolderImage,
                                        onToggleUnlockRedFolder = viewModel::setUnlockRedFolderImages,
                                        onOpenReviewRomFolderPlan = viewModel::openReviewRomFolderPlan,
                                        onPickRomZip = { viewModel.openFileBrowser(FileBrowserTarget.ROM_ZIP) },
                                        onExportDeviceVars = onExportDeviceVars,
                                        onSetReviewCleanFlash = viewModel::setReviewCleanFlash,
                                        onExecuteReviewPlan = viewModel::executeReviewPlan,
                                        onDismissReviewPlan = viewModel::dismissReviewPlan,
                                        onDismissExecutionCard = viewModel::dismissExecutionCard,
                                        onCancelOp = { viewModel.cancelActiveOperation(reason = "Cancelled from Flash tab") },
                                        onDismissStatus = viewModel::dismissOperationError,
                                        daAuthProps = DaAuthSheetProps(
                                            daInspection = daInspection,
                                            daParams = daParams,
                                            targetConfig = telemetry.targetConfig,
                                            authFile = authFile,
                                            certFile = certFile,
                                            preloaderFile = preloaderFile,
                                            bromPayloadFile = bromPayloadFile,
                                            bromPayloadAddrHex = bromPayloadAddrHex,
                                            xflashMap = xflashMap,
                                            xmlV6Schema = xmlV6Schema,
                                            activeDaProtocol = activeDaProtocol,
                                            daStorageInfo = daStorageInfo,
                                            authInspection = authInspection,
                                            certInspection = certInspection,
                                            authHistory = authHistory,
                                            slaKeyringCount = slaKeyringCount,
                                            onPickDa = { viewModel.openFileBrowser(FileBrowserTarget.DA_BIN) },
                                            onPickAuth = { viewModel.openFileBrowser(FileBrowserTarget.AUTH_FILE) },
                                            onPickCert = onPickCert,
                                            onPickPreloader = onPickPreloader,
                                            onPickPayload = onPickPayload,
                                            onClearDa = viewModel::clearDaFile,
                                            onClearAuth = viewModel::clearAuthFile,
                                            onClearCert = viewModel::clearCertFile,
                                            onClearPreloader = viewModel::clearPreloaderFile,
                                            onSelectDaEntry = viewModel::selectDaEntry,
                                            onUpdateDaParams = viewModel::updateDaParams,
                                            onUpdatePayloadAddr = viewModel::updateBromPayloadAddr,
                                            onSendDa = { viewModel.requestDaAction(DaActionType.SEND_DA) },
                                            onJumpDa = { viewModel.requestDaAction(DaActionType.JUMP_DA) },
                                            onQueryDaInfo = viewModel::queryActiveDaInfo,
                                            onSendAuth = { viewModel.requestDaAction(DaActionType.SEND_AUTH) },
                                            onSendCert = { viewModel.requestDaAction(DaActionType.SEND_CERT) },
                                            onSendEmiViaDa = viewModel::sendOptionalEmiViaDa,
                                            onUploadPayload = viewModel::executeUploadBromPayload,
                                            onImportXFlashJson = viewModel::importXFlashJson,
                                            onExportXFlashJson = viewModel::exportXFlashJson,
                                            onResetXFlashMap = viewModel::resetXFlashMap,
                                            onImportXmlV6Json = viewModel::importXmlV6Schema,
                                            onExportXmlV6Json = viewModel::exportXmlV6Schema,
                                            onResetXmlV6Schema = viewModel::resetXmlV6Schema,
                                            onClearAuthHistory = viewModel::clearAuthHistory,
                                            onImportSlaKeyring = onImportSlaKeyring,
                                            onClearSlaKeyring = viewModel::clearSlaKeyring
                                        ),
                                        onOpenSideloadShortcut = { viewModel.openTargetFiles() },
                                        rootStockImage = rootStockImage,
                                        rootPatchedImage = rootPatchedImage,
                                        onPickRootStockImage = { viewModel.openFileBrowser(FileBrowserTarget.ROOT_STOCK_IMAGE) },
                                        onPickRootPatchedImage = { viewModel.openFileBrowser(FileBrowserTarget.ROOT_PATCHED_IMAGE) },
                                        onPushRootStockToAdb = { f -> viewModel.pushFileToRemote(f, "/sdcard/Download") },
                                        onBootRootPatchedTemp = viewModel::bootRootPatchedTemp,
                                        onFlashRootPatchedToActiveSlot = viewModel::flashRootPatchedToActiveSlot,
                                        onOpenRebootMenu = { showRebootSheet = true },
                                        adbState = adbState,
                                        sideloadPackageName = adbSideloadFile?.name,
                                        sideloadPackageSize = adbSideloadFile?.size ?: 0L,
                                        sideloadStatus = adbSideloadStatus,
                                        onPickSideloadZip = onPickSideloadZipSaf,
                                        onClearSideloadZip = viewModel::clearAdbSideloadFile,
                                        onStartSideload = { viewModel.startAdbSideload() },
                                        onRebootToRecovery = viewModel::rebootToRecoveryForSideload
                                    )
                                    AppNavTab.CONSOLE -> ConsoleScreen(
                                        snapshot = snapshot,
                                        fastbootVars = fastbootState.vars,
                                        terminalLines = terminalLines,
                                        terminalHistory = terminalHistory,
                                        attachedFiles = attachedTerminalFiles,
                                        cwd = terminalCwd,
                                        operationState = opState,
                                        insertedToken = insertedTerminalToken,
                                        onConsumeInsertedToken = { insertedTerminalToken = null },
                                        onExecuteCommand = viewModel::executeTerminalCommand,
                                        onClearTerminal = viewModel::clearTerminal,
                                        onOpenFileBrowser = { viewModel.openFileBrowser(FileBrowserTarget.TERMINAL) },
                                        onRemoveAttachedFile = viewModel::removeTerminalFile,
                                        onCancelRunning = { viewModel.cancelActiveOperation(reason = "Cancelled from Console") },
                                        onRescanUsb = viewModel::rescanUsb,
                                        onRebootCommand = viewModel::rebootFastboot,
                                        adbAwaitingAuthMessage = (adbState as? AdbSessionState.AwaitingAuth)?.message,
                                        logEntries = logs,
                                        attemptEntries = attemptLogs,
                                        attemptSummary = attemptSummary,
                                        attemptHistory = attemptHistory,
                                        frozenTransferNote = lastTransferDetail,
                                        autoScrollEnabled = autoScrollLogs,
                                        onToggleAutoScroll = { autoScrollLogs = !autoScrollLogs },
                                        exportTextProvider = viewModel::exportFullLogText,
                                        exportAttemptReportProvider = viewModel::exportAttemptReportText,
                                        unreadCrashReport = unreadCrashReport,
                                        onDismissCrashReport = viewModel::dismissCrashReport,
                                        onExportLogs = onExportLogs,
                                        onClearLogs = viewModel::clearLogs,
                                        quickSnippets = quickSnippets,
                                        onSaveSnippet = viewModel::saveQuickSnippet,
                                        onDeleteSnippet = viewModel::deleteQuickSnippet
                                    )
                                }
                            }
                        }
                    }
                }

                    // Always-on optical Floating Pill Navigation Bar (3 unified tabs: Device | Flash | Console)
                    val floatingItems = tabs.map { tab ->
                        FloatingTabItem(
                            id = tab.name,
                            label = stringResource(tab.labelRes),
                            activeIcon = tab.activeIcon,
                            inactiveIcon = tab.inactiveIcon,
                            testTag = tab.tag
                        )
                    }
                    FloatingTabBar(
                        items = floatingItems,
                        selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
                        onSelectIndex = { idx ->
                            val next = tabs.getOrNull(idx) ?: return@FloatingTabBar
                            selectedTab = next
                        },
                        onClearanceMeasured = { measured ->
                            if (floatingNavHeightDp != measured) {
                                floatingNavHeightDp = measured
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
            }
        }
    }

    AnimatedVisibility(
        visible = showSettingsScreen,
        enter = if (allowMotion) fadeIn(tween(180)) + slideInVertically { it / 12 } else fadeIn(tween(0)),
        exit = if (allowMotion) fadeOut(tween(150)) + slideOutVertically { it / 12 } else fadeOut(tween(0))
    ) {
        SettingsScreen(
            appearance = appearance,
            hasAllFilesAccess = hasAllFilesAccess,
            recentFilesCount = recentFiles.size,
            onThemeModeChange = viewModel::setThemeMode,
            onDynamicColorChange = viewModel::setDynamicColor,
            onAccentPresetChange = viewModel::setAccentPreset,
            onVisualSkinChange = viewModel::setVisualSkin,
            onLogFontScaleChange = viewModel::setLogFontScaleSp,
            onMotionLevelChange = viewModel::setMotionLevel,
            onHapticsEnabledChange = viewModel::setHapticsEnabled,
            onHandshakeTimeoutChange = viewModel::setHandshakeTimeout,
            onRequestAllFilesAccess = onRequestAllFilesAccess,
            onClearRecentFiles = viewModel::clearRecentFiles,
            onResetAppearanceDefaults = viewModel::resetAppearanceDefaults,
            adbKeyFingerprint = adbKeyFingerprint,
            onResetAdbKey = viewModel::resetAdbKey,
            chipProfilesBuiltInCount = com.example.core.mtk.ChipProfileRegistry.builtInCount(),
            chipProfilesCustomCount = chipProfilesCustomCount,
            onImportChipProfiles = onImportChipProfiles,
            onExportChipProfiles = onExportChipProfiles,
            onClearCustomChipProfiles = viewModel::clearCustomChipProfiles,
            legacyDaStatus = if (legacyDaMap.isReady()) "Ready (${legacyDaMap.label})" else "UNSET (${legacyDaMap.missingCommands().size} missing)",
            legacyDaConfigured = legacyDaMap.isReady() || legacyDaMap.missingCommands().size < 8,
            errorCatalogCount = errorCatalogUserCount,
            errorCatalogBuiltIn = com.example.core.mtk.MtkErrorCatalog.BUILT_IN_ENTRIES.size,
            slaKeyringCount = slaKeyringCount,
            preloaderIndexCount = preloaderIndexCount,
            onImportLegacyDaMap = onImportLegacyDaMap,
            onClearLegacyDaMap = viewModel::clearLegacyDaMap,
            onImportErrorCatalog = onImportErrorCatalog,
            onClearErrorCatalog = viewModel::clearMtkErrorCatalog,
            onImportSlaKeyring = onImportSlaKeyring,
            onClearSlaKeyring = viewModel::clearSlaKeyring,
            onPickPreloaderFolder = onPickPreloaderFolder,
            onClearPreloaderIndex = viewModel::clearPreloaderIndex,
            onOpenSetup = {
                showSettingsScreen = false
                showSetupScreen = true
            },
            onClose = { showSettingsScreen = false }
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



    val browserFilter = when (fileBrowserTarget) {
        FileBrowserTarget.DA_BIN -> FileFilterKind.BIN
        FileBrowserTarget.AUTH_FILE -> FileFilterKind.AUTH
        FileBrowserTarget.SCATTER_FILE -> FileFilterKind.SCATTER
        FileBrowserTarget.FLASH_IMAGE,
        FileBrowserTarget.TERMINAL,
        FileBrowserTarget.GSI_IMAGE,
        FileBrowserTarget.ROM_VBMETA,
        FileBrowserTarget.ROOT_STOCK_IMAGE,
        FileBrowserTarget.ROOT_PATCHED_IMAGE -> FileFilterKind.IMG
        FileBrowserTarget.ROM_ZIP,
        FileBrowserTarget.ADB_PUSH_FILE,
        FileBrowserTarget.ADB_SIDELOAD_ZIP,
        FileBrowserTarget.NONE -> FileFilterKind.ALL
    }
    val browserTitle = when (fileBrowserTarget) {
        FileBrowserTarget.TERMINAL -> "Attach File to Terminal"
        FileBrowserTarget.FLASH_IMAGE -> "Select Partition Image (.img)"
        FileBrowserTarget.DA_BIN -> "Select Download Agent (.bin)"
        FileBrowserTarget.AUTH_FILE -> "Select Auth / Cert File"
        FileBrowserTarget.SCATTER_FILE -> "Select Scatter File"
        FileBrowserTarget.GSI_IMAGE -> "Select GSI Image (.img / .img.gz)"
        FileBrowserTarget.ROM_VBMETA -> "Select vbmeta.img"
        FileBrowserTarget.ROM_ZIP -> "Select ROM Archive (.zip)"
        FileBrowserTarget.ADB_PUSH_FILE -> "Pick File to Push via ADB"
        FileBrowserTarget.ADB_SIDELOAD_ZIP -> "Pick OTA/ROM .zip to Sideload"
        FileBrowserTarget.ROOT_STOCK_IMAGE -> "Pick Stock boot / init_boot.img"
        FileBrowserTarget.ROOT_PATCHED_IMAGE -> "Pick *_patched*.img"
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
                FileBrowserTarget.GSI_IMAGE -> onPickGsiSaf()
                FileBrowserTarget.ROM_VBMETA -> onPickRomVbmetaSaf()
                FileBrowserTarget.ROM_ZIP -> onPickRomZipSaf()
                FileBrowserTarget.ADB_PUSH_FILE,
                FileBrowserTarget.ADB_SIDELOAD_ZIP,
                FileBrowserTarget.ROOT_STOCK_IMAGE,
                FileBrowserTarget.ROOT_PATCHED_IMAGE,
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
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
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
            titleContentColor = sem.danger,
            textContentColor = sem.textPrimary,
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

    TargetFilesSheet(
        visible = targetFilesVisible,
        deviceMode = snapshot.mode,
        adbState = adbState,
        currentPath = targetFilesPath,
        entries = targetFilesEntries,
        isLoading = targetFilesLoading,
        statusNote = targetFilesStatus,
        transferProgress = targetFilesProgress,
        sideloadPackageName = adbSideloadFile?.name,
        sideloadPackageSize = adbSideloadFile?.size ?: 0L,
        onNavigate = viewModel::navigateTargetFiles,
        onRefresh = { viewModel.navigateTargetFiles(targetFilesPath) },
        onPullEntry = viewModel::pullRemoteEntry,
        onPreviewEntry = viewModel::previewRemoteEntry,
        onRequestPush = { viewModel.openFileBrowser(FileBrowserTarget.ADB_PUSH_FILE) },
        onCreateFolder = viewModel::createRemoteFolder,
        onDeleteEntry = viewModel::deleteRemoteEntry,
        onPickSideloadZip = { viewModel.openFileBrowser(FileBrowserTarget.ADB_SIDELOAD_ZIP) },
        onStartSideload = { viewModel.startAdbSideload() },
        onCancel = { viewModel.cancelActiveOperation(reason = "Cancelled from Target Files") },
        onDismiss = viewModel::closeTargetFiles
    )

    SafetyRescueSheet(
        visible = safetyRescueVisible,
        deviceMode = snapshot.mode,
        targetConfig = telemetry.targetConfig,
        isBusy = opState is OperationState.Running,
        hwCode = telemetry.hwCode,
        chipName = telemetry.chipProfile?.name,
        deviceProduct = fastbootState.vars["product"] ?: snapshot.productName,
        onOpenTargetFiles = { viewModel.openTargetFiles() },
        onPullRecoveryLog = viewModel::pullRecoveryLog,
        onMountVendorConfirmed = viewModel::mountVendorRecovery,
        onSaveFastbootVars = onExportDeviceVars,
        onDismiss = viewModel::closeSafetyRescue
    )

    TextPreviewSheet(
        title = adbPreviewSource?.displayName.orEmpty(),
        source = adbPreviewSource,
        onDismiss = viewModel::clearAdbPreview
    )

    slaChallengePrompt?.let { ctx ->
        SlaChallengeDialog(
            context = ctx,
            onSubmitSignedBytes = viewModel::submitSlaSignedBytes,
            onExportChallengeBin = onExportSlaChallenge,
            onPickSignedBinFile = onPickSignedSlaBin,
            onCancel = viewModel::cancelSlaChallenge,
            externalError = slaChallengeError
        )
    }

    partitionTableReport?.let { report ->
        com.example.ui.components.PartitionTableSheet(
            report = report,
            onDismiss = viewModel::dismissPartitionTableReport
        )
    }

    if (showDeviceListSheet) {
        DeviceListSheet(
            devices = allUsbDevices,
            activeDeviceName = snapshot.deviceName,
            onSelectDevice = viewModel::selectUsbDevice,
            onScan = viewModel::rescanUsb,
            onDismiss = { showDeviceListSheet = false }
        )
    }

    if (showRebootSheet) {
        RebootMenuSheet(
            deviceMode = snapshot.mode,
            hasActiveDaSession = daStorageInfo != null,
            isTransferActive = opState is OperationState.Running,
            adbShellWired = snapshot.mode.isAdbFamily && viewModel.hasAttachedAdbDevice(),
            onSelectTarget = viewModel::executeUnifiedReboot,
            onDismiss = { showRebootSheet = false }
        )
    }
}
