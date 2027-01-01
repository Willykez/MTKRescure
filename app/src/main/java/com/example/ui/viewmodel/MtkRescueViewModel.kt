package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import com.example.core.adb.AdbDeviceInfo
import com.example.core.adb.sideload
import com.example.core.adb.sideloadUri
import com.example.core.fastboot.AvbPatcher
import com.example.core.fastboot.FastbootCommandParser
import com.example.core.fastboot.FastbootEngine
import com.example.core.fastboot.FastbootResponse
import com.example.core.fastboot.ParsedTerminalCommand
import com.example.core.fastboot.SparseImageInfo
import com.example.core.fastboot.SparseImageParser
import com.example.core.fastboot.TransferProgress
import com.example.core.rom.GsiRomAnalyzer
import com.example.core.rom.InstallPlan
import com.example.core.rom.InstallPlanEngine
import com.example.core.rom.InstallStepAction
import com.example.core.rom.InstallStepStatus
import com.example.core.rom.LogicalPartitionResizeOption
import com.example.core.log.EventLogger
import com.example.core.model.AttachedTerminalFile
import com.example.core.model.AttemptStatus
import com.example.core.model.AttemptSummary
import com.example.core.model.BootControlStatus
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.model.LogEntry
import com.example.core.model.MtkError
import com.example.core.model.OperationState
import com.example.core.model.ScatterFilter
import com.example.core.model.ScatterFlashMode
import com.example.core.model.TerminalLine
import com.example.core.model.TerminalLineKind
import com.example.core.model.formatByteSize
import com.example.core.model.parseFlexibleLong
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.mtk.AuthFileInspection
import com.example.core.mtk.AuthHistoryEntry
import com.example.core.mtk.AuthManager
import com.example.core.mtk.ChipProfileRegistry
import com.example.core.mtk.DaDeviceStorageInfo
import com.example.core.mtk.DaInspectionResult
import com.example.core.mtk.DaInspector
import com.example.core.mtk.DaProtocolType
import com.example.core.mtk.DaSafetyGuard
import com.example.core.mtk.LegacyDaCommandMap
import com.example.core.mtk.LegacyDaEngine
import com.example.core.mtk.ManualHexSlaSigner
import com.example.core.mtk.MtkDaSession
import com.example.core.mtk.MtkDeviceTelemetry
import com.example.core.mtk.MtkErrorCatalog
import com.example.core.mtk.MtkProtocol
import com.example.core.mtk.MtkResult
import com.example.core.mtk.PartitionTableParser
import com.example.core.mtk.PartitionTableReport
import com.example.core.mtk.PreloaderEmiMatcher
import com.example.core.mtk.SafetyTier
import com.example.core.mtk.ScatterParser
import com.example.core.mtk.SeccfgInspector
import com.example.core.mtk.SlaChallengeContext
import com.example.core.mtk.SlaKeyring
import com.example.core.mtk.TargetConfig
import com.example.core.mtk.XFlashCommandMap
import com.example.core.mtk.XFlashProtocol
import com.example.core.mtk.XFlashV5Engine
import com.example.core.mtk.XmlV6Engine
import com.example.core.mtk.XmlV6Schema
import kotlinx.coroutines.CompletableDeferred
import com.example.core.settings.AccentPreset
import com.example.core.settings.AppAppearanceState
import com.example.core.settings.AppPreferences
import com.example.core.settings.HandshakeTimeoutOption
import com.example.core.settings.MotionLevel
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import com.example.core.storage.BrowserFileEntry
import com.example.core.storage.CompressedFormat
import com.example.core.storage.FileMagicKind
import com.example.core.storage.MagicDetection
import com.example.core.storage.RecentFileRecord
import com.example.core.storage.StorageManagerHelper
import com.example.core.diagnostics.CrashGuard
import com.example.core.diagnostics.CrashReportInfo
import com.example.core.storage.TempCacheManager
import com.example.core.fastboot.FastbootGetvarParser
import com.example.core.model.ModeCapability
import com.example.core.model.RebootTarget
import com.example.core.terminal.ConsoleHistory
import com.example.core.terminal.QuickSnippet
import com.example.core.terminal.QuickSnippets
import com.example.core.terminal.QuickSnippetsStore
import com.example.core.adb.AdbKeyManager
import com.example.core.adb.AdbProtocol
import com.example.core.adb.AdbRemoteEntry
import com.example.core.adb.AdbSessionState
import com.example.core.adb.TargetFilesManager
import com.example.core.root.BootImageInfo
import com.example.core.root.RootPatchHelper
import com.example.core.storage.TextPreviewSource
import com.example.core.transfer.TransferProgressSnapshot
import com.example.core.usb.ModeRefresh
import com.example.core.usb.UsbDeviceSnapshot
import com.example.core.usb.UsbTransport
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

data class PickedFile(
    val uri: Uri,
    val name: String,
    val size: Long
)

data class DaManualParams(
    val selectedEntryIndex: Int? = null,
    val offsetHex: String = "0x6C",
    val loadAddressHex: String = "",
    val lengthText: String = "",
    val sigLenText: String = "0x0"
)

enum class DaActionType(val label: String, val stage: String) {
    SEND_DA("SEND_DA", "SEND_DA"),
    SEND_AUTH("SEND_AUTH", "SEND_AUTH"),
    SEND_CERT("SEND_CERT", "SEND_CERT"),
    JUMP_DA("JUMP_DA", "JUMP_DA")
}

data class PendingDaActionModal(
    val action: DaActionType,
    val modeBadge: String,
    val hwCodeLabel: String,
    val targetConfig: TargetConfig?,
    val daFileName: String?,
    val daFileSizeText: String,
    val daVersionText: String,
    val authStatusText: String,
    val targetAddressHex: String,
    val lengthSummary: String
)

data class AuthPromptState(
    val visible: Boolean = false,
    val error: MtkError? = null,
    val message: String = ""
)

data class ProtectedPartitionModalState(
    val partition: String,
    val actionLabel: String,
    val isErase: Boolean
)

data class PreFlashConfirmModalState(
    val partition: String,
    val downloadCommand: String,
    val flashCommand: String,
    val fileName: String,
    val fileSize: Long,
    val formatLabel: String
)

enum class FileBrowserTarget {
    NONE,
    TERMINAL,
    FLASH_IMAGE,
    DA_BIN,
    AUTH_FILE,
    SCATTER_FILE,
    GSI_IMAGE,
    ROM_VBMETA,
    ROM_ZIP,
    ADB_PUSH_FILE,
    ADB_SIDELOAD_ZIP,
    ROOT_STOCK_IMAGE,
    ROOT_PATCHED_IMAGE
}

data class VbmetaPatchModalState(
    val partition: String,
    val fileName: String,
    val uriString: String,
    val sizeBytes: Long,
    val disableVerity: Boolean,
    val disableVerification: Boolean
)

data class DangerLockModalState(
    val command: String,
    val detail: String
)

data class FastbootUiState(
    val pickedImage: PickedFile? = null,
    val sparseInfo: SparseImageInfo? = null,
    val imageMagic: MagicDetection? = null,
    val pickedScatter: PickedFile? = null,
    val scatterSummary: String? = null,
    val selectedBasePartition: String = "vendor_boot",
    val selectedSlot: String = "_a",
    val customPartition: String = "",
    val useCustomPartition: Boolean = false,
    val vbmetaDisableVerityNote: Boolean = false,
    val vars: Map<String, String> = emptyMap(),
    val discoveredPartitions: List<String> = emptyList(),
    val maxDownloadSizeBytes: Long? = null,
    val progress: TransferProgress? = null,
    val advancedUnlocked: Boolean = false,
    val dataSafeMode: Boolean = true
) {
    val resolvedPartition: String
        get() = if (useCustomPartition && customPartition.isNotBlank()) {
            customPartition.trim()
        } else {
            selectedBasePartition + selectedSlot
        }
}

class MtkRescueViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("mtk_rescue_prefs", Context.MODE_PRIVATE)
    private val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val logger = EventLogger()
    val usbTransport = UsbTransport(app.applicationContext, logger)
    private val mtkProtocol = MtkProtocol(usbTransport, logger)
    private val xflashProtocol = XFlashProtocol(usbTransport, logger)
    private val authManager = AuthManager(prefs)
    private val xflashV5Engine = XFlashV5Engine(
        usb = usbTransport,
        mtk = mtkProtocol,
        xflash = xflashProtocol,
        logger = logger,
        commandMapProvider = { _xflashMap.value }
    )
    private val xmlV6Engine = XmlV6Engine(
        usb = usbTransport,
        logger = logger,
        schemaProvider = { _xmlV6Schema.value }
    )
    private val mtkErrorCatalog = MtkErrorCatalog(File(app.filesDir, MtkErrorCatalog.FILE_NAME))
    private val slaKeyring = SlaKeyring(File(app.filesDir, SlaKeyring.FILE_NAME))
    private val preloaderEmiMatcher = PreloaderEmiMatcher(File(app.filesDir, PreloaderEmiMatcher.CACHE_FILE_NAME))
    private val legacyDaMapFile = File(app.filesDir, LegacyDaCommandMap.FILE_NAME)
    private val _legacyDaMap = MutableStateFlow(loadSavedLegacyDaMap())
    val legacyDaMap: StateFlow<LegacyDaCommandMap> = _legacyDaMap.asStateFlow()
    private val legacyDaEngine = LegacyDaEngine(
        usb = usbTransport,
        logger = logger,
        mapProvider = { _legacyDaMap.value }
    )
    private val fastbootEngine = FastbootEngine(usbTransport, logger)

    val usbSnapshot: StateFlow<UsbDeviceSnapshot> = usbTransport.snapshot
    val allUsbDevices: StateFlow<List<UsbDeviceSnapshot>> = usbTransport.allDevices
    val logs: StateFlow<List<LogEntry>> = logger.entries
    val attemptLogs: StateFlow<List<LogEntry>> = logger.attemptEntries
    val attemptHistory: StateFlow<List<AttemptSummary>> = logger.attemptHistory

    private val _hasAllFilesAccess = MutableStateFlow(StorageManagerHelper.hasAllFilesAccess(app.applicationContext))
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _recentFiles = MutableStateFlow(StorageManagerHelper.loadRecentFiles(app.applicationContext))
    val recentFiles: StateFlow<List<RecentFileRecord>> = _recentFiles.asStateFlow()

    private val _fileBrowserTarget = MutableStateFlow(FileBrowserTarget.NONE)
    val fileBrowserTarget: StateFlow<FileBrowserTarget> = _fileBrowserTarget.asStateFlow()

    private val _attachedTerminalFiles = MutableStateFlow<List<AttachedTerminalFile>>(emptyList())
    val attachedTerminalFiles: StateFlow<List<AttachedTerminalFile>> = _attachedTerminalFiles.asStateFlow()

    private val _terminalCwd = MutableStateFlow(StorageManagerHelper.downloadsDir().absolutePath)
    val terminalCwd: StateFlow<String> = _terminalCwd.asStateFlow()

    private val _vbmetaPatchModal = MutableStateFlow<VbmetaPatchModalState?>(null)
    val vbmetaPatchModal: StateFlow<VbmetaPatchModalState?> = _vbmetaPatchModal.asStateFlow()

    private val _dangerLockModal = MutableStateFlow<DangerLockModalState?>(null)
    val dangerLockModal: StateFlow<DangerLockModalState?> = _dangerLockModal.asStateFlow()

    val appPreferences = AppPreferences(app.applicationContext)
    val appearanceState: StateFlow<AppAppearanceState> = appPreferences.state
    private val _useDynamicColor = MutableStateFlow(appPreferences.state.value.useDynamicColor)
    val useDynamicColor: StateFlow<Boolean> = _useDynamicColor.asStateFlow()

    private val _operationState = MutableStateFlow<OperationState>(OperationState.Idle)
    val operationState: StateFlow<OperationState> = _operationState.asStateFlow()

    private val _attemptSummary = MutableStateFlow<AttemptSummary?>(null)
    val attemptSummary: StateFlow<AttemptSummary?> = _attemptSummary.asStateFlow()

    private val _lastTransferDetail = MutableStateFlow<String?>(null)
    val lastTransferDetail: StateFlow<String?> = _lastTransferDetail.asStateFlow()

    private val _mtkTelemetry = MutableStateFlow(MtkDeviceTelemetry())
    val mtkTelemetry: StateFlow<MtkDeviceTelemetry> = _mtkTelemetry.asStateFlow()

    private val _daInspection = MutableStateFlow<DaInspectionResult?>(null)
    val daInspection: StateFlow<DaInspectionResult?> = _daInspection.asStateFlow()

    private val _daParams = MutableStateFlow(DaManualParams())
    val daParams: StateFlow<DaManualParams> = _daParams.asStateFlow()

    private val _authFile = MutableStateFlow<PickedFile?>(null)
    val authFile: StateFlow<PickedFile?> = _authFile.asStateFlow()

    private val _certFile = MutableStateFlow<PickedFile?>(null)
    val certFile: StateFlow<PickedFile?> = _certFile.asStateFlow()

    private val _preloaderFile = MutableStateFlow<PickedFile?>(null)
    val preloaderFile: StateFlow<PickedFile?> = _preloaderFile.asStateFlow()

    private val _bromPayloadFile = MutableStateFlow<PickedFile?>(null)
    val bromPayloadFile: StateFlow<PickedFile?> = _bromPayloadFile.asStateFlow()

    private val _bromPayloadAddrHex = MutableStateFlow("")
    val bromPayloadAddrHex: StateFlow<String> = _bromPayloadAddrHex.asStateFlow()

    private val _xflashMap = MutableStateFlow(loadSavedXFlashMap())
    val xflashMap: StateFlow<XFlashCommandMap> = _xflashMap.asStateFlow()

    private val _xmlV6Schema = MutableStateFlow(loadSavedXmlV6Schema())
    val xmlV6Schema: StateFlow<XmlV6Schema> = _xmlV6Schema.asStateFlow()

    private val _activeDaProtocol = MutableStateFlow(DaProtocolType.V5_XFLASH)
    val activeDaProtocol: StateFlow<DaProtocolType> = _activeDaProtocol.asStateFlow()

    private val _daStorageInfo = MutableStateFlow<DaDeviceStorageInfo?>(null)
    val daStorageInfo: StateFlow<DaDeviceStorageInfo?> = _daStorageInfo.asStateFlow()

    private val _authInspection = MutableStateFlow<AuthFileInspection?>(null)
    val authInspection: StateFlow<AuthFileInspection?> = _authInspection.asStateFlow()

    private val _certInspection = MutableStateFlow<AuthFileInspection?>(null)
    val certInspection: StateFlow<AuthFileInspection?> = _certInspection.asStateFlow()

    private val _authHistory = MutableStateFlow(authManager.loadHistory())
    val authHistory: StateFlow<List<AuthHistoryEntry>> = _authHistory.asStateFlow()

    private val _slaChallengePrompt = MutableStateFlow<SlaChallengeContext?>(null)
    val slaChallengePrompt: StateFlow<SlaChallengeContext?> = _slaChallengePrompt.asStateFlow()

    private val _slaChallengeError = MutableStateFlow<String?>(null)
    val slaChallengeError: StateFlow<String?> = _slaChallengeError.asStateFlow()

    @Volatile
    private var pendingSlaDeferred: CompletableDeferred<ByteArray?>? = null

    private val _errorCatalogUserCount = MutableStateFlow(mtkErrorCatalog.userEntryCount())
    val errorCatalogUserCount: StateFlow<Int> = _errorCatalogUserCount.asStateFlow()

    private val _slaKeyringCount = MutableStateFlow(slaKeyring.count())
    val slaKeyringCount: StateFlow<Int> = _slaKeyringCount.asStateFlow()

    private val _preloaderIndexCount = MutableStateFlow(preloaderEmiMatcher.getCount())
    val preloaderIndexCount: StateFlow<Int> = _preloaderIndexCount.asStateFlow()

    private val _partitionTableReport = MutableStateFlow<PartitionTableReport?>(null)
    val partitionTableReport: StateFlow<PartitionTableReport?> = _partitionTableReport.asStateFlow()

    private val activeDaSession: MtkDaSession
        get() = when (_activeDaProtocol.value) {
            DaProtocolType.V5_XFLASH -> xflashV5Engine
            DaProtocolType.V6_XML -> xmlV6Engine
            DaProtocolType.LEGACY_MTK -> legacyDaEngine
        }

    private val _fastbootState = MutableStateFlow(FastbootUiState())
    val fastbootState: StateFlow<FastbootUiState> = _fastbootState.asStateFlow()

    private val _scatterState = MutableStateFlow(ScatterUiState())
    val scatterState: StateFlow<ScatterUiState> = _scatterState.asStateFlow()

    private val _bootControlState = MutableStateFlow(BootControlStatus())
    val bootControlState: StateFlow<BootControlStatus> = _bootControlState.asStateFlow()

    private val _romGsiState = MutableStateFlow(RomGsiUiState())
    val romGsiState: StateFlow<RomGsiUiState> = _romGsiState.asStateFlow()

    private var terminalLineSeq = 1L
    private val _terminalLines = MutableStateFlow(
        listOf(
            TerminalLine(
                id = 0L,
                timeText = logger.nowTimeText(),
                kind = TerminalLineKind.BANNER,
                text = "MtkRescue Fastboot Terminal — Type 'help' to see available commands."
            )
        )
    )
    val terminalLines: StateFlow<List<TerminalLine>> = _terminalLines.asStateFlow()

    private val consoleHistoryStore = ConsoleHistory(app.applicationContext)
    private val _terminalHistory = MutableStateFlow<List<String>>(consoleHistoryStore.load())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private val quickSnippetsStore = QuickSnippetsStore(app.applicationContext)
    private val _quickSnippets = MutableStateFlow<List<QuickSnippet>>(quickSnippetsStore.load())
    val quickSnippets: StateFlow<List<QuickSnippet>> = _quickSnippets.asStateFlow()

    private val _unreadCrashReport = MutableStateFlow<CrashReportInfo?>(
        CrashGuard.getLatestUnreadReport(app.applicationContext)
    )
    val unreadCrashReport: StateFlow<CrashReportInfo?> = _unreadCrashReport.asStateFlow()

    fun dismissCrashReport() {
        val current = _unreadCrashReport.value ?: return
        CrashGuard.markDismissed(getApplication(), current.fileName)
        _unreadCrashReport.value = null
    }

    // === PHASE 3: Pure-Kotlin USB ADB, Target Files, Root Helper & Safety Rescue ===
    val adbKeyManager = AdbKeyManager(app.applicationContext)
    val adbProtocol = AdbProtocol(
        usbManager = { usbTransport.getUsbManager() },
        keyManager = adbKeyManager,
        logger = logger,
        onModeUpdated = { mode, connected -> usbTransport.updateAdbModeHint(mode, connected) }
    )
    val targetFilesManager = TargetFilesManager(app.applicationContext, adbProtocol)
    val adbState: StateFlow<AdbSessionState> = adbProtocol.state

    private val _adbKeyFingerprint = MutableStateFlow(
        runCatching { adbKeyManager.getPublicKeyFingerprintSha256() }.getOrDefault("")
    )
    val adbKeyFingerprint: StateFlow<String> = _adbKeyFingerprint.asStateFlow()

    private val _targetFilesVisible = MutableStateFlow(false)
    val targetFilesVisible: StateFlow<Boolean> = _targetFilesVisible.asStateFlow()

    private val _targetFilesPath = MutableStateFlow("/sdcard")
    val targetFilesPath: StateFlow<String> = _targetFilesPath.asStateFlow()

    private val _targetFilesEntries = MutableStateFlow<List<AdbRemoteEntry>>(emptyList())
    val targetFilesEntries: StateFlow<List<AdbRemoteEntry>> = _targetFilesEntries.asStateFlow()

    private val _targetFilesLoading = MutableStateFlow(false)
    val targetFilesLoading: StateFlow<Boolean> = _targetFilesLoading.asStateFlow()

    private val _targetFilesStatus = MutableStateFlow<String?>(null)
    val targetFilesStatus: StateFlow<String?> = _targetFilesStatus.asStateFlow()

    private val _targetFilesProgress = MutableStateFlow<TransferProgressSnapshot?>(null)
    val targetFilesProgress: StateFlow<TransferProgressSnapshot?> = _targetFilesProgress.asStateFlow()

    private val _adbSideloadFile = MutableStateFlow<PickedFile?>(null)
    val adbSideloadFile: StateFlow<PickedFile?> = _adbSideloadFile.asStateFlow()

    private val _adbDeviceInfo = MutableStateFlow(AdbDeviceInfo())
    val adbDeviceInfo: StateFlow<AdbDeviceInfo> = _adbDeviceInfo.asStateFlow()

    private val _adbSideloadStatus = MutableStateFlow<String?>(null)
    val adbSideloadStatus: StateFlow<String?> = _adbSideloadStatus.asStateFlow()

    private val _adbPreviewSource = MutableStateFlow<TextPreviewSource?>(null)
    val adbPreviewSource: StateFlow<TextPreviewSource?> = _adbPreviewSource.asStateFlow()

    private val _safetyRescueVisible = MutableStateFlow(false)
    val safetyRescueVisible: StateFlow<Boolean> = _safetyRescueVisible.asStateFlow()

    private val _rootStockImage = MutableStateFlow<BootImageInfo?>(null)
    val rootStockImage: StateFlow<BootImageInfo?> = _rootStockImage.asStateFlow()

    private val _rootPatchedImage = MutableStateFlow<BootImageInfo?>(null)
    val rootPatchedImage: StateFlow<BootImageInfo?> = _rootPatchedImage.asStateFlow()

    fun resetAdbKey() {
        vmScope.launch(Dispatchers.IO) {
            adbKeyManager.resetKey()
            _adbKeyFingerprint.value = runCatching { adbKeyManager.getPublicKeyFingerprintSha256() }.getOrDefault("")
            logger.info("ADB", "Generated new app-private RSA-2048 ADB keypair.")
        }
    }

    val chipProfiles: StateFlow<List<com.example.core.mtk.ChipProfile>> = ChipProfileRegistry.allProfiles
    private val _chipProfilesCustomCount = MutableStateFlow(ChipProfileRegistry.customCount())
    val chipProfilesCustomCount: StateFlow<Int> = _chipProfilesCustomCount.asStateFlow()

    fun importChipProfilesFromUri(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            try {
                val content = getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    val maxBytes = 1024 * 1024 + 1
                    val bytes = stream.readNBytes(maxBytes)
                    if (bytes.size >= maxBytes) {
                        throw IOException("chip_profiles.json exceeds 1 MiB safety limit.")
                    }
                    String(bytes, Charsets.UTF_8)
                } ?: throw IOException("Could not open selected JSON file.")
                ChipProfileRegistry.importFromJson(content).fold(
                    onSuccess = { count ->
                        _chipProfilesCustomCount.value = ChipProfileRegistry.customCount()
                        logger.info("CORE", "Imported $count MediaTek chip profile(s) from JSON (total custom=${_chipProfilesCustomCount.value}).")
                    },
                    onFailure = { e ->
                        logger.error("CORE", "chip_profiles.json import rejected: ${e.message}")
                    }
                )
            } catch (e: Exception) {
                logger.error("CORE", "Failed reading chip_profiles.json: ${e.message}")
            }
        }
    }

    fun exportChipProfilesToUri(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            try {
                val json = ChipProfileRegistry.exportToJson(includeBuiltIn = true)
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: throw IOException("Could not open export destination.")
                logger.info(
                    "CORE",
                    "Exported chip_profiles.json (${ChipProfileRegistry.builtInCount()} built-in, ${ChipProfileRegistry.customCount()} custom)."
                )
            } catch (e: Exception) {
                logger.error("CORE", "Failed exporting chip_profiles.json: ${e.message}")
            }
        }
    }

    fun clearCustomChipProfiles() {
        ChipProfileRegistry.clearCustomProfiles()
        _chipProfilesCustomCount.value = 0
        logger.info("CORE", "Cleared custom chip profiles (kept built-in 0x0707).")
    }

    private fun loadSavedLegacyDaMap(): LegacyDaCommandMap {
        if (!legacyDaMapFile.exists() || legacyDaMapFile.length() > LegacyDaCommandMap.MAX_JSON_BYTES) {
            return LegacyDaCommandMap()
        }
        return runCatching {
            LegacyDaCommandMap.parseJson(legacyDaMapFile.readText(Charsets.UTF_8)).getOrNull()
        }.getOrNull() ?: LegacyDaCommandMap()
    }

    fun importLegacyDaMapFromUri(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            readJsonSafely(uri, LegacyDaCommandMap.MAX_JSON_BYTES, "legacy_da_map.json").fold(
                onSuccess = { text ->
                    LegacyDaCommandMap.parseJson(text).fold(
                        onSuccess = { map ->
                            legacyDaMapFile.writeText(text, Charsets.UTF_8)
                            _legacyDaMap.value = map
                            logger.info("DA", "Imported legacy_da_map.json (${map.label}, missing=${map.missingCommands().size}).")
                        },
                        onFailure = { e -> logger.error("DA", "legacy_da_map.json rejected: ${e.message}") }
                    )
                },
                onFailure = { e -> logger.error("DA", "Failed reading legacy_da_map.json: ${e.message}") }
            )
        }
    }

    fun clearLegacyDaMap() {
        if (legacyDaMapFile.exists()) runCatching { legacyDaMapFile.delete() }
        _legacyDaMap.value = LegacyDaCommandMap()
        logger.info("DA", "Cleared legacy_da_map.json (reset to UNSET).")
    }

    fun importMtkErrorCatalogFromUri(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            readJsonSafely(uri, MtkErrorCatalog.MAX_JSON_BYTES, "mtk_errors.json").fold(
                onSuccess = { text ->
                    mtkErrorCatalog.importJson(text).fold(
                        onSuccess = { count ->
                            _errorCatalogUserCount.value = mtkErrorCatalog.userEntryCount()
                            logger.info("CORE", "Imported $count MediaTek error code(s) into mtk_errors.json.")
                        },
                        onFailure = { e -> logger.error("CORE", "mtk_errors.json rejected: ${e.message}") }
                    )
                },
                onFailure = { e -> logger.error("CORE", "Failed reading mtk_errors.json: ${e.message}") }
            )
        }
    }

    fun clearMtkErrorCatalog() {
        mtkErrorCatalog.clearUserEntries()
        _errorCatalogUserCount.value = 0
        logger.info("CORE", "Cleared imported mtk_errors.json entries (kept 3 verified built-ins).")
    }

    fun importSlaKeyringFromUri(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            readJsonSafely(uri, SlaKeyring.MAX_JSON_BYTES, "sla_keys.json").fold(
                onSuccess = { text ->
                    slaKeyring.importJson(text).fold(
                        onSuccess = { count ->
                            _slaKeyringCount.value = slaKeyring.count()
                            logger.info("AUTH", "Imported $count authorized SLA key(s) into app-private keyring (private exponents never logged).")
                        },
                        onFailure = { e -> logger.error("AUTH", "sla_keys.json rejected: ${e.message}") }
                    )
                },
                onFailure = { e -> logger.error("AUTH", "Failed reading sla_keys.json: ${e.message}") }
            )
        }
    }

    fun clearSlaKeyring() {
        slaKeyring.clear()
        _slaKeyringCount.value = 0
        logger.info("AUTH", "Cleared app-private SLA keyring.")
    }

    fun indexPreloaderFolderFromUri(treeUri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            runCatching {
                resolver.takePersistableUriPermission(
                    treeUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            preloaderEmiMatcher.indexSafTree(resolver, treeUri).fold(
                onSuccess = { count ->
                    _preloaderIndexCount.value = count
                    logger.info("EMI", "Indexed $count Preloader/EMI file(s) from selected folder.")
                },
                onFailure = { e -> logger.error("EMI", "Failed indexing Preloader/EMI folder: ${e.message}") }
            )
        }
    }

    fun clearPreloaderIndex() {
        preloaderEmiMatcher.clear()
        _preloaderIndexCount.value = 0
        logger.info("EMI", "Cleared Preloader/EMI folder index.")
    }

    fun dismissPartitionTableReport() {
        _partitionTableReport.value = null
    }

    private fun readJsonSafely(uri: Uri, maxBytes: Int, label: String): Result<String> = runCatching {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
            val buf = stream.readNBytes(maxBytes + 1)
            if (buf.size > maxBytes) throw IOException("$label exceeds ${maxBytes / 1024} KiB safety limit.")
            String(buf, Charsets.UTF_8)
        } ?: throw IOException("Could not open selected $label.")
    }

    fun openTargetFiles(initialPath: String? = null) {
        _targetFilesVisible.value = true
        val target = initialPath ?: _targetFilesPath.value
        _targetFilesPath.value = target
        if (usbSnapshot.value.mode != DeviceMode.ADB_SIDELOAD) {
            navigateTargetFiles(target)
        }
    }

    fun closeTargetFiles() {
        _targetFilesVisible.value = false
    }

    fun clearAdbPreview() {
        _adbPreviewSource.value = null
    }

    fun openSafetyRescue() {
        _safetyRescueVisible.value = true
    }

    fun closeSafetyRescue() {
        _safetyRescueVisible.value = false
    }

    fun navigateTargetFiles(path: String) {
        val dev = usbTransport.findAttachedAdbDevice() ?: run {
            _targetFilesStatus.value = "No ADB USB device attached."
            return
        }
        if (activeJob?.isActive == true) {
            _targetFilesStatus.value = "Busy — cancel active transfer first."
            return
        }
        _targetFilesPath.value = path
        _targetFilesLoading.value = true
        _targetFilesStatus.value = null
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.list(dev, path, token).fold(
                    onSuccess = { _targetFilesEntries.value = it },
                    onFailure = { _targetFilesStatus.value = "List failed: ${it.message}" }
                )
            } catch (_: CancellationException) {
                _targetFilesStatus.value = "Cancelled."
            } finally {
                _targetFilesLoading.value = false
                activeToken = null
                activeJob = null
            }
        }
    }

    fun pullRemoteEntry(entry: AdbRemoteEntry) {
        val dev = usbTransport.findAttachedAdbDevice() ?: return
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        _targetFilesProgress.value = null
        _targetFilesStatus.value = "Pulling ${entry.name}…"
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.pullToPhone(dev, entry.path, entry.sizeBytes, token) {
                    _targetFilesProgress.value = it
                }.fold(
                    onSuccess = { f -> _targetFilesStatus.value = "Saved ${f.name} to Downloads/MtkRescue/pulled" },
                    onFailure = { _targetFilesStatus.value = "Pull failed: ${it.message}" }
                )
            } catch (_: CancellationException) {
                _targetFilesStatus.value = "Pull cancelled."
            } finally {
                _targetFilesLoading.value = false
                _targetFilesProgress.value = null
                activeToken = null
                activeJob = null
            }
        }
    }

    fun previewRemoteEntry(entry: AdbRemoteEntry) {
        val dev = usbTransport.findAttachedAdbDevice() ?: return
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        _targetFilesStatus.value = "Loading preview for ${entry.name}…"
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.pullTextPreview(dev, entry.path, token).fold(
                    onSuccess = { tmp ->
                        _targetFilesStatus.value = null
                        _adbPreviewSource.value = TextPreviewSource.LocalFile(tmp, entry.name)
                    },
                    onFailure = { _targetFilesStatus.value = "Preview failed: ${it.message}" }
                )
            } catch (_: CancellationException) {
                _targetFilesStatus.value = "Preview cancelled."
            } finally {
                _targetFilesLoading.value = false
                activeToken = null
                activeJob = null
            }
        }
    }

    fun pushFileToRemote(localFile: File, remoteDir: String = _targetFilesPath.value) {
        val dev = usbTransport.findAttachedAdbDevice() ?: run {
            _targetFilesStatus.value = "No ADB device attached."
            return
        }
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        _targetFilesProgress.value = null
        _targetFilesStatus.value = "Pushing ${localFile.name} to $remoteDir…"
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.pushFromPhone(dev, localFile, remoteDir, token) {
                    _targetFilesProgress.value = it
                }.fold(
                    onSuccess = { remote ->
                        _targetFilesStatus.value = "Pushed to $remote"
                        appendTerminal(TerminalLineKind.OKAY, "ADB push OK -> $remote")
                        if (_targetFilesVisible.value) {
                            targetFilesManager.list(dev, remoteDir, CancellationToken()).onSuccess { _targetFilesEntries.value = it }
                        }
                    },
                    onFailure = {
                        _targetFilesStatus.value = "Push failed: ${it.message}"
                        appendTerminal(TerminalLineKind.FAIL, "ADB push failed: ${it.message}")
                    }
                )
            } catch (_: CancellationException) {
                _targetFilesStatus.value = "Push cancelled."
            } finally {
                _targetFilesLoading.value = false
                _targetFilesProgress.value = null
                activeToken = null
                activeJob = null
            }
        }
    }

    fun createRemoteFolder(folderName: String) {
        val dev = usbTransport.findAttachedAdbDevice() ?: return
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.createFolder(dev, _targetFilesPath.value, folderName, token).fold(
                    onSuccess = {
                        _targetFilesStatus.value = "Created folder '$folderName'"
                        targetFilesManager.list(dev, _targetFilesPath.value, CancellationToken()).onSuccess { _targetFilesEntries.value = it }
                    },
                    onFailure = { _targetFilesStatus.value = "mkdir failed: ${it.message}" }
                )
            } finally {
                _targetFilesLoading.value = false
                activeToken = null
                activeJob = null
            }
        }
    }

    fun deleteRemoteEntry(entry: AdbRemoteEntry) {
        val dev = usbTransport.findAttachedAdbDevice() ?: return
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                targetFilesManager.deleteEntry(dev, entry.path, entry.isDirectory, token).fold(
                    onSuccess = {
                        _targetFilesStatus.value = "Deleted ${entry.name}"
                        targetFilesManager.list(dev, _targetFilesPath.value, CancellationToken()).onSuccess { _targetFilesEntries.value = it }
                    },
                    onFailure = { _targetFilesStatus.value = "Delete failed: ${it.message}" }
                )
            } finally {
                _targetFilesLoading.value = false
                activeToken = null
                activeJob = null
            }
        }
    }

    fun clearAdbSideloadFile() {
        _adbSideloadFile.value = null
        _adbSideloadStatus.value = null
        _targetFilesProgress.value = null
    }

    fun onAdbSideloadUriPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _adbSideloadFile.value = picked
        _adbSideloadStatus.value = null
        logger.info("ADB", "Selected sideload package: ${picked.name} (${formatByteSize(picked.size)})")
    }

    fun startAdbSideload(fileOverride: File? = null, uriOverride: PickedFile? = null) {
        val dev = usbTransport.findAttachedAdbDevice() ?: run {
            val msg = "No ADB Sideload device attached."
            _targetFilesStatus.value = msg
            _adbSideloadStatus.value = msg
            return
        }
        val selectedPicked = uriOverride ?: _adbSideloadFile.value
        val displayName = fileOverride?.name ?: selectedPicked?.name
        if (fileOverride == null && selectedPicked == null) {
            val msg = "Select a .zip package first."
            _targetFilesStatus.value = msg
            _adbSideloadStatus.value = msg
            return
        }
        if (activeJob?.isActive == true) return
        _targetFilesLoading.value = true
        _targetFilesProgress.value = null
        val startMsg = "Sideloading ${displayName.orEmpty()}…"
        _targetFilesStatus.value = startMsg
        _adbSideloadStatus.value = startMsg
        val token = CancellationToken()
        activeToken = token
        _operationState.value = OperationState.Running(
            stage = "ADB_SIDELOAD",
            label = "Sideload: ${displayName.orEmpty()}",
            progress = 0f,
            detail = "Streaming blocks…"
        )
        activeJob = vmScope.launch {
            val onProg: (TransferProgressSnapshot) -> Unit = { snap ->
                _targetFilesProgress.value = snap
                _operationState.value = OperationState.Running(
                    stage = "ADB_SIDELOAD",
                    label = "Sideload: ${displayName.orEmpty()}",
                    progress = snap.fraction,
                    detail = "${formatByteSize(snap.bytesDone)} / ${formatByteSize(snap.totalBytes)} · %.1f MB/s".format(snap.speedMBps)
                )
            }
            val onMilestone: (String) -> Unit = { line ->
                logger.info("SIDELOAD", line)
                val kind = when {
                    line.startsWith("FAIL") -> TerminalLineKind.FAIL
                    line.startsWith("DONEDONE") -> TerminalLineKind.OKAY
                    else -> TerminalLineKind.INFO
                }
                appendTerminal(kind, line)
            }
            try {
                adbProtocol.withSession(dev, token) { adb ->
                    val res = if (fileOverride != null) {
                        adb.sideload(
                            file = fileOverride,
                            token = token,
                            onProgress = onProg,
                            onMilestone = onMilestone
                        )
                    } else {
                        val picked = selectedPicked!!
                        adb.sideloadUri(
                            contentResolver = getApplication<Application>().contentResolver,
                            uri = picked.uri,
                            displayName = picked.name,
                            expectedSize = picked.size,
                            token = token,
                            onProgress = onProg,
                            onMilestone = onMilestone
                        )
                    }
                    res.getOrThrow()
                }.fold(
                    onSuccess = { msg ->
                        _targetFilesStatus.value = msg
                        _adbSideloadStatus.value = msg
                        _operationState.value = OperationState.Idle
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Sideload failed."
                        _targetFilesStatus.value = "Sideload failed: $msg"
                        _adbSideloadStatus.value = "Sideload failed: $msg"
                        _operationState.value = OperationState.Idle
                    }
                )
            } catch (_: CancellationException) {
                _targetFilesStatus.value = "Sideload cancelled."
                _adbSideloadStatus.value = "Sideload cancelled."
                _operationState.value = OperationState.Idle
            } finally {
                _targetFilesLoading.value = false
                _targetFilesProgress.value = null
                activeToken = null
                activeJob = null
            }
        }
    }

    fun pullRecoveryLog() {
        previewRemoteEntry(AdbRemoteEntry("recovery.log", "/tmp/recovery.log", 0x81A4, 0L, 0L))
    }

    fun mountVendorRecovery() {
        val dev = usbTransport.findAttachedAdbDevice() ?: return
        if (activeJob?.isActive == true) return
        val token = CancellationToken()
        activeToken = token
        activeJob = vmScope.launch {
            try {
                adbProtocol.withSession(dev, token) { adb ->
                    adb.shell("mount /vendor", token)
                }.fold(
                    onSuccess = { out ->
                        appendTerminal(TerminalLineKind.OKAY, "mount /vendor: ${out.ifBlank { "OK" }}")
                    },
                    onFailure = { err ->
                        appendTerminal(TerminalLineKind.FAIL, "mount /vendor failed: ${err.message}")
                    }
                )
            } finally {
                activeToken = null
                activeJob = null
            }
        }
    }

    fun bootRootPatchedTemp(file: File) {
        val picked = PickedFile(Uri.fromFile(file), file.name, file.length())
        requestBootImage(picked)
    }

    fun flashRootPatchedToActiveSlot(partition: String, file: File, stockSha256: String?) {
        val picked = PickedFile(Uri.fromFile(file), file.name, file.length())
        _fastbootState.update {
            it.copy(
                pickedImage = picked,
                customPartition = partition
            )
        }
        val shaNote = stockSha256?.let { "Stock SHA-256: ${it.take(16)}…" } ?: "Verified header & size"
        logger.info("ROOT", "Opening Review Flash for $partition (${file.name}) • $shaNote")
        requestFlashSelectedPartition()
    }

    private fun executeAdbTerminalCommand(trimmed: String) {
        val rest = trimmed.removePrefix("adb").trim()
        val parts = rest.split(Regex("\\s+"), limit = 3).filter { it.isNotBlank() }
        val sub = parts.firstOrNull()?.lowercase(Locale.US).orEmpty()
        val mode = usbSnapshot.value.mode
        val dev = usbTransport.findAttachedAdbDevice()

        if (sub == "devices" || sub.isEmpty()) {
            if (dev == null) {
                appendTerminal(TerminalLineKind.INFO, "(no USB ADB device detected)")
            } else {
                appendTerminal(TerminalLineKind.OKAY, "${dev.deviceName}\t${mode.label.lowercase(Locale.US)}")
            }
            return
        }
        if (dev == null || !mode.isAdbFamily) {
            appendTerminal(
                TerminalLineKind.FAIL,
                "FAIL Not connected in ADB / Recovery / Sideload mode (current: ${mode.label})."
            )
            return
        }
        when (sub) {
            "shell" -> {
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    appendTerminal(TerminalLineKind.WARN, "Unavailable in Sideload")
                    return
                }
                val cmdStr = rest.removePrefix("shell").trim()
                if (cmdStr.isEmpty()) {
                    appendTerminal(TerminalLineKind.WARN, "Usage: adb shell <command>")
                    return
                }
                if (activeJob?.isActive == true) {
                    appendTerminal(TerminalLineKind.WARN, "Busy — cancel active operation first.")
                    return
                }
                val token = CancellationToken()
                activeToken = token
                activeJob = vmScope.launch {
                    try {
                        adbProtocol.withSession(dev, token) { adb ->
                            adb.shell(cmdStr, token) { line ->
                                if (line.isNotEmpty()) appendTerminal(TerminalLineKind.LOCAL, line)
                            }
                        }.onFailure { err ->
                            appendTerminal(TerminalLineKind.FAIL, "ADB shell failed: ${err.message}")
                        }
                    } finally {
                        activeToken = null
                        activeJob = null
                    }
                }
            }
            "ls" -> {
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    appendTerminal(TerminalLineKind.WARN, "Unavailable in Sideload")
                    return
                }
                val remote = parts.getOrNull(1) ?: "/sdcard"
                openTargetFiles(remote)
            }
            "pull" -> {
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    appendTerminal(TerminalLineKind.WARN, "Unavailable in Sideload")
                    return
                }
                val remote = parts.getOrNull(1)
                if (remote.isNullOrBlank()) {
                    appendTerminal(TerminalLineKind.WARN, "Usage: adb pull <remotePath>")
                    return
                }
                pullRemoteEntry(AdbRemoteEntry(remote.substringAfterLast('/'), remote, 0, 0L, 0L))
            }
            "push" -> {
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    appendTerminal(TerminalLineKind.WARN, "Unavailable in Sideload")
                    return
                }
                val localRef = parts.getOrNull(1)
                val remoteDir = parts.getOrNull(2) ?: "/sdcard/Download"
                val picked = localRef?.let { resolveTerminalFileRef(it) }
                val localFile = picked?.uri?.path?.let { File(it) }
                if (localFile == null || !localFile.exists()) {
                    appendTerminal(TerminalLineKind.FAIL, "Attach a local file via FILE first (or pass full path).")
                    return
                }
                pushFileToRemote(localFile, remoteDir)
            }
            "sideload" -> {
                val localRef = parts.getOrNull(1)
                val picked = localRef?.let { resolveTerminalFileRef(it) } ?: _adbSideloadFile.value
                if (picked == null) {
                    appendTerminal(TerminalLineKind.FAIL, "Attach or pick a .zip package in Flash → Sideload first.")
                    return
                }
                val localFile = picked.uri.path?.let { File(it) }?.takeIf { picked.uri.scheme == "file" && it.exists() }
                startAdbSideload(fileOverride = localFile, uriOverride = picked)
            }
            "reboot" -> {
                val target = parts.getOrNull(1).orEmpty()
                val token = CancellationToken()
                activeToken = token
                activeJob = vmScope.launch {
                    try {
                        adbProtocol.withSession(dev, token) { adb ->
                            adb.reboot(target, token)
                        }.fold(
                            onSuccess = { appendTerminal(TerminalLineKind.OKAY, "adb reboot $target sent.") },
                            onFailure = { appendTerminal(TerminalLineKind.FAIL, "adb reboot failed: ${it.message}") }
                        )
                    } finally {
                        activeToken = null
                        activeJob = null
                    }
                }
            }
            "poweroff" -> {
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    appendTerminal(TerminalLineKind.WARN, "Not in Sideload")
                    return
                }
                val token = CancellationToken()
                activeToken = token
                activeJob = vmScope.launch {
                    try {
                        adbProtocol.withSession(dev, token) { adb ->
                            adb.powerOff(token)
                        }.fold(
                            onSuccess = { appendTerminal(TerminalLineKind.OKAY, "Power off command sent (shell:reboot -p).") },
                            onFailure = { appendTerminal(TerminalLineKind.FAIL, "Power off failed: ${it.message}") }
                        )
                    } finally {
                        activeToken = null
                        activeJob = null
                    }
                }
            }
            else -> appendTerminal(TerminalLineKind.WARN, "Unknown adb subcommand '$sub'. Try: devices, shell, ls, pull, push, sideload, reboot.")
        }
    }

    private val _pendingDaAction = MutableStateFlow<PendingDaActionModal?>(null)
    val pendingDaAction: StateFlow<PendingDaActionModal?> = _pendingDaAction.asStateFlow()

    private val _authPrompt = MutableStateFlow(AuthPromptState())
    val authPrompt: StateFlow<AuthPromptState> = _authPrompt.asStateFlow()

    private val _protectedModal = MutableStateFlow<ProtectedPartitionModalState?>(null)
    val protectedModal: StateFlow<ProtectedPartitionModalState?> = _protectedModal.asStateFlow()

    private val _preFlashModal = MutableStateFlow<PreFlashConfirmModalState?>(null)
    val preFlashModal: StateFlow<PreFlashConfirmModalState?> = _preFlashModal.asStateFlow()

    // Armed auto-handshake mode (pre-attach trigger for short Preloader/BROM windows)
    private val _autoHandshakeArmed = MutableStateFlow(false)
    val autoHandshakeArmed: StateFlow<Boolean> = _autoHandshakeArmed.asStateFlow()

    private val _armedAttachCycle = MutableStateFlow(0)
    val armedAttachCycle: StateFlow<Int> = _armedAttachCycle.asStateFlow()

    private val _armedStatusText = MutableStateFlow("")
    val armedStatusText: StateFlow<String> = _armedStatusText.asStateFlow()

    private var activeJob: Job? = null
    private var activeToken: CancellationToken? = null
    private var activeStage: String = "IDLE"
    private var lastSentBytes: Long = 0L
    private var lastTotalBytes: Long = 0L
    private var userCancelledCurrentJob: Boolean = false
    private var scanLoopJob: Job? = null
    private var armedTimeoutJob: Job? = null
    private var armedPollJob: Job? = null
    @Volatile
    private var lastHandledAttachEpoch: Long = -1L
    @Volatile
    private var lastArmedDeviceName: String? = null
    @Volatile
    private var armedWaitingPermissionFor: String? = null

    private val modeRefresh = ModeRefresh(
        scope = vmScope,
        onStableModeChanged = { prev, current, snap ->
            if (prev != current && current != DeviceMode.DISCONNECTED) {
                val hint = if (current.isDetectedOnly) " — ${current.detailHint}" else ""
                logger.info("USB", "Stable mode: ${current.label} (${snap.vendorId.toHex16()}:${snap.productId.toHex16()})$hint")
            }
        },
        onAutoQueryFastbootVars = {
            if (activeJob?.isActive != true && usbTransport.currentMode.isFastbootFamily) {
                logger.info("FB", "Device re-enumerated in ${usbTransport.currentMode.label} — auto-refreshing getvar metadata.")
                readFastbootVars()
            }
        }
    )

    init {
        CrashGuard.attachDiagnosticsProviders(
            stageProvider = { activeStage },
            attemptSummaryProvider = {
                val s = _attemptSummary.value
                if (s != null) "${s.status.label} ${s.code} @ ${s.stage}" else "none"
            }
        )
        val cleaned = TempCacheManager.cleanupAll(app.applicationContext)
        logger.info("CORE", "MtkRescue telemetry console initialized.")
        if (cleaned > 0) {
            logger.info("CACHE", "Cleaned $cleaned stale temp file(s) from cacheDir/mtkrescue_tmp.")
        }
        if (_unreadCrashReport.value != null) {
            logger.warn("CRASH", "Unread crash report found: ${_unreadCrashReport.value?.fileName}")
        }
        ChipProfileRegistry.init(app.applicationContext)
        com.example.core.state.JobForegroundRegistry.install(
            com.example.core.jobs.TransferForegroundService.createHooks(app.applicationContext)
        )
        _chipProfilesCustomCount.value = ChipProfileRegistry.customCount()
        logger.info(
            "CORE",
            "ChipProfileRegistry ready (${ChipProfileRegistry.builtInCount()} built-in, ${ChipProfileRegistry.customCount()} custom JSON)."
        )
        logger.info("SAFE", "Data-Safe Guard active: userdata, metadata, preloader, md_udc, persist locked.")

        vmScope.launch {
            usbTransport.snapshot.collect { snap ->
                modeRefresh.onSnapshot(snap)
            }
        }

        usbTransport.onMtkDeviceAttached = { device, mode, attachMs, epoch ->
            if (_autoHandshakeArmed.value) {
                handleArmedMtkAttach(device, mode, attachMs, epoch)
            }
        }
        usbTransport.onMtkPermissionGranted = { device, mode, attachMs ->
            if (_autoHandshakeArmed.value && activeJob?.isActive != true) {
                armedWaitingPermissionFor = null
                logger.info(
                    "ARM",
                    "Permission granted for ${device.vendorId.toHex16()}:${device.productId.toHex16()} (${mode.label}) — launching open + 0xA0 on Dispatchers.IO"
                )
                launchArmedOpenAndHandshake(device, mode, attachMs)
            }
        }
        usbTransport.onActiveDeviceDetached = { device, stage ->
            handleDeviceDetachedEvent(device, stage)
        }
    }

    fun onStart() {
        usbTransport.registerReceivers()
        if (scanLoopJob == null || scanLoopJob?.isActive != true) {
            scanLoopJob = vmScope.launch {
                while (isActive) {
                    usbTransport.scanDevices()
                    delay(1_500L)
                }
            }
        }
    }

    fun onStop() {
        scanLoopJob?.cancel()
        scanLoopJob = null
        modeRefresh.cancel()
        usbTransport.unregisterReceivers()
    }

    override fun onCleared() {
        usbTransport.onMtkDeviceAttached = null
        usbTransport.onMtkPermissionGranted = null
        usbTransport.onActiveDeviceDetached = null
        disarmAutoHandshake(logReason = null)
        cancelActiveOperation(stage = activeStage, reason = "ViewModel cleared", userInitiated = false)
        modeRefresh.cancel()
        usbTransport.unregisterReceivers()
        usbTransport.disconnect("VIEWMODEL_CLEARED")
        vmScope.cancel()
        super.onCleared()
    }

    fun setDynamicColor(enabled: Boolean) {
        _useDynamicColor.value = enabled
        appPreferences.setDynamicColor(enabled)
        logger.info("UI", "Dynamic Color ${if (enabled) "enabled" else "disabled (preset accent)"}.")
    }

    fun setThemeMode(mode: ThemeMode) = appPreferences.setThemeMode(mode)
    fun setAccentPreset(preset: AccentPreset) = appPreferences.setAccentPreset(preset)
    fun setVisualSkin(skin: VisualSkin) = appPreferences.setVisualSkin(skin)
    fun setLogFontScaleSp(sp: Float) = appPreferences.setLogFontScaleSp(sp)
    fun setMotionLevel(level: MotionLevel) = appPreferences.setMotionLevel(level)
    fun setHapticsEnabled(enabled: Boolean) = appPreferences.setHapticsEnabled(enabled)
    fun setHandshakeTimeout(option: HandshakeTimeoutOption) {
        appPreferences.setHandshakeTimeout(option)
        logger.info("UI", "Auto-handshake timeout set to ${option.label}.")
    }

    fun setHasCompletedSetup(completed: Boolean) = appPreferences.setHasCompletedSetup(completed)

    fun resetAppearanceDefaults() {
        appPreferences.resetAppearanceDefaults()
        _useDynamicColor.value = false
        logger.info("UI", "Appearance settings reset to defaults.")
    }

    fun clearRecentFiles() {
        StorageManagerHelper.clearRecentFiles(getApplication())
        _recentFiles.value = emptyList()
        logger.info("STORAGE", "Cleared recent files history.")
    }

    fun onUsbAttached(device: UsbDevice) {
        usbTransport.notifyDeviceAttached(device, source = "INTENT")
    }

    fun rescanUsb() {
        val dev = usbTransport.scanDevices()
        if (dev == null) {
            logger.info("USB", "Scan complete: no USB devices attached.")
        } else {
            val snap = usbSnapshot.value
            logger.info(
                "USB",
                "Scan found 0x%04X:0x%04X (%s) perm=%s".format(
                    snap.vendorId,
                    snap.productId,
                    snap.mode.label,
                    snap.hasPermission
                )
            )
        }
    }

    fun disconnectUsb() {
        cancelActiveOperation(stage = "MANUAL_DISCONNECT", reason = "Disconnected by user", userInitiated = false)
        usbTransport.disconnect("MANUAL_DISCONNECT")
        _operationState.value = OperationState.Idle
        _lastTransferDetail.value = null
    }

    fun cancelActiveOperation(
        stage: String = activeStage,
        reason: String = "Operation cancelled by user",
        userInitiated: Boolean = true
    ) {
        if (userInitiated && _autoHandshakeArmed.value) {
            disarmAutoHandshake(logReason = null)
        }
        val effectiveStage = if (stage.isBlank() || stage == "IDLE") "SESSION_IDLE" else stage
        val wasTransferring = lastTotalBytes > 0L
        val frozenNote = if (wasTransferring) {
            "Cancelled at ${formatByteSize(lastSentBytes)} / ${formatByteSize(lastTotalBytes)}"
        } else {
            null
        }
        val detailMessage = if (frozenNote != null) "$reason ($frozenNote)" else reason

        // Step 1: Record explicit UserCancelled state BEFORE cancelling any coroutine/transport
        if (userInitiated) {
            userCancelledCurrentJob = true
            val cancelErr = MtkError.UserCancelled(atStage = effectiveStage, reason = detailMessage)
            _lastTransferDetail.value = frozenNote
            if (wasTransferring) {
                _fastbootState.update { st ->
                    val prev = st.progress
                    if (prev != null) {
                        st.copy(
                            progress = prev.copy(
                                sentBytes = lastSentBytes,
                                totalBytes = lastTotalBytes,
                                speedMBps = 0.0,
                                phase = frozenNote ?: prev.phase
                            )
                        )
                    } else st
                }
            }
            recordFailureSummary(cancelErr)
            _operationState.value = OperationState.Failed(cancelErr)
            logger.cancel("CORE", "Stage=$effectiveStage: $detailMessage", code = cancelErr.code)
        }

        // Step 2: Dismiss authorization/action dialogs so user cancel never falls into signer/upload branch
        _pendingDaAction.value = null
        _authPrompt.value = AuthPromptState(visible = false)

        // Step 3: Cancel token & active coroutine job
        val hadJob = activeJob?.isActive == true
        val tokenToCancel = activeToken
        val jobToCancel = activeJob
        tokenToCancel?.cancel()
        jobToCancel?.cancel()
        activeToken = null
        activeJob = null
        lastSentBytes = 0L
        lastTotalBytes = 0L

        if (!hadJob && userInitiated && usbTransport.isOpen) {
            vmScope.launch(Dispatchers.IO) {
                usbTransport.closeSessionSafely(effectiveStage)
            }
        }
    }

    fun dismissOperationError() {
        if (_operationState.value is OperationState.Failed || _operationState.value is OperationState.Success) {
            _operationState.value = OperationState.Idle
        }
    }

    fun dismissAuthPrompt() {
        cancelActiveOperation(
            stage = _authPrompt.value.error?.stage ?: "AUTH_PROMPT",
            reason = "User cancelled at authorization prompt",
            userInitiated = true
        )
    }

    private fun launchUsbJob(
        stage: String,
        label: String,
        closeOnSuccess: Boolean = false,
        block: suspend (CancellationToken) -> Unit
    ) {
        if (activeJob?.isActive == true) {
            logger.warn("CORE", "Operation already running at stage $activeStage — cancel it first.")
            return
        }
        val attemptId = logger.startAttempt(label)
        val token = CancellationToken()
        activeToken = token
        activeStage = stage
        userCancelledCurrentJob = false
        lastSentBytes = 0L
        lastTotalBytes = 0L
        _lastTransferDetail.value = null
        _operationState.value = OperationState.Running(stage = stage, label = label)

        activeJob = vmScope.launch {
            var completedOk = false
            try {
                block(token)
                completedOk = _operationState.value is OperationState.Success
            } catch (ce: CancellationException) {
                if (!userCancelledCurrentJob) {
                    val frozenNote = if (lastTotalBytes > 0L) {
                        "Cancelled at ${formatByteSize(lastSentBytes)} / ${formatByteSize(lastTotalBytes)}"
                    } else null
                    val reason = ce.message?.takeIf { it.isNotBlank() } ?: "Operation cancelled"
                    val fullReason = if (frozenNote != null) "$reason ($frozenNote)" else reason
                    val cancelErr = MtkError.UserCancelled(atStage = activeStage, reason = fullReason)
                    _lastTransferDetail.value = frozenNote
                    recordFailureSummary(cancelErr, attemptIdOverride = attemptId)
                    _operationState.value = OperationState.Failed(cancelErr)
                    logger.cancel("CORE", "Stage=$activeStage: $fullReason", code = cancelErr.code)
                }
                throw ce
            } finally {
                val shouldClose = closeOnSuccess || !completedOk || !currentCoroutineContext().isActive
                if (shouldClose) {
                    withContext(NonCancellable) {
                        usbTransport.closeSessionSafely(activeStage)
                    }
                }
                if (activeToken === token) {
                    if (_operationState.value is OperationState.Running) {
                        _operationState.value = OperationState.Idle
                    }
                    activeToken = null
                    activeJob = null
                    lastSentBytes = 0L
                    lastTotalBytes = 0L
                }
            }
        }
    }

    private suspend fun ensureConnected(token: CancellationToken, stage: String): Boolean {
        if (usbTransport.isOpen) return true
        activeStage = "USB_PERMISSION"
        _operationState.value = OperationState.Running(
            stage = "USB_PERMISSION",
            label = "Requesting USB permission & opening…"
        )
        return when (val res = usbTransport.requestPermissionAndOpen(stage = stage, cancellationToken = token)) {
            is UsbTransport.UsbOpenResult.Opened -> {
                activeStage = stage
                true
            }
            is UsbTransport.UsbOpenResult.Failed -> {
                token.throwIfCancelled("Cancelled while opening USB device")
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("Cancelled while opening USB device")
                }
                handleMtkError(res.error)
                false
            }
        }
    }

    // --- Monitor Actions ---

    /**
     * Primary armed auto-handshake flow: tap BEFORE plugging in the phone.
     * Fires immediately on ACTION_USB_DEVICE_ATTACHED or getDeviceList() detection for 0E8D:2000 / 0E8D:0003,
     * staying armed across bootloop re-attachments until success, timeout, or user Stop/Cancel.
     */
    fun connectAndHandshake(armedTimeoutMs: Long = appearanceState.value.handshakeTimeout.timeoutMs) {
        val snap = usbSnapshot.value
        val existingMtk = usbTransport.findAttachedMtkDevice()
        if (existingMtk == null && (snap.mode == DeviceMode.FASTBOOT || snap.mode == DeviceMode.FASTBOOTD)) {
            launchUsbJob(stage = "FASTBOOT_GETVAR", label = "Read Fastboot variables", closeOnSuccess = false) { token ->
                if (!ensureConnected(token, "FASTBOOT_GETVAR")) return@launchUsbJob
                when (val vars = fastbootEngine.readStandardVars(token)) {
                    is FastbootEngine.FbResult.Ok -> {
                        updateFastbootVars(vars.value)
                        recordSuccess(
                            stage = "FASTBOOT_GETVAR",
                            title = "Fastboot Ready",
                            message = "Fastboot connected (${vars.value["product"] ?: "unknown"})."
                        )
                    }
                    is FastbootEngine.FbResult.Err -> handleMtkError(vars.error)
                }
            }
            return
        }

        if (_autoHandshakeArmed.value) return
        if (activeJob?.isActive == true) {
            logger.warn("CORE", "Operation already running at stage $activeStage — cancel it first.")
            return
        }

        logger.startAttempt("Wait & Auto-Handshake")
        _autoHandshakeArmed.value = true
        _armedAttachCycle.value = 0
        _armedStatusText.value = "Waiting for 0E8D:2000 / 0E8D:0003…"
        lastHandledAttachEpoch = -1L
        lastArmedDeviceName = null
        armedWaitingPermissionFor = null
        userCancelledCurrentJob = false
        _lastTransferDetail.value = null
        _operationState.value = OperationState.Running(
            stage = "ARMED_WAIT",
            label = "Armed — plug in phone (0E8D:2000 / 0E8D:0003)"
        )
        logger.info("ARM", "Auto-handshake ARMED (window=${armedTimeoutMs / 1000}s). Waiting for 0E8D:2000 or 0E8D:0003…")

        armedTimeoutJob?.cancel()
        armedTimeoutJob = vmScope.launch {
            delay(armedTimeoutMs)
            if (_autoHandshakeArmed.value) {
                val cycles = _armedAttachCycle.value
                disarmAutoHandshake(logReason = "Armed wait window expired after ${armedTimeoutMs / 1000}s ($cycles attach cycle(s)).")
                val err = MtkError.ProtocolError(
                    atStage = "ARMED_WAIT",
                    reason = "Timed out waiting for MediaTek handshake after ${armedTimeoutMs / 1000}s ($cycles attach cycle(s))."
                )
                handleMtkError(err)
            }
        }

        // Fast fallback poll in case a host ROM drops or delays ACTION_USB_DEVICE_ATTACHED
        armedPollJob?.cancel()
        armedPollJob = vmScope.launch(Dispatchers.IO) {
            while (isActive && _autoHandshakeArmed.value) {
                val dev = usbTransport.findAttachedMtkDevice()
                if (dev != null && activeJob?.isActive != true && armedWaitingPermissionFor != dev.deviceName) {
                    val mode = usbTransport.detectMode(dev)
                    val attachMs = usbTransport.currentAttachElapsedMs.takeIf { it > 0L }
                        ?: SystemClock.elapsedRealtime()
                    if (lastArmedDeviceName != dev.deviceName) {
                        handleArmedMtkAttach(dev, mode, attachMs, epoch = SystemClock.elapsedRealtimeNanos())
                    }
                } else if (dev == null) {
                    lastArmedDeviceName = null
                    armedWaitingPermissionFor = null
                }
                delay(100L)
            }
        }

        // Check right now if target is already plugged in
        if (existingMtk != null) {
            val mode = usbTransport.detectMode(existingMtk)
            val attachMs = usbTransport.currentAttachElapsedMs.takeIf { it > 0L }
                ?: SystemClock.elapsedRealtime()
            vmScope.launch(Dispatchers.IO) {
                handleArmedMtkAttach(existingMtk, mode, attachMs, epoch = SystemClock.elapsedRealtimeNanos())
            }
        }
    }

    private fun handleArmedMtkAttach(
        device: UsbDevice,
        mode: DeviceMode,
        attachMs: Long,
        epoch: Long
    ) {
        if (!_autoHandshakeArmed.value) return
        if (epoch == lastHandledAttachEpoch) return
        lastHandledAttachEpoch = epoch
        lastArmedDeviceName = device.deviceName

        // Cancel any previous cycle stuck on a dead handle without disarming
        val prevJob = activeJob
        if (prevJob?.isActive == true) {
            activeToken?.cancel()
            prevJob.cancel()
        }

        val cycle = _armedAttachCycle.value + 1
        _armedAttachCycle.value = cycle
        val vidPid = "${device.vendorId.toHex16()}:${device.productId.toHex16()}"
        if (usbTransport.hasPermission(device)) {
            armedWaitingPermissionFor = null
            _armedStatusText.value = "Cycle #$cycle • Opening $vidPid (${mode.label})…"
            logger.info("ARM", "Cycle #$cycle: $vidPid (${mode.label}) attached WITH permission — opening & sending 0xA0 immediately on Dispatchers.IO.")
            launchArmedOpenAndHandshake(device, mode, attachMs)
        } else {
            armedWaitingPermissionFor = device.deviceName
            _armedStatusText.value = "Cycle #$cycle • Requesting USB permission for $vidPid…"
            logger.info("ARM", "Cycle #$cycle: $vidPid (${mode.label}) attached WITHOUT permission — requesting immediately.")
            val requested = usbTransport.requestPermissionImmediate(device)
            if (!requested) {
                armedWaitingPermissionFor = null
                logger.warn("ARM", "Cycle #$cycle: permission request could not be sent — staying armed for retry.")
            }
        }
    }

    private fun launchArmedOpenAndHandshake(
        device: UsbDevice,
        mode: DeviceMode,
        attachMs: Long
    ) {
        val cycle = _armedAttachCycle.value.coerceAtLeast(1)
        val token = CancellationToken()
        activeToken = token
        activeStage = "PRELOADER_HANDSHAKE"
        _operationState.value = OperationState.Running(
            stage = "PRELOADER_HANDSHAKE",
            label = "Cycle #$cycle: Opening ${mode.label} & sending 0xA0…"
        )

        activeJob = vmScope.launch(Dispatchers.IO) {
            var completedOk = false
            try {
                val openRes = usbTransport.openDeviceDirect(device, stage = "PRELOADER_HANDSHAKE")
                when (openRes) {
                    is UsbTransport.UsbOpenResult.Failed -> {
                        if (!_autoHandshakeArmed.value || userCancelledCurrentJob) return@launch
                        logger.warn(
                            "ARM",
                            "Cycle #$cycle: open failed (${openRes.error.code}: ${openRes.error.detail}) — staying armed for next attach."
                        )
                        _armedStatusText.value = "Cycle #$cycle failed — waiting for re-attach…"
                        _operationState.value = OperationState.Running(
                            stage = "ARMED_WAIT",
                            label = "Armed • waiting for re-attach (last cycle: ${openRes.error.code})"
                        )
                        return@launch
                    }
                    is UsbTransport.UsbOpenResult.Opened -> Unit
                }

                token.throwIfCancelled("Cancelled before handshake TX")
                val hs = mtkProtocol.handshake(
                    overallTimeoutMs = 5_000L,
                    perByteTimeoutMs = 35,
                    attachElapsedMs = attachMs,
                    token = token
                )
                when (hs) {
                    is MtkResult.Err -> {
                        if (!_autoHandshakeArmed.value || userCancelledCurrentJob) return@launch
                        if (hs.error is MtkError.UsbDisconnected) {
                            logger.warn(
                                "ARM",
                                "Cycle #$cycle: detached (stage=${UsbTransport.STAGE_DEVICE_DETACHED}) — staying armed for next bootloop attach."
                            )
                            _armedStatusText.value = "Cycle #$cycle detached — waiting for re-attach…"
                        } else {
                            logger.warn(
                                "ARM",
                                "Cycle #$cycle: ${hs.error.code} (${hs.error.detail}) — staying armed for next attach."
                            )
                            _armedStatusText.value = "Cycle #$cycle retrying — waiting for re-attach…"
                        }
                        _operationState.value = OperationState.Running(
                            stage = "ARMED_WAIT",
                            label = "Armed • waiting for re-attach (cycle #$cycle: ${hs.error.code})"
                        )
                        return@launch
                    }
                    is MtkResult.Ok -> Unit
                }

                // Handshake succeeded! Disarm immediately and read full telemetry.
                disarmAutoHandshake(logReason = null)
                activeStage = "READ_TELEMETRY"
                _operationState.value = OperationState.Running(
                    stage = "READ_TELEMETRY",
                    label = "Reading HW_CODE / TARGET_CONFIG…"
                )
                when (val tel = mtkProtocol.readTelemetry(token)) {
                    is MtkResult.Ok -> {
                        completedOk = true
                        _mtkTelemetry.value = tel.value.copy(isParsedFromText = false)
                        tel.value.chipProfile?.let { profile ->
                            if (profile.bromPayloadAddr != null && _bromPayloadAddrHex.value.isBlank()) {
                                _bromPayloadAddrHex.value = profile.bromPayloadAddr.toHex32()
                            }
                            if (profile.daPayloadAddr != null && _daParams.value.loadAddressHex.isBlank()) {
                                _daParams.update { it.copy(loadAddressHex = profile.daPayloadAddr.toHex32()) }
                            }
                        }
                        val cfg = tel.value.targetConfig
                        if (cfg != null && (cfg.slaEnabled || cfg.daaEnabled)) {
                            logger.warn(
                                "MTK",
                                "Security active: SBC=${cfg.sbcEnabled}, SLA=${cfg.slaEnabled}, DAA=${cfg.daaEnabled}"
                            )
                        }
                        recordSuccess(
                            stage = "READ_TELEMETRY",
                            title = "Handshake OK",
                            message = "Handshake OK (cycle #$cycle) — HW_CODE=${tel.value.hwCode?.toHex16() ?: "N/A"}"
                        )
                    }
                    is MtkResult.Err -> handleMtkError(tel.error)
                }
            } catch (ce: CancellationException) {
                // Cycle interrupted by re-attach or user cancel; only surface if not armed re-attach
                if (userCancelledCurrentJob) {
                    throw ce
                }
            } finally {
                if (!completedOk) {
                    withContext(NonCancellable) {
                        val closeStage = if (usbTransport.isDetached) UsbTransport.STAGE_DEVICE_DETACHED else activeStage
                        usbTransport.closeSessionSafely(closeStage)
                    }
                }
                if (activeToken === token) {
                    activeToken = null
                    activeJob = null
                    lastSentBytes = 0L
                    lastTotalBytes = 0L
                    if (!_autoHandshakeArmed.value && _operationState.value is OperationState.Running) {
                        _operationState.value = OperationState.Idle
                    }
                }
            }
        }
    }

    private fun handleDeviceDetachedEvent(device: UsbDevice, stage: String) {
        lastArmedDeviceName = null
        armedWaitingPermissionFor = null
        val vidPid = "${device.vendorId.toHex16()}:${device.productId.toHex16()}"
        if (_autoHandshakeArmed.value) {
            val cycle = _armedAttachCycle.value
            logger.warn(
                "ARM",
                "Device $vidPid detached (stage=$stage, cycle=#$cycle) — keeping auto-handshake armed for next attach."
            )
            _armedStatusText.value = "Detached ($stage) — waiting for next attach…"
            _operationState.value = OperationState.Running(
                stage = "ARMED_WAIT",
                label = "Armed • waiting for re-attach (last: $stage)"
            )
        } else if (activeJob?.isActive == true) {
            val err = MtkError.UsbDisconnected(
                atStage = stage,
                reason = "Target $vidPid disconnected ($stage)."
            )
            logger.warn("USB", err.detail, code = err.code)
        }
    }

    private fun disarmAutoHandshake(logReason: String?) {
        _autoHandshakeArmed.value = false
        _armedStatusText.value = ""
        armedWaitingPermissionFor = null
        lastArmedDeviceName = null
        armedTimeoutJob?.cancel()
        armedTimeoutJob = null
        armedPollJob?.cancel()
        armedPollJob = null
        if (!logReason.isNullOrBlank()) {
            logger.info("ARM", logReason)
        }
    }

    fun probePreloaderToFastboot() {
        launchUsbJob(stage = "PRELOADER_PROBE", label = "Probe Preloader → Fastboot", closeOnSuccess = true) { token ->
            if (!ensureConnected(token, "PRELOADER_PROBE")) return@launchUsbJob
            when (val res = mtkProtocol.probePreloaderToFastboot(token)) {
                is MtkResult.Ok -> {
                    _mtkTelemetry.update { it.copy(lastProbeResult = res.value) }
                    recordSuccess(
                        stage = "PRELOADER_PROBE",
                        title = "Probe Finished",
                        message = "Preloader probe finished. Check Logs tab."
                    )
                }
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    // --- DA & Payload SAF Picking ---

    fun onDaFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        logger.info("DA", "Inspecting DA: ${picked.name} (${formatByteSize(picked.size)})")
        vmScope.launch(Dispatchers.IO) {
            val result = DaInspector.inspect(
                getApplication<Application>().contentResolver,
                picked.uri,
                picked.name,
                picked.size
            )
            result.fold(
                onSuccess = { info ->
                    _daInspection.value = info
                    info.recommendedProtocol?.let { proto ->
                        _activeDaProtocol.value = proto
                        logger.info("DA", "Auto-selected protocol engine: ${proto.label}")
                    }
                    val firstValid = info.findEntryForHwCode(_mtkTelemetry.value.hwCode)
                        ?: info.entries.firstOrNull { it.valid }
                        ?: info.entries.firstOrNull()
                    if (firstValid != null && firstValid.valid) {
                        _daParams.update {
                            it.copy(
                                selectedEntryIndex = firstValid.index,
                                offsetHex = firstValid.regionOffset.toHex32(),
                                loadAddressHex = firstValid.loadAddress.toHex32(),
                                lengthText = firstValid.regionLength.toString(),
                                sigLenText = "0x%X".format(firstValid.sigLength)
                            )
                        }
                    } else if (info.v6Regions.isNotEmpty()) {
                        val da1 = info.v6Regions.first()
                        _daParams.update {
                            it.copy(
                                selectedEntryIndex = null,
                                offsetHex = da1.offset.toHex32(),
                                loadAddressHex = da1.loadAddress.toHex32(),
                                lengthText = da1.length.toString(),
                                sigLenText = "0x%X".format(da1.sigLength)
                            )
                        }
                    } else {
                        _daParams.update {
                            it.copy(
                                selectedEntryIndex = null,
                                lengthText = minOf(picked.size, 256 * 1024L).toString()
                            )
                        }
                    }
                    logger.info(
                        "DA",
                        "Detected ${info.format.label} | ver=${info.headerVersion} entries=${info.entryCount} v6Regions=${info.v6Regions.size}"
                    )
                    info.warning?.let { logger.warn("DA", it) }
                },
                onFailure = { e ->
                    val err = MtkError.MissingDaFile(
                        reason = e.message ?: "Failed to parse DA file.",
                        atStage = "DA_INSPECT"
                    )
                    handleMtkError(err)
                }
            )
        }
    }

    fun selectDaEntry(index: Int) {
        val entry = _daInspection.value?.entries?.firstOrNull { it.index == index } ?: return
        _daParams.update {
            it.copy(
                selectedEntryIndex = index,
                offsetHex = entry.regionOffset.toHex32(),
                loadAddressHex = entry.loadAddress.toHex32(),
                lengthText = entry.regionLength.toString(),
                sigLenText = "0x%X".format(entry.sigLength)
            )
        }
        logger.info("DA", "Selected DA entry #$index (hw=${entry.hwCode.toHex16()}, addr=${entry.loadAddress.toHex32()})")
    }

    fun updateDaParams(update: (DaManualParams) -> DaManualParams) {
        _daParams.update(update)
    }

    fun onAuthFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _authFile.value = picked
        logger.info("AUTH", "Loaded external .auth: ${picked.name} (${formatByteSize(picked.size)})")
        vmScope.launch(Dispatchers.IO) {
            val bytes = DaInspector.readAllLimited(getApplication<Application>().contentResolver, picked.uri)
            bytes.fold(
                onSuccess = { raw ->
                    authManager.inspectCredential(picked.name, raw).onSuccess {
                        _authInspection.value = it
                        logger.info("AUTH", "${picked.name} SHA-256: ${it.sha256Hex.take(16)}…")
                    }
                },
                onFailure = { logger.warn("AUTH", "Unable to inspect ${picked.name}: ${it.message}") }
            )
        }
        if (_authPrompt.value.visible) {
            _authPrompt.value = AuthPromptState(visible = false)
            requestDaAction(DaActionType.SEND_AUTH)
        }
    }

    fun onCertFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _certFile.value = picked
        logger.info("CERT", "Loaded external cert: ${picked.name} (${formatByteSize(picked.size)})")
        vmScope.launch(Dispatchers.IO) {
            val bytes = DaInspector.readAllLimited(getApplication<Application>().contentResolver, picked.uri)
            bytes.fold(
                onSuccess = { raw ->
                    authManager.inspectCredential(picked.name, raw).onSuccess {
                        _certInspection.value = it
                        logger.info("CERT", "${picked.name} SHA-256: ${it.sha256Hex.take(16)}…")
                    }
                },
                onFailure = { logger.warn("CERT", "Unable to inspect ${picked.name}: ${it.message}") }
            )
        }
    }

    fun onBromPayloadPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _bromPayloadFile.value = picked
        logger.info("PAYLOAD", "Loaded external BROM payload: ${picked.name} (${formatByteSize(picked.size)})")
    }

    fun onPreloaderFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _preloaderFile.value = picked
        logger.info("DA", "Loaded optional Preloader EMI file: ${picked.name} (${formatByteSize(picked.size)})")
    }

    fun clearDaFile() {
        _daInspection.value = null
        _daStorageInfo.value = null
        logger.info("DA", "Cleared selected DA file.")
    }

    fun clearAuthFile() {
        _authFile.value = null
        _authInspection.value = null
        logger.info("AUTH", "Cleared selected AUTH file.")
    }

    fun clearCertFile() {
        _certFile.value = null
        _certInspection.value = null
        logger.info("CERT", "Cleared selected CERT file.")
    }

    fun clearPreloaderFile() {
        _preloaderFile.value = null
        logger.info("DA", "Cleared optional Preloader file.")
    }

    fun updateBromPayloadAddr(hex: String) {
        _bromPayloadAddrHex.value = hex
    }

    // --- Pre-DA Authorization / Action Dialog Flow ---

    fun requestDaAction(action: DaActionType) {
        if (activeJob?.isActive == true) {
            logger.warn("CORE", "Operation already running — cancel it first.")
            return
        }
        if (action == DaActionType.SEND_DA && _daInspection.value == null) {
            handleMtkError(MtkError.MissingDaFile(atStage = "SEND_DA"))
            return
        }
        if (action == DaActionType.SEND_AUTH && _authFile.value == null) {
            handleMtkError(
                MtkError.MissingAuthFile(
                    atStage = "SEND_AUTH",
                    reason = "No .auth file loaded. Select a real external .auth binary via SAF."
                )
            )
            return
        }
        if (action == DaActionType.SEND_CERT && _certFile.value == null) {
            handleMtkError(
                MtkError.MissingAuthFile(
                    atStage = "SEND_CERT",
                    reason = "No cert file loaded. Select a real external cert binary via SAF."
                )
            )
            return
        }

        val snap = usbSnapshot.value
        val tel = _mtkTelemetry.value
        val da = _daInspection.value
        val params = _daParams.value
        val modeBadge = when (snap.mode) {
            DeviceMode.BROM -> "BROM 0E8D:0003"
            DeviceMode.PRELOADER -> "PRELOADER 0E8D:2000"
            else -> snap.mode.label
        }
        val authStatus = when {
            _authFile.value != null -> "${_authFile.value!!.name} (${formatByteSize(_authFile.value!!.size)})"
            _certFile.value != null -> "Cert: ${_certFile.value!!.name}"
            else -> "No .auth file loaded"
        }
        _pendingDaAction.value = PendingDaActionModal(
            action = action,
            modeBadge = modeBadge,
            hwCodeLabel = tel.hwCode?.toHex16() ?: "UNREAD",
            targetConfig = tel.targetConfig,
            daFileName = da?.fileName,
            daFileSizeText = da?.let { formatByteSize(it.fileSize) } ?: "—",
            daVersionText = da?.let { "${it.format.label} (v${it.headerVersion})" } ?: "No DA selected",
            authStatusText = authStatus,
            targetAddressHex = params.loadAddressHex,
            lengthSummary = when (action) {
                DaActionType.SEND_DA -> "offset=${params.offsetHex}, len=${params.lengthText}B, sig=${params.sigLenText}B"
                DaActionType.SEND_AUTH -> _authFile.value?.let { formatByteSize(it.size) } ?: "0 B"
                DaActionType.SEND_CERT -> _certFile.value?.let { formatByteSize(it.size) } ?: "0 B"
                DaActionType.JUMP_DA -> "addr=${params.loadAddressHex}"
            }
        )
    }

    fun confirmPendingDaAction() {
        val pending = _pendingDaAction.value ?: return
        _pendingDaAction.value = null
        logger.info("AUTH", "User confirmed ${pending.action.label} at authorization dialog.")
        when (pending.action) {
            DaActionType.SEND_DA -> executeSendDa()
            DaActionType.SEND_AUTH -> executeSendAuth()
            DaActionType.SEND_CERT -> executeSendCert()
            DaActionType.JUMP_DA -> executeJumpDa()
        }
    }

    fun cancelPendingDaAction() {
        val pending = _pendingDaAction.value
        val stage = pending?.action?.stage ?: "AUTH_PROMPT"
        _pendingDaAction.value = null
        // Must NEVER enter DA upload or signer branch
        cancelActiveOperation(
            stage = stage,
            reason = "User cancelled ${pending?.action?.label ?: "DA action"} at authorization dialog",
            userInitiated = true
        )
    }

    private fun executeSendDa() {
        val da = _daInspection.value
        if (da == null) {
            handleMtkError(MtkError.MissingDaFile(atStage = "SEND_DA"))
            return
        }
        val params = _daParams.value
        val offset = parseFlexibleLong(params.offsetHex) ?: DaInspector.HEADER_SIZE.toLong()
        val loadAddr = parseFlexibleLong(params.loadAddressHex)
            ?: _mtkTelemetry.value.chipProfile?.daPayloadAddr
            ?: run {
                handleMtkError(
                    MtkError.MissingDaFile(
                        "No DA load address set. Select a DA entry from the header or enter a verified load address.",
                        atStage = "SEND_DA"
                    )
                )
                return
            }
        val length = parseFlexibleLong(params.lengthText)?.toInt() ?: 0
        val sigLen = parseFlexibleLong(params.sigLenText)?.toInt() ?: 0

        if (length <= 0) {
            handleMtkError(MtkError.MissingDaFile("Specify a valid DA1 slice length (> 0 bytes).", atStage = "SEND_DA"))
            return
        }

        launchUsbJob(stage = "SEND_DA", label = "SEND_DA (${da.fileName})") { token ->
            val slice = withContext(Dispatchers.IO) {
                DaInspector.readSlice(getApplication<Application>().contentResolver, da.uri, offset, length)
            }.getOrElse { e ->
                handleMtkError(MtkError.MissingDaFile(e.message ?: "Failed reading DA slice.", atStage = "SEND_DA"))
                return@launchUsbJob
            }
            if (!ensureConnected(token, "SEND_DA")) return@launchUsbJob
            lastTotalBytes = slice.size.toLong()
            lastSentBytes = 0L
            when (
                val res = mtkProtocol.sendDa(loadAddr, slice, sigLen, token) { w, t ->
                    lastSentBytes = w
                    lastTotalBytes = t
                    val pct = if (t > 0) w.toFloat() / t else null
                    _operationState.value = OperationState.Running(
                        stage = "SEND_DA",
                        label = "SEND_DA ${formatByteSize(w)} / ${formatByteSize(t)}",
                        progress = pct,
                        detail = "addr=${loadAddr.toHex32()}"
                    )
                }
            ) {
                is MtkResult.Ok -> {
                    recordSuccess(
                        stage = "SEND_DA",
                        title = "SEND_DA Accepted",
                        message = "SEND_DA accepted (checksum=${res.value.toHex16()})."
                    )
                }
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    private fun executeJumpDa() {
        val loadAddr = parseFlexibleLong(_daParams.value.loadAddressHex)
            ?: _mtkTelemetry.value.chipProfile?.daPayloadAddr
            ?: run {
                handleMtkError(
                    MtkError.MissingDaFile(
                        "No DA jump address set. Select a DA entry from the header or enter a verified address.",
                        atStage = "JUMP_DA"
                    )
                )
                return
            }
        launchUsbJob(stage = "JUMP_DA", label = "JUMP_DA @ ${loadAddr.toHex32()}") { token ->
            if (!ensureConnected(token, "JUMP_DA")) return@launchUsbJob
            when (val res = mtkProtocol.jumpDa(loadAddr, token)) {
                is MtkResult.Ok -> recordSuccess(
                    stage = "JUMP_DA",
                    title = "JUMP_DA OK",
                    message = "JUMP_DA OK @ ${loadAddr.toHex32()}."
                )
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    private fun executeSendAuth() {
        val auth = _authFile.value
        if (auth == null) {
            handleMtkError(
                MtkError.MissingAuthFile(
                    atStage = "SEND_AUTH",
                    reason = "No .auth file picked yet. Select a real external .auth file."
                )
            )
            return
        }
        launchUsbJob(stage = "SEND_AUTH", label = "SEND_AUTH (${auth.name})") { token ->
            val bytes = withContext(Dispatchers.IO) {
                DaInspector.readAllLimited(getApplication<Application>().contentResolver, auth.uri)
            }.getOrElse { e ->
                handleMtkError(
                    MtkError.MissingAuthFile(
                        atStage = "SEND_AUTH",
                        reason = e.message ?: "Failed reading .auth file."
                    )
                )
                return@launchUsbJob
            }
            val sha = authManager.sha256Hex(bytes)
            if (!ensureConnected(token, "SEND_AUTH")) return@launchUsbJob
            when (val res = mtkProtocol.sendAuth(bytes, token)) {
                is MtkResult.Ok -> {
                    _authHistory.value = authManager.recordAttempt("SEND_AUTH", auth.name, sha, 0L, true)
                    recordSuccess(
                        stage = "SEND_AUTH",
                        title = "SEND_AUTH Accepted",
                        message = "SEND_AUTH accepted."
                    )
                }
                is MtkResult.Err -> {
                    _authHistory.value = authManager.recordAttempt("SEND_AUTH", auth.name, sha, null, false, res.error.code)
                    handleMtkError(res.error)
                }
            }
        }
    }

    private fun executeSendCert() {
        val cert = _certFile.value
        if (cert == null) {
            handleMtkError(
                MtkError.MissingAuthFile(
                    atStage = "SEND_CERT",
                    reason = "No cert file picked yet."
                )
            )
            return
        }
        launchUsbJob(stage = "SEND_CERT", label = "SEND_CERT (${cert.name})") { token ->
            val bytes = withContext(Dispatchers.IO) {
                DaInspector.readAllLimited(getApplication<Application>().contentResolver, cert.uri)
            }.getOrElse { e ->
                handleMtkError(
                    MtkError.MissingAuthFile(
                        atStage = "SEND_CERT",
                        reason = e.message ?: "Failed reading cert file."
                    )
                )
                return@launchUsbJob
            }
            val sha = authManager.sha256Hex(bytes)
            if (!ensureConnected(token, "SEND_CERT")) return@launchUsbJob
            when (val res = mtkProtocol.sendCert(bytes, token)) {
                is MtkResult.Ok -> {
                    _authHistory.value = authManager.recordAttempt("SEND_CERT", cert.name, sha, 0L, true)
                    recordSuccess(
                        stage = "SEND_CERT",
                        title = "SEND_CERT Accepted",
                        message = "SEND_CERT accepted."
                    )
                }
                is MtkResult.Err -> {
                    _authHistory.value = authManager.recordAttempt("SEND_CERT", cert.name, sha, null, false, res.error.code)
                    handleMtkError(res.error)
                }
            }
        }
    }

    /**
     * Explicit signing hook: ONLY emits MtkError.NoSignerAvailable when reached with zero signer
     * configured AND the user did NOT cancel. Never used as a generic fallback.
     */
    fun invokeExplicitSigningHook(stage: String) {
        if (userCancelledCurrentJob || activeToken?.isCancelled == true) {
            return
        }
        handleMtkError(MtkError.NoSignerAvailable(atStage = stage))
    }

    fun executeUploadBromPayload() {
        val payload = _bromPayloadFile.value
        if (payload == null) {
            handleMtkError(
                MtkError.MissingDaFile("Select an external BROM payload (.bin) first.", atStage = "BROM_PAYLOAD")
            )
            return
        }
        val addr = parseFlexibleLong(_bromPayloadAddrHex.value)
            ?: _mtkTelemetry.value.chipProfile?.bromPayloadAddr
            ?: run {
                handleMtkError(
                    MtkError.MissingDaFile(
                        "No BROM payload load address available for this SoC. Import a verified chip_profiles.json or enter the address manually.",
                        atStage = "BROM_PAYLOAD"
                    )
                )
                return
            }
        launchUsbJob(stage = "BROM_PAYLOAD", label = "Upload BROM Payload") { token ->
            val bytes = withContext(Dispatchers.IO) {
                DaInspector.readAllLimited(
                    getApplication<Application>().contentResolver,
                    payload.uri,
                    maxBytes = 4 * 1024 * 1024
                )
            }.getOrElse { e ->
                handleMtkError(
                    MtkError.MissingDaFile(e.message ?: "Failed reading payload file.", atStage = "BROM_PAYLOAD")
                )
                return@launchUsbJob
            }
            if (!ensureConnected(token, "BROM_PAYLOAD")) return@launchUsbJob
            lastTotalBytes = bytes.size.toLong()
            lastSentBytes = 0L
            when (
                val res = xflashProtocol.uploadBromPayload(mtkProtocol, addr, bytes, token) { w, t ->
                    lastSentBytes = w
                    lastTotalBytes = t
                    _operationState.value = OperationState.Running(
                        stage = "BROM_PAYLOAD",
                        label = "Uploading payload ${formatByteSize(w)} / ${formatByteSize(t)}",
                        progress = if (t > 0) w.toFloat() / t else null,
                        detail = "addr=${addr.toHex32()}"
                    )
                }
            ) {
                is MtkResult.Ok -> recordSuccess(
                    stage = "BROM_PAYLOAD",
                    title = "Payload Uploaded",
                    message = "BROM payload uploaded (cksum=${res.value.toHex16()})."
                )
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    fun importXFlashJson(json: String): Result<XFlashCommandMap> {
        val parsed = XFlashCommandMap.fromJson(json)
        parsed.fold(
            onSuccess = { map ->
                _xflashMap.value = map
                prefs.edit().putString("xflash_map_json", map.toJson()).apply()
                logger.info("XFLASH", "Imported verified XFlash command map.")
            },
            onFailure = { e ->
                logger.error("XFLASH", "Failed to parse XFlash JSON: ${e.message}")
            }
        )
        return parsed
    }

    fun exportXFlashJson(): String = _xflashMap.value.toJson()

    fun resetXFlashMap() {
        val defaults = XFlashCommandMap()
        _xflashMap.value = defaults
        prefs.edit().remove("xflash_map_json").apply()
        logger.info("XFLASH", "Reset XFlash command map to safe defaults (only CMD_WRITE_DATA set).")
    }

    private fun loadSavedXFlashMap(): XFlashCommandMap {
        val saved = prefs.getString("xflash_map_json", null) ?: return XFlashCommandMap()
        return XFlashCommandMap.fromJson(saved).getOrDefault(XFlashCommandMap())
    }

    fun importXmlV6Schema(json: String): Result<XmlV6Schema> {
        val parsed = XmlV6Schema.fromJson(json)
        parsed.fold(
            onSuccess = { schema ->
                _xmlV6Schema.value = schema
                prefs.edit().putString("xml_v6_schema_json", schema.toJson()).apply()
                logger.info("XML_V6", "Imported XML V6 schema (${schema.configuredCount().first}/${schema.configuredCount().second} configured).")
            },
            onFailure = { e ->
                logger.error("XML_V6", "Failed to parse XML V6 schema JSON: ${e.message}")
            }
        )
        return parsed
    }

    fun exportXmlV6Schema(): String = _xmlV6Schema.value.toJson()

    fun resetXmlV6Schema() {
        val defaults = XmlV6Schema()
        _xmlV6Schema.value = defaults
        prefs.edit().remove("xml_v6_schema_json").apply()
        logger.info("XML_V6", "Reset XML V6 schema to safe empty template (all commands UNSET).")
    }

    private fun loadSavedXmlV6Schema(): XmlV6Schema {
        val saved = prefs.getString("xml_v6_schema_json", null) ?: return XmlV6Schema()
        return XmlV6Schema.fromJson(saved).getOrDefault(XmlV6Schema())
    }

    fun clearAuthHistory() {
        authManager.clearHistory()
        _authHistory.value = emptyList()
        logger.info("AUTH", "Cleared authorization diagnostics history.")
    }

    fun queryActiveDaInfo() {
        val session = activeDaSession
        launchUsbJob(stage = "DA_INFO", label = "Query DA Info (${session.protocolType.label})") { token ->
            if (!ensureConnected(token, "DA_INFO")) return@launchUsbJob
            when (val res = session.queryDeviceInfo(token)) {
                is MtkResult.Ok -> {
                    _daStorageInfo.value = res.value
                    recordSuccess(
                        stage = "DA_INFO",
                        title = "${session.protocolType.label} Info Read",
                        message = res.value.rawSummary.ifBlank { res.value.storageType }
                    )
                }
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    fun sendOptionalEmiViaDa() {
        val preloader = _preloaderFile.value
        if (preloader == null) {
            handleMtkError(
                MtkError.MissingDaFile(
                    reason = "Select an optional Preloader/EMI binary first.",
                    atStage = "DA_EMI"
                )
            )
            return
        }
        val session = activeDaSession
        launchUsbJob(stage = "DA_EMI", label = "Init EMI (${preloader.name})") { token ->
            val bytes = withContext(Dispatchers.IO) {
                DaInspector.readAllLimited(getApplication<Application>().contentResolver, preloader.uri)
            }.getOrElse { e ->
                handleMtkError(MtkError.MissingDaFile(reason = e.message ?: "Failed reading EMI file.", atStage = "DA_EMI"))
                return@launchUsbJob
            }
            if (!ensureConnected(token, "DA_EMI")) return@launchUsbJob
            when (val res = session.sendEmi(bytes, token)) {
                is MtkResult.Ok -> recordSuccess("DA_EMI", "EMI Initialized", "EMI sent via ${session.protocolType.label}.")
                is MtkResult.Err -> handleMtkError(res.error)
            }
        }
    }

    suspend fun requestManualSlaResponse(context: SlaChallengeContext): ByteArray? {
        val deferred = CompletableDeferred<ByteArray?>()
        pendingSlaDeferred = deferred
        _slaChallengeError.value = null
        _slaChallengePrompt.value = context
        return try {
            deferred.await()
        } finally {
            if (pendingSlaDeferred === deferred) pendingSlaDeferred = null
            _slaChallengePrompt.value = null
            _slaChallengeError.value = null
        }
    }

    fun submitSlaSignedBytes(bytes: ByteArray) {
        val ctx = _slaChallengePrompt.value ?: return
        val valid = ManualHexSlaSigner.validateBinaryBytes(bytes, ctx.expectedResponseLength)
        valid.fold(
            onSuccess = {
                _slaChallengeError.value = null
                pendingSlaDeferred?.complete(it)
            },
            onFailure = { err ->
                _slaChallengeError.value = err.message ?: "Invalid SLA response bytes."
            }
        )
    }

    fun onSignedSlaBinPicked(uri: Uri) {
        vmScope.launch(Dispatchers.IO) {
            val res = DaInspector.readAllLimited(getApplication<Application>().contentResolver, uri, maxBytes = 64 * 1024)
            res.fold(
                onSuccess = { bytes ->
                    withContext(Dispatchers.Main.immediate) { submitSlaSignedBytes(bytes) }
                },
                onFailure = { err ->
                    _slaChallengeError.value = err.message ?: "Unable to read signed SLA .bin file."
                }
            )
        }
    }

    fun cancelSlaChallenge() {
        _slaChallengeError.value = null
        pendingSlaDeferred?.complete(null)
        _slaChallengePrompt.value = null
        logger.cancel("SLA_CHALLENGE", "User cancelled SLA challenge prompt.")
    }

    // --- Fastboot Actions ---

    fun onImagePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        logger.info("FB", "Inspecting image: ${picked.name} (${formatByteSize(picked.size)})")
        _fastbootState.update { it.copy(pickedImage = picked, sparseInfo = null, imageMagic = null) }
        vmScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val magic = StorageManagerHelper.detectHeaderMagic(resolver, picked.uri, picked.name)
            _fastbootState.update { it.copy(imageMagic = magic) }
            StorageManagerHelper.saveRecentFile(
                getApplication(),
                RecentFileRecord(
                    name = picked.name,
                    path = picked.uri.path ?: picked.name,
                    uriString = picked.uri.toString(),
                    sizeBytes = picked.size,
                    magicBadge = magic.badge,
                    lastUsedMs = System.currentTimeMillis()
                )
            )
            _recentFiles.value = StorageManagerHelper.loadRecentFiles(getApplication())

            val res = SparseImageParser.inspect(
                resolver,
                picked.uri,
                picked.name,
                picked.size
            )
            res.fold(
                onSuccess = { info ->
                    _fastbootState.update { it.copy(sparseInfo = info) }
                    logger.info(
                        "FB",
                        "Image format: ${info.format.label} | magic=${magic.badge} | file=${formatByteSize(info.fileSize)} expanded=${formatByteSize(info.expandedSize)} | ${info.validationNote}"
                    )
                },
                onFailure = { e ->
                    logger.error("FB", "Image inspection error: ${e.message}", code = "INVALID_IMAGE_OR_SPARSE")
                }
            )
        }
    }

    fun onScatterPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        vmScope.launch(Dispatchers.IO) {
            val snippet = try {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(16 * 1024)
                    val n = stream.read(buf)
                    if (n > 0) buf.copyOf(n).toString(Charsets.UTF_8) else ""
                } ?: ""
            } catch (e: IOException) {
                logger.warn("SCATTER", "Failed reading scatter preview: ${e.message}")
                ""
            } catch (e: SecurityException) {
                logger.warn("SCATTER", "Permission denied reading scatter: ${e.message}")
                ""
            }
            val lines = snippet.lines()
            val partCount = lines.count {
                it.contains("partition_name", ignoreCase = true) || it.contains("name=\"", ignoreCase = true)
            }
            val summary = "${picked.name} (${formatByteSize(picked.size)}) — ~$partCount partition entries detected"
            _fastbootState.update { it.copy(pickedScatter = picked, scatterSummary = summary) }
            logger.info("SCATTER", "Loaded scatter: $summary")
        }
    }

    fun setBasePartition(name: String) {
        _fastbootState.update { it.copy(selectedBasePartition = name, useCustomPartition = false) }
    }

    fun setSlotSuffix(suffix: String) {
        _fastbootState.update { it.copy(selectedSlot = suffix, useCustomPartition = false) }
    }

    fun setCustomPartition(name: String) {
        _fastbootState.update { it.copy(customPartition = name, useCustomPartition = name.isNotBlank()) }
    }

    fun setVbmetaDisableVerityNote(enabled: Boolean) {
        _fastbootState.update { it.copy(vbmetaDisableVerityNote = enabled) }
        if (enabled) {
            logger.warn(
                "FB",
                "Note: Raw Fastboot USB flash sends the image file as-is. To disable dm-verity/verification on vbmeta, patch flags (byte 0x7B = 0x03) before flashing or use host fastboot --disable-verity --disable-verification."
            )
        }
    }

    fun setDataSafeMode(enabled: Boolean) {
        _fastbootState.update { it.copy(dataSafeMode = enabled) }
        logger.info(
            "SAFE",
            if (enabled) "Data-Safe Mode ENABLED — flashing restricted to boot / vendor_boot / recovery / vbmeta."
            else "Data-Safe Mode toggled OFF — protected partitions still require typed confirmation."
        )
    }

    fun setAdvancedUnlocked(unlocked: Boolean) {
        _fastbootState.update { it.copy(advancedUnlocked = unlocked) }
        logger.warn(
            "SAFE",
            if (unlocked) "Advanced destructive controls unlocked by user — double-check encryption & ROM risks."
            else "Advanced destructive controls locked."
        )
    }

    fun readFastbootVars() {
        launchUsbJob(stage = "FASTBOOT_GETVAR", label = "Read Fastboot getvar:all") { token ->
            if (!ensureConnected(token, "FASTBOOT_GETVAR")) return@launchUsbJob
            when (val res = fastbootEngine.readStandardVars(token)) {
                is FastbootEngine.FbResult.Ok -> {
                    updateFastbootVars(res.value)
                    recordSuccess(
                        stage = "FASTBOOT_GETVAR",
                        title = "getvar:all OK",
                        message = "Loaded ${res.value.size} Fastboot variable(s)."
                    )
                }
                is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
            }
        }
    }

    private fun updateFastbootVars(vars: Map<String, String>) {
        val parsed = FastbootGetvarParser.fromMap(vars)
        _fastbootState.update {
            it.copy(
                vars = parsed.vars,
                discoveredPartitions = parsed.discoveredPartitions,
                maxDownloadSizeBytes = parsed.maxDownloadSizeBytes
            )
        }
        if (parsed.vars.isNotEmpty()) {
            _bootControlState.value = fastbootEngine.buildBootControlFromVars(parsed.vars, logger.nowTimeText())
            if (parsed.vars.containsKey("is-userspace")) {
                usbTransport.updateFastbootUserspace(parsed.isUserspace)
            }
        }
    }

    /**
     * Switches to and opens the requested USB device from the top-bar Device Sheet,
     * requesting permission if needed.
     */
    fun selectUsbDevice(deviceName: String) {
        launchUsbJob(stage = "DEVICE_SWITCH", label = "Connect USB Device") { token ->
            when (val res = usbTransport.selectAndOpenDevice(deviceName, cancellationToken = token)) {
                is UsbTransport.UsbOpenResult.Opened -> {
                    val mode = res.snapshot.mode
                    recordSuccess(
                        stage = "DEVICE_SWITCH",
                        title = "Connected",
                        message = "${ModeCapability.shortModeName(mode)} (${res.snapshot.vendorId.toHex16()}:${res.snapshot.productId.toHex16()})"
                    )
                }
                is UsbTransport.UsbOpenResult.Failed -> handleMtkError(res.error)
            }
        }
    }

    /**
     * Mode-aware unified Read Info entry point for the Device screen.
     */
    fun executeUnifiedReadInfo() {
        val mode = usbSnapshot.value.mode
        when {
            mode.isFastbootFamily -> readFastbootVars()
            mode.isMtkMode -> {
                if (_daStorageInfo.value != null) {
                    queryActiveDaInfo()
                } else {
                    connectAndHandshake()
                }
            }
            mode.isAdbFamily -> {
                val dev = usbTransport.findAttachedAdbDevice()
                if (dev == null) {
                    logger.warn("ADB", "No ADB device attached.")
                    return
                }
                if (mode == DeviceMode.ADB_SIDELOAD) {
                    val msg = "Sideload active — shell disabled. Ready for .zip streaming."
                    _adbDeviceInfo.value = AdbDeviceInfo(banner = "sideload::")
                    logger.info("ADB", msg)
                    appendTerminal(TerminalLineKind.INFO, msg)
                    return
                }
                if (activeJob?.isActive == true) {
                    logger.warn("ADB", "Busy — cancel active operation first.")
                    return
                }
                val token = CancellationToken()
                activeToken = token
                activeJob = vmScope.launch {
                    try {
                        adbProtocol.withSession(dev, token) { adb ->
                            val banner = (adb.state.value as? AdbSessionState.Connected)?.banner.orEmpty()
                            val connectedMode = (adb.state.value as? AdbSessionState.Connected)?.mode
                            if (connectedMode == DeviceMode.ADB_SIDELOAD) {
                                _adbDeviceInfo.value = AdbDeviceInfo(banner = banner)
                                "SIDELOAD_BANNER:$banner"
                            } else {
                                val raw = adb.shell(AdbDeviceInfo.READ_INFO_SHELL_CMD, token)
                                val info = AdbDeviceInfo.parseGetpropSnapshot(raw, banner)
                                _adbDeviceInfo.value = info
                                raw.ifBlank { banner }
                            }
                        }.fold(
                            onSuccess = { snapshot ->
                                if (snapshot.startsWith("SIDELOAD_BANNER:")) {
                                    val msg = "Sideload mode (${snapshot.removePrefix("SIDELOAD_BANNER:")}) — shell unavailable."
                                    logger.info("ADB", msg)
                                    appendTerminal(TerminalLineKind.INFO, msg)
                                } else {
                                    logger.info("ADB", "Read Info snapshot:\n$snapshot")
                                    appendTerminal(TerminalLineKind.OKAY, "ADB Read Info:\n$snapshot")
                                }
                            },
                            onFailure = { err ->
                                logger.error("ADB", "Read Info failed: ${err.message}")
                                appendTerminal(TerminalLineKind.FAIL, "ADB Read Info failed: ${err.message}")
                            }
                        )
                    } finally {
                        activeToken = null
                        activeJob = null
                    }
                }
            }
            else -> {
                rescanUsb()
                logger.info("USB", "No supported device attached for Read Info.")
            }
        }
    }

    /**
     * Mode-aware unified 5-target Reboot entry point powered by [ModeCapability].
     */
    fun executeUnifiedReboot(target: RebootTarget) {
        val mode = usbSnapshot.value.mode
        val hasDa = _daStorageInfo.value != null
        val adbDev = usbTransport.findAttachedAdbDevice()
        val adbWired = mode.isAdbFamily && adbDev != null
        val spec = ModeCapability.evaluateRebootTargets(
            mode = mode,
            hasActiveDaSession = hasDa,
            adbShellWired = adbWired
        ).firstOrNull { it.target == target } ?: return

        if (!spec.supported) {
            logger.warn("REBOOT", "${spec.label} unavailable in ${ModeCapability.shortModeName(mode)}: ${spec.disabledTag}")
            return
        }

        when {
            mode.isFastbootFamily -> rebootFastboot(spec.wireCommand)
            mode.isMtkMode -> {
                val isReboot = target == RebootTarget.SYSTEM
                val session = activeDaSession
                launchUsbJob(stage = "DA_REBOOT", label = spec.label, closeOnSuccess = true) { token ->
                    if (!ensureConnected(token, "DA_REBOOT")) return@launchUsbJob
                    when (val res = session.rebootOrShutdown(reboot = isReboot, token = token)) {
                        is MtkResult.Ok -> recordSuccess(
                            stage = "DA_REBOOT",
                            title = spec.label,
                            message = if (isReboot) "DA reboot sent." else "DA power off sent."
                        )
                        is MtkResult.Err -> handleMtkError(res.error)
                    }
                }
            }
            mode.isAdbFamily -> {
                if (spec.wireCommand == "shell_poweroff") {
                    executeTerminalCommand("adb poweroff")
                } else {
                    val cmd = if (spec.wireCommand.isBlank()) "adb reboot" else "adb reboot ${spec.wireCommand}"
                    executeTerminalCommand(cmd)
                }
            }
        }
    }

    fun hasAttachedAdbDevice(): Boolean = usbTransport.findAttachedAdbDevice() != null

    fun rebootToRecoveryForSideload() {
        val mode = usbSnapshot.value.mode
        when {
            mode.isFastbootFamily -> rebootFastboot("reboot-recovery")
            mode == DeviceMode.ADB || mode == DeviceMode.ADB_RECOVERY -> executeTerminalCommand("adb reboot recovery")
            else -> logger.warn("SIDELOAD", "Reboot to Recovery requires ADB or Fastboot connection.")
        }
    }

    fun saveQuickSnippet(snippet: QuickSnippet) {
        val current = _quickSnippets.value
        val existingIdx = current.indexOfFirst { it.id == snippet.id }
        val updated = if (existingIdx >= 0) {
            current.toMutableList().apply { this[existingIdx] = snippet }
        } else {
            current + snippet
        }
        _quickSnippets.value = updated
        quickSnippetsStore.save(updated)
    }

    fun deleteQuickSnippet(id: String) {
        val updated = _quickSnippets.value.filterNot { it.id == id }
        _quickSnippets.value = updated
        quickSnippetsStore.save(updated)
    }

    fun resetQuickSnippets() {
        val defaults = QuickSnippets.defaultStarters()
        _quickSnippets.value = defaults
        quickSnippetsStore.save(defaults)
    }

    // --- Scatter Tool Actions ---

    fun onScatterTreePicked(treeUri: Uri) {
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Transient permission still valid for current session
        }
        _scatterState.update { it.copy(isLoading = true, loadError = null) }
        vmScope.launch(Dispatchers.IO) {
            val res = ScatterParser.parseFromFolderTree(getApplication<Application>().contentResolver, treeUri)
            res.fold(
                onSuccess = { parsed ->
                    _scatterState.update {
                        it.copy(
                            result = parsed,
                            isLoading = false,
                            loadError = null,
                            activeFilter = ScatterFilter.FOUND_ONLY,
                            selectedPartitions = emptySet(),
                            reviewSheetVisible = false
                        )
                    }
                    _fastbootState.update {
                        it.copy(scatterSummary = "${parsed.identity.scatterFileName} — ${parsed.summaryChipText}")
                    }
                    logger.info(
                        "SCATTER",
                        "Parsed ${parsed.identity.platform} / ${parsed.identity.project} (${parsed.summaryChipText})"
                    )
                },
                onFailure = { e ->
                    val msg = e.message ?: "Failed scanning scatter folder."
                    _scatterState.update { it.copy(isLoading = false, loadError = msg) }
                    logger.error("SCATTER", msg)
                }
            )
        }
    }

    fun onScatterFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _scatterState.update { it.copy(isLoading = true, loadError = null) }
        vmScope.launch(Dispatchers.IO) {
            val res = ScatterParser.parseSingleFile(
                getApplication<Application>().contentResolver,
                uri,
                picked.name
            )
            res.fold(
                onSuccess = { parsed ->
                    _scatterState.update {
                        it.copy(
                            result = parsed,
                            isLoading = false,
                            loadError = null,
                            activeFilter = ScatterFilter.ALL,
                            selectedPartitions = emptySet(),
                            reviewSheetVisible = false
                        )
                    }
                    _fastbootState.update {
                        it.copy(
                            pickedScatter = picked,
                            scatterSummary = "${picked.name} — ${parsed.partitions.size} partition(s)"
                        )
                    }
                    logger.info(
                        "SCATTER",
                        "Loaded scatter ${picked.name}: ${parsed.identity.platform} / ${parsed.partitions.size} partition(s). Use Folder picker to match sibling .img files."
                    )
                },
                onFailure = { e ->
                    val msg = e.message ?: "Failed parsing scatter file."
                    _scatterState.update { it.copy(isLoading = false, loadError = msg) }
                    logger.error("SCATTER", msg)
                }
            )
        }
    }

    fun setScatterMode(mode: ScatterFlashMode) {
        if (mode == ScatterFlashMode.FIRMWARE_UPGRADE && !_scatterState.value.firmwareUpgradeUnlocked) {
            logger.warn("SAFE", "Firmware Upgrade is locked — enable the caution toggle first.")
            return
        }
        _scatterState.update { it.copy(flashMode = mode) }
    }

    fun setFirmwareUpgradeUnlocked(unlocked: Boolean) {
        _scatterState.update {
            it.copy(
                firmwareUpgradeUnlocked = unlocked,
                flashMode = if (!unlocked) ScatterFlashMode.DOWNLOAD_ONLY else it.flashMode
            )
        }
    }

    fun setScatterFilter(filter: ScatterFilter) {
        _scatterState.update { it.copy(activeFilter = filter) }
    }

    fun setScatterSearch(query: String) {
        _scatterState.update { it.copy(searchQuery = query) }
    }

    fun toggleScatterPartition(name: String) {
        val part = _scatterState.value.allPartitions.firstOrNull { it.name == name } ?: return
        if (part.tier == SafetyTier.RED) {
            logger.warn("SAFE", "Blocked selection of RED critical partition '${part.name}'.")
            _protectedModal.value = ProtectedPartitionModalState(
                partition = part.name,
                actionLabel = "Unlock ${part.name} (RED)",
                isErase = false
            )
            return
        }
        if (!part.isDownload) {
            logger.warn("SCATTER", "Skipping '${part.name}': scatter marks is_download: false.")
            return
        }
        if (!part.isFound || part.exceedsSlot) {
            logger.warn("SCATTER", "Cannot select '${part.name}': image missing or exceeds slot size.")
            return
        }
        _scatterState.update { st ->
            val next = if (name in st.selectedPartitions) {
                st.selectedPartitions - name
            } else {
                st.selectedPartitions + name
            }
            st.copy(selectedPartitions = next)
        }
    }

    fun selectRecommendedScatter() {
        val recommended = _scatterState.value.allPartitions
            .filter { p -> p.isDownload && p.tier == SafetyTier.GREEN && p.isFound && p.fitsSlot && !FastbootEngine.isProtectedPartition(p.name) }
            .map { it.name }
            .toSet()
        _scatterState.update { it.copy(selectedPartitions = recommended) }
        logger.info("SCATTER", "Selected ${recommended.size} GREEN rescue-safe partition(s) (YELLOW/RED/non-download excluded).")
    }

    fun clearScatterSelection() {
        _scatterState.update { it.copy(selectedPartitions = emptySet()) }
    }

    fun requestScatterReview() {
        if (_scatterState.value.selectedCount == 0) return
        _scatterState.update { it.copy(reviewSheetVisible = true) }
    }

    fun dismissScatterReview() {
        _scatterState.update { it.copy(reviewSheetVisible = false) }
    }

    fun confirmScatterReviewAndFlash() {
        val st = _scatterState.value
        val targets = st.selectedPartitionObjects.filter { it.isFound && it.fitsSlot }
        _scatterState.update { it.copy(reviewSheetVisible = false) }
        if (targets.isEmpty()) return

        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            handleMtkError(
                MtkError.FastbootProtocolError(
                    command = "scatter_flash",
                    deviceMessage = "Device is in ${snap.mode.label} mode. Connect in Fastboot/fastbootd to flash scatter images safely, or complete DA setup first.",
                    atStage = "SCATTER_FLASH"
                )
            )
            return
        }

        launchUsbJob(stage = "SCATTER_FLASH", label = "Scatter Flash (${targets.size} partition(s))") { token ->
            if (!ensureConnected(token, "SCATTER_FLASH")) return@launchUsbJob
            val resolver = getApplication<Application>().contentResolver
            for ((idx, part) in targets.withIndex()) {
                token.throwIfCancelled("Cancelled before flashing ${part.name}")
                val uri = part.localUri ?: continue
                val size = part.localSizeBytes ?: continue
                lastTotalBytes = size
                lastSentBytes = 0L
                val maxDl = _fastbootState.value.maxDownloadSizeBytes ?: 0L
                val res = fastbootEngine.downloadAndFlashSmart(
                    context = getApplication(),
                    resolver = resolver,
                    imageUri = uri,
                    imageSize = size,
                    partition = part.name,
                    maxDownloadSize = maxDl,
                    token = token
                ) { p ->
                    lastSentBytes = p.sentBytes
                    lastTotalBytes = p.totalBytes
                    _fastbootState.update { it.copy(progress = p) }
                    val pct = if (p.totalBytes > 0) p.sentBytes.toFloat() / p.totalBytes else null
                    _operationState.value = OperationState.Running(
                        stage = "SCATTER_FLASH",
                        label = "[${idx + 1}/${targets.size}] ${part.name}: ${p.phase}",
                        progress = pct,
                        detail = "${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)}"
                    )
                }
                if (res is FastbootEngine.FbResult.Err) {
                    handleMtkError(res.error)
                    return@launchUsbJob
                }
            }
            recordSuccess(
                stage = "SCATTER_FLASH",
                title = "Scatter Flash Complete",
                message = "Flashed ${targets.size} partition(s) cleanly (userdata / metadata / preloader untouched)."
            )
        }
    }

    // --- Dual-Transport A/B Slot Manager ---

    fun refreshBootControl() {
        val mode = usbSnapshot.value.mode
        if (mode == DeviceMode.FASTBOOT || mode == DeviceMode.FASTBOOTD) {
            launchUsbJob(stage = "FASTBOOT_SLOT", label = "Read A/B BootControl") { token ->
                if (!ensureConnected(token, "FASTBOOT_SLOT")) return@launchUsbJob
                when (val res = fastbootEngine.readAbSlotStatus(token, logger.nowTimeText())) {
                    is FastbootEngine.FbResult.Ok -> {
                        _bootControlState.value = res.value
                        recordSuccess(
                            stage = "FASTBOOT_SLOT",
                            title = "A/B Status Updated",
                            message = "Current slot: ${res.value.currentSlotSuffix} (count=${res.value.slotCount})."
                        )
                    }
                    is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
                }
            }
        } else {
            _bootControlState.update {
                it.copy(
                    infoMessage = if (mode == DeviceMode.DISCONNECTED) {
                        "Connect in Fastboot for live getvar slot data, or start a DA session for BootControl (0x800)."
                    } else {
                        "Currently in ${mode.label}. BootControl metadata at Offset 0x800 requires an active DA session, or switch to Fastboot."
                    }
                )
            }
            logger.info("SLOT", "A/B refresh skipped: mode=${mode.label} (needs FASTBOOT or active DA session).")
        }
    }

    fun setSlotActive(slot: String) {
        val clean = slot.trim().lowercase(Locale.US).removePrefix("_")
        launchUsbJob(stage = "FASTBOOT_SLOT", label = "Set Active Slot ${clean.uppercase(Locale.US)}") { token ->
            if (!ensureConnected(token, "FASTBOOT_SLOT")) return@launchUsbJob
            val mode = usbTransport.currentMode
            if (mode != DeviceMode.FASTBOOT && mode != DeviceMode.FASTBOOTD) {
                handleMtkError(
                    MtkError.FastbootProtocolError(
                        command = "set_active:$clean",
                        deviceMessage = "Slot switching requires Fastboot/fastbootd or an active DA session.",
                        atStage = "FASTBOOT_SLOT"
                    )
                )
                return@launchUsbJob
            }
            when (val res = fastbootEngine.setActiveSlot(clean, token, logger.nowTimeText())) {
                is FastbootEngine.FbResult.Ok -> {
                    _bootControlState.value = res.value
                    recordSuccess(
                        stage = "FASTBOOT_SLOT",
                        title = "Slot ${clean.uppercase(Locale.US)} Active",
                        message = res.value.infoMessage
                    )
                }
                is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
            }
        }
    }

    // --- Storage / All Files Access & In-App Browser ---

    fun refreshAllFilesAccess() {
        val granted = StorageManagerHelper.hasAllFilesAccess(getApplication())
        _hasAllFilesAccess.value = granted
        if (granted) {
            val cwdFile = File(_terminalCwd.value)
            if (!cwdFile.exists() || !cwdFile.canRead()) {
                _terminalCwd.value = StorageManagerHelper.downloadsDir().absolutePath
            }
        }
        _recentFiles.value = StorageManagerHelper.loadRecentFiles(getApplication())
    }

    fun openFileBrowser(target: FileBrowserTarget) {
        refreshAllFilesAccess()
        _fileBrowserTarget.value = target
    }

    fun closeFileBrowser() {
        _fileBrowserTarget.value = FileBrowserTarget.NONE
    }

    fun onBrowserFilePicked(entry: BrowserFileEntry): String? {
        val target = _fileBrowserTarget.value
        _fileBrowserTarget.value = FileBrowserTarget.NONE
        val uri = entry.uriString?.let { Uri.parse(it) } ?: Uri.fromFile(File(entry.path))
        val magicBadge = entry.magic?.badge ?: StorageManagerHelper.detectHeaderMagic(File(entry.path)).badge
        StorageManagerHelper.saveRecentFile(
            getApplication(),
            RecentFileRecord(
                name = entry.name,
                path = entry.path,
                uriString = uri.toString(),
                sizeBytes = entry.sizeBytes,
                magicBadge = magicBadge,
                lastUsedMs = System.currentTimeMillis()
            )
        )
        _recentFiles.value = StorageManagerHelper.loadRecentFiles(getApplication())

        return when (target) {
            FileBrowserTarget.TERMINAL -> {
                attachTerminalEntry(entry, uri, magicBadge)
                FastbootCommandParser.quoteIfNeeded(entry.name)
            }
            FileBrowserTarget.FLASH_IMAGE -> {
                onImagePicked(uri)
                null
            }
            FileBrowserTarget.DA_BIN -> {
                onDaFilePicked(uri)
                null
            }
            FileBrowserTarget.AUTH_FILE -> {
                onAuthFilePicked(uri)
                null
            }
            FileBrowserTarget.SCATTER_FILE -> {
                onScatterFilePicked(uri)
                null
            }
            FileBrowserTarget.GSI_IMAGE -> {
                onGsiImagePicked(uri)
                null
            }
            FileBrowserTarget.ROM_VBMETA -> {
                onRomVbmetaPicked(uri)
                null
            }
            FileBrowserTarget.ROM_ZIP -> {
                onRomZipPicked(uri)
                null
            }
            FileBrowserTarget.ADB_PUSH_FILE -> {
                pushFileToRemote(File(entry.path), _targetFilesPath.value)
                null
            }
            FileBrowserTarget.ADB_SIDELOAD_ZIP -> {
                _adbSideloadFile.value = PickedFile(uri, entry.name, entry.sizeBytes)
                null
            }
            FileBrowserTarget.ROOT_STOCK_IMAGE -> {
                vmScope.launch {
                    RootPatchHelper.inspectBootImage(File(entry.path)).onSuccess { info ->
                        _rootStockImage.value = info
                        RootPatchHelper.saveStockSnapshot(getApplication(), info)
                    }
                }
                null
            }
            FileBrowserTarget.ROOT_PATCHED_IMAGE -> {
                vmScope.launch {
                    RootPatchHelper.inspectBootImage(File(entry.path)).onSuccess { info ->
                        _rootPatchedImage.value = info
                    }
                }
                null
            }
            FileBrowserTarget.NONE -> null
        }
    }

    fun onRecentFilePicked(record: RecentFileRecord): String? {
        val target = _fileBrowserTarget.value
        _fileBrowserTarget.value = FileBrowserTarget.NONE
        val uri = if (record.uriString.isNotBlank()) Uri.parse(record.uriString) else Uri.fromFile(File(record.path))
        val entry = BrowserFileEntry(
            path = record.path,
            name = record.name,
            parentFolder = File(record.path).parentFile?.name.orEmpty(),
            isDirectory = false,
            sizeBytes = record.sizeBytes,
            lastModifiedMs = record.lastUsedMs,
            magic = null,
            uriString = uri.toString()
        )
        return when (target) {
            FileBrowserTarget.TERMINAL -> {
                attachTerminalEntry(entry, uri, record.magicBadge)
                FastbootCommandParser.quoteIfNeeded(record.name)
            }
            FileBrowserTarget.FLASH_IMAGE -> {
                onImagePicked(uri)
                null
            }
            FileBrowserTarget.DA_BIN -> {
                onDaFilePicked(uri)
                null
            }
            FileBrowserTarget.AUTH_FILE -> {
                onAuthFilePicked(uri)
                null
            }
            FileBrowserTarget.SCATTER_FILE -> {
                onScatterFilePicked(uri)
                null
            }
            FileBrowserTarget.GSI_IMAGE -> {
                onGsiImagePicked(uri)
                null
            }
            FileBrowserTarget.ROM_VBMETA -> {
                onRomVbmetaPicked(uri)
                null
            }
            FileBrowserTarget.ROM_ZIP -> {
                onRomZipPicked(uri)
                null
            }
            FileBrowserTarget.ADB_PUSH_FILE -> {
                pushFileToRemote(File(record.path), _targetFilesPath.value)
                null
            }
            FileBrowserTarget.ADB_SIDELOAD_ZIP -> {
                _adbSideloadFile.value = PickedFile(uri, record.name, record.sizeBytes)
                null
            }
            FileBrowserTarget.ROOT_STOCK_IMAGE -> {
                vmScope.launch {
                    RootPatchHelper.inspectBootImage(File(record.path)).onSuccess { info ->
                        _rootStockImage.value = info
                        RootPatchHelper.saveStockSnapshot(getApplication(), info)
                    }
                }
                null
            }
            FileBrowserTarget.ROOT_PATCHED_IMAGE -> {
                vmScope.launch {
                    RootPatchHelper.inspectBootImage(File(record.path)).onSuccess { info ->
                        _rootPatchedImage.value = info
                    }
                }
                null
            }
            FileBrowserTarget.NONE -> null
        }
    }

    fun attachTerminalPickedUri(uri: Uri): String? {
        val picked = queryFileMeta(uri) ?: return null
        val magic = StorageManagerHelper.detectHeaderMagic(
            getApplication<Application>().contentResolver,
            picked.uri,
            picked.name
        )
        val mismatch = StorageManagerHelper.checkMagicMismatch(picked.name, magic)
        val attached = AttachedTerminalFile(
            alias = picked.name,
            name = picked.name,
            path = picked.uri.path ?: "SAF/${picked.name}",
            uriString = picked.uri.toString(),
            sizeBytes = picked.size,
            magicBadge = magic.badge,
            mismatchWarning = mismatch
        )
        _attachedTerminalFiles.update { list ->
            (list.filterNot { it.name.equals(attached.name, ignoreCase = true) } + attached).takeLast(6)
        }
        appendTerminal(
            if (mismatch != null) TerminalLineKind.WARN else TerminalLineKind.LOCAL,
            "Attached: ${attached.name} [${attached.magicBadge}] (${formatByteSize(attached.sizeBytes)})" +
                if (mismatch != null) "\n  WARN: $mismatch" else ""
        )
        return FastbootCommandParser.quoteIfNeeded(attached.name)
    }

    private fun attachTerminalEntry(entry: BrowserFileEntry, uri: Uri, magicBadge: String) {
        val attached = AttachedTerminalFile(
            alias = entry.name,
            name = entry.name,
            path = entry.path,
            uriString = uri.toString(),
            sizeBytes = entry.sizeBytes,
            magicBadge = magicBadge,
            mismatchWarning = entry.mismatchWarning
        )
        _attachedTerminalFiles.update { list ->
            (list.filterNot { it.name.equals(attached.name, ignoreCase = true) } + attached).takeLast(6)
        }
        appendTerminal(
            if (attached.mismatchWarning != null) TerminalLineKind.WARN else TerminalLineKind.LOCAL,
            "Attached: ${attached.name} [${attached.magicBadge}] (${formatByteSize(attached.sizeBytes)})" +
                if (attached.mismatchWarning != null) "\n  WARN: ${attached.mismatchWarning}" else ""
        )
    }

    fun removeTerminalFile(name: String) {
        _attachedTerminalFiles.update { list -> list.filterNot { it.name == name } }
    }

    fun clearTerminalFiles() {
        _attachedTerminalFiles.value = emptyList()
    }

    // --- Interactive Fastboot Terminal ---

    private fun appendTerminal(kind: TerminalLineKind, text: String, isProgress: Boolean = false) {
        val line = TerminalLine(
            id = terminalLineSeq++,
            timeText = logger.nowTimeText(),
            kind = kind,
            text = text,
            isProgress = isProgress
        )
        _terminalLines.update { existing -> (existing + line).takeLast(500) }
    }

    private fun upsertTerminalProgress(text: String) {
        _terminalLines.update { existing ->
            val last = existing.lastOrNull()
            if (last != null && last.isProgress) {
                existing.dropLast(1) + last.copy(timeText = logger.nowTimeText(), text = text)
            } else {
                (existing + TerminalLine(
                    id = terminalLineSeq++,
                    timeText = logger.nowTimeText(),
                    kind = TerminalLineKind.INFO,
                    text = text,
                    isProgress = true
                )).takeLast(500)
            }
        }
    }

    fun clearTerminal() {
        _terminalLines.value = listOf(
            TerminalLine(
                id = terminalLineSeq++,
                timeText = logger.nowTimeText(),
                kind = TerminalLineKind.BANNER,
                text = "Terminal cleared — Type 'help' to see available commands."
            )
        )
    }

    fun appendTerminalFileNote() {
        openFileBrowser(FileBrowserTarget.TERMINAL)
    }

    private fun resolveTerminalFileRef(ref: String): PickedFile? {
        val clean = ref.trim()
        val attached = _attachedTerminalFiles.value.firstOrNull {
            it.name.equals(clean, ignoreCase = true) ||
                it.alias.equals(clean, ignoreCase = true) ||
                it.path.equals(clean, ignoreCase = true)
        }
        if (attached != null) {
            return PickedFile(
                uri = Uri.parse(attached.uriString),
                name = attached.name,
                size = attached.sizeBytes
            )
        }
        // Check Flash tab selected image by name match
        _fastbootState.value.pickedImage?.let { fbImg ->
            if (fbImg.name.equals(clean, ignoreCase = true)) return fbImg
        }
        // Try local filesystem path if accessible
        val candidate = if (clean.startsWith("/")) File(clean) else File(_terminalCwd.value, clean)
        if (candidate.exists() && candidate.isFile && candidate.canRead()) {
            return PickedFile(uri = Uri.fromFile(candidate), name = candidate.name, size = candidate.length())
        }
        return null
    }

    fun requestBootImage(image: PickedFile? = _fastbootState.value.pickedImage) {
        if (activeJob?.isActive == true) return
        if (image == null) {
            handleMtkError(
                MtkError.InvalidImageOrSparse("Select a boot/recovery .img file before booting.", atStage = "FASTBOOT_BOOT")
            )
            return
        }
        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            handleMtkError(
                MtkError.FastbootProtocolError("boot", "Connect in Fastboot mode first (current: ${snap.mode.label}).", "FASTBOOT_BOOT")
            )
            return
        }
        executeBootInternal(image, logToTerminal = false)
    }

    private fun executeBootInternal(image: PickedFile, logToTerminal: Boolean) {
        launchUsbJob(stage = "FASTBOOT_BOOT", label = "Boot ${image.name}") { token ->
            if (!ensureConnected(token, "FASTBOOT_BOOT")) {
                if (logToTerminal) appendTerminal(TerminalLineKind.CANCEL, "CANCEL Could not open USB device.")
                return@launchUsbJob
            }
            val magic = StorageManagerHelper.detectHeaderMagic(
                getApplication<Application>().contentResolver,
                image.uri,
                image.name
            )
            if (magic.kind == FileMagicKind.VENDOR_BOOT || magic.kind == FileMagicKind.VBMETA) {
                val warn = "Warning: '${image.name}' has ${magic.badge} magic; temporary RAM boot usually expects ANDROID! boot/recovery image."
                logger.warn("FB", warn)
                if (logToTerminal) appendTerminal(TerminalLineKind.WARN, "WARN $warn")
            }
            lastTotalBytes = image.size
            lastSentBytes = 0L
            if (logToTerminal) {
                appendTerminal(TerminalLineKind.TX, "TX  download:${"%08x".format(image.size)} + boot (${image.name})")
            }
            val res = fastbootEngine.downloadAndBoot(
                resolver = getApplication<Application>().contentResolver,
                imageUri = image.uri,
                imageSize = image.size,
                token = token
            ) { p ->
                lastSentBytes = p.sentBytes
                lastTotalBytes = p.totalBytes
                _fastbootState.update { it.copy(progress = p) }
                val pct = if (p.totalBytes > 0) ((p.sentBytes * 100L) / p.totalBytes).toInt() else 0
                val progressText = "${p.phase}: $pct% (${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)})" +
                    if (p.speedMBps > 0.0) " • %.2f MB/s".format(p.speedMBps) else ""
                if (logToTerminal) upsertTerminalProgress(progressText)
                _operationState.value = OperationState.Running(
                    stage = "FASTBOOT_BOOT",
                    label = "${p.phase}: ${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)}",
                    progress = if (p.totalBytes > 0) p.sentBytes.toFloat() / p.totalBytes else null,
                    detail = if (p.speedMBps > 0.0) "%.2f MB/s".format(p.speedMBps) else ""
                )
            }
            when (res) {
                is FastbootEngine.FbResult.Ok -> {
                    if (logToTerminal) appendTerminal(TerminalLineKind.OKAY, "OKAY Booted '${image.name}' temporarily from RAM.")
                    recordSuccess(
                        stage = "FASTBOOT_BOOT",
                        title = "Boot Sent",
                        message = "Temporarily booted '${image.name}' (${formatByteSize(image.size)}) OK."
                    )
                }
                is FastbootEngine.FbResult.Err -> {
                    if (logToTerminal) appendTerminal(TerminalLineKind.FAIL, "FAIL ${res.error.detail}")
                    handleMtkError(res.error)
                }
            }
        }
    }

    fun confirmVbmetaPatch() {
        val modal = _vbmetaPatchModal.value ?: return
        _vbmetaPatchModal.value = null
        launchUsbJob(stage = "FASTBOOT_FLASH", label = "Patch & flash ${modal.partition}") { token ->
            if (!ensureConnected(token, "FASTBOOT_FLASH")) return@launchUsbJob
            val resolver = getApplication<Application>().contentResolver
            val patchedResult = withContext(Dispatchers.IO) {
                StorageManagerHelper.createPatchedVbmetaCopy(
                    resolver = resolver,
                    cacheDir = getApplication<Application>().cacheDir,
                    sourceUri = Uri.parse(modal.uriString),
                    sourceName = modal.fileName,
                    disableVerity = modal.disableVerity,
                    disableVerification = modal.disableVerification
                )
            }
            val patchedFile = patchedResult.getOrElse { err ->
                val mtkErr = MtkError.InvalidImageOrSparse(err.message ?: "Failed patching vbmeta copy.", "FASTBOOT_FLASH")
                appendTerminal(TerminalLineKind.FAIL, "FAIL ${mtkErr.detail}")
                handleMtkError(mtkErr)
                return@launchUsbJob
            }
            try {
                val flagsText = buildList {
                    if (modal.disableVerity) add("disable-verity")
                    if (modal.disableVerification) add("disable-verification")
                }.joinToString(", ")
                appendTerminal(TerminalLineKind.INFO, "Patched temp cache copy (0x7B flags: $flagsText). Original file untouched.")
                val res = fastbootEngine.downloadAndFlash(
                    resolver = resolver,
                    imageUri = Uri.fromFile(patchedFile),
                    imageSize = patchedFile.length(),
                    partition = modal.partition,
                    token = token
                ) { p ->
                    val pct = if (p.totalBytes > 0) ((p.sentBytes * 100L) / p.totalBytes).toInt() else 0
                    upsertTerminalProgress("${p.phase}: $pct% (${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)})")
                }
                when (res) {
                    is FastbootEngine.FbResult.Ok -> {
                        appendTerminal(TerminalLineKind.OKAY, "OKAY Flashed patched copy to ${modal.partition}.")
                        recordSuccess("FASTBOOT_FLASH", "Patched vbmeta Flashed", "Flashed temp-patched ${modal.fileName} to ${modal.partition}.")
                    }
                    is FastbootEngine.FbResult.Err -> {
                        appendTerminal(TerminalLineKind.FAIL, "FAIL ${res.error.detail}")
                        handleMtkError(res.error)
                    }
                }
            } finally {
                patchedFile.delete()
            }
        }
    }

    fun dismissVbmetaPatch() {
        _vbmetaPatchModal.value = null
    }

    fun confirmDangerLock() {
        val modal = _dangerLockModal.value ?: return
        _dangerLockModal.value = null
        sendRawTerminalWireCommand(modal.command)
    }

    fun dismissDangerLock() {
        _dangerLockModal.value = null
    }

    fun executeTerminalCommand(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        _terminalHistory.update { hist ->
            consoleHistoryStore.record(trimmed, hist)
        }
        appendTerminal(TerminalLineKind.COMMAND, "> $trimmed")

        if (trimmed.equals("adb", ignoreCase = true) || trimmed.startsWith("adb ", ignoreCase = true)) {
            executeAdbTerminalCommand(trimmed)
            return
        }

        if (trimmed.equals("auth status", ignoreCase = true)) {
            val cfg = _mtkTelemetry.value.targetConfig
            val report = authManager.evaluateReadiness(
                targetConfig = cfg?.raw,
                hasAuthFile = _authFile.value != null,
                hasCertFile = _certFile.value != null,
                hasSlaSigner = true
            )
            val lines = buildString {
                appendLine("Auth Readiness: ${report.summaryLabel}")
                appendLine("TARGET_CONFIG: ${cfg?.raw?.toHex32() ?: "Unread"} (SBC=${report.sbcRequired}, DAA=${report.daaRequired}, SLA=${report.slaRequired})")
                appendLine("AUTH File: ${_authInspection.value?.let { "${it.fileName} (${it.sha256Hex.take(12)}…)" } ?: "None"}")
                appendLine("CERT File: ${_certInspection.value?.let { "${it.fileName} (${it.sha256Hex.take(12)}…)" } ?: "None"}")
                append("SLA Signer: Interactive Manual Hex / .bin prompt")
            }
            appendTerminal(TerminalLineKind.INFO, lines)
            return
        }

        if (trimmed.equals("da", ignoreCase = true) || trimmed.startsWith("da ", ignoreCase = true)) {
            executeDaTerminalCommand(trimmed)
            return
        }

        if (trimmed.startsWith("mtkerr ", ignoreCase = true)) {
            val tok = trimmed.substringAfter(" ").trim()
            val code = MtkErrorCatalog.parseCodeToken(tok)
            if (code == null) {
                appendTerminal(TerminalLineKind.FAIL, "Usage: mtkerr <0xCODE> (e.g. mtkerr 0x1D18)")
            } else {
                val desc = mtkErrorCatalog.describe(code)
                appendTerminal(TerminalLineKind.INFO, desc.summaryLine + "\nNext: " + desc.nextStep)
            }
            return
        }

        if (trimmed.equals("emi match", ignoreCase = true)) {
            val hwHex = _mtkTelemetry.value.hwCode?.toHex16()
            val fam = _mtkTelemetry.value.chipProfile?.name
            val ranked = preloaderEmiMatcher.rankMatches(hwCodeHex = hwHex, chipFamily = fam)
            if (ranked.isEmpty()) {
                appendTerminal(TerminalLineKind.INFO, "No Preloader/EMI folder indexed. Use Settings -> Protocol & Reference Maps -> Preloader / EMI Folder.")
            } else {
                val out = buildString {
                    appendLine("Ranked Preloader/EMI matches (HW_CODE=${hwHex ?: "unread"}):")
                    ranked.take(8).forEachIndexed { idx, c ->
                        appendLine("  ${idx + 1}. [${c.score}] ${c.entry.fileName} (${c.entry.category}) — ${c.rationale}")
                    }
                }.trimEnd()
                appendTerminal(TerminalLineKind.INFO, out)
            }
            return
        }

        if (trimmed.startsWith("gpt ", ignoreCase = true)) {
            val targetName = trimmed.substringAfter(" ").trim()
            val file = resolveTerminalLocalFile(targetName)
            if (file == null) {
                appendTerminal(TerminalLineKind.FAIL, "File '$targetName' not found in current dir or attached files.")
                return
            }
            vmScope.launch(Dispatchers.IO) {
                val report = PartitionTableParser.parseFile(file)
                _partitionTableReport.value = report
                appendTerminal(TerminalLineKind.INFO, report.toReadableText().trimEnd())
            }
            return
        }

        if (trimmed.startsWith("seccfg ", ignoreCase = true)) {
            val targetName = trimmed.substringAfter(" ").trim()
            val file = resolveTerminalLocalFile(targetName)
            if (file == null) {
                appendTerminal(TerminalLineKind.FAIL, "File '$targetName' not found in current dir or attached files.")
                return
            }
            vmScope.launch(Dispatchers.IO) {
                val report = SeccfgInspector.inspectFile(file)
                appendTerminal(TerminalLineKind.INFO, report.toReadableText().trimEnd())
            }
            return
        }

        when (val cmd = FastbootCommandParser.parse(trimmed)) {
            ParsedTerminalCommand.Clear -> {
                clearTerminal()
                return
            }
            ParsedTerminalCommand.Help -> {
                appendTerminal(TerminalLineKind.INFO, FastbootCommandParser.HELP_TEXT)
                return
            }
            ParsedTerminalCommand.History -> {
                val hist = _terminalHistory.value
                if (hist.isEmpty()) {
                    appendTerminal(TerminalLineKind.INFO, "(history is empty)")
                } else {
                    appendTerminal(
                        TerminalLineKind.LOCAL,
                        hist.mapIndexed { idx, s -> "${idx + 1}. $s" }.joinToString("\n")
                    )
                }
                return
            }
            ParsedTerminalCommand.Attach -> {
                openFileBrowser(FileBrowserTarget.TERMINAL)
                appendTerminal(TerminalLineKind.LOCAL, "Opening in-app file browser…")
                return
            }
            ParsedTerminalCommand.Devices -> {
                val snap = usbTransport.snapshot.value
                if (snap.mode == DeviceMode.DISCONNECTED) {
                    appendTerminal(TerminalLineKind.INFO, "(no USB device detected)")
                } else {
                    val serial = snap.serialNumber?.ifBlank { "unknown" } ?: "usb-otg"
                    val vidPid = "%04X:%04X".format(snap.vendorId, snap.productId)
                    appendTerminal(
                        TerminalLineKind.OKAY,
                        "$serial\t${snap.mode.label.lowercase(Locale.US)}\t($vidPid)"
                    )
                }
                return
            }
            ParsedTerminalCommand.AdbUnsupported -> {
                appendTerminal(
                    TerminalLineKind.FAIL,
                    "ADB transport not implemented in raw Fastboot mode."
                )
                return
            }
            ParsedTerminalCommand.Pwd -> {
                appendTerminal(TerminalLineKind.LOCAL, _terminalCwd.value)
                return
            }
            ParsedTerminalCommand.Drives -> {
                val vols = StorageManagerHelper.listMountedVolumes(getApplication())
                if (vols.isEmpty()) {
                    appendTerminal(TerminalLineKind.WARN, "No mounted storage volumes detected.")
                } else {
                    val text = vols.joinToString("\n") { v ->
                        val kind = when {
                            v.isPrimary -> "INTERNAL"
                            v.isUsbDrive -> "USB"
                            else -> "REMOVABLE"
                        }
                        val cap = if (v.totalSpaceBytes > 0L) {
                            "${formatByteSize(v.freeSpaceBytes)} free / ${formatByteSize(v.totalSpaceBytes)}"
                        } else {
                            "size unknown"
                        }
                        "[$kind] ${v.label} — ${v.rootDir.absolutePath} ($cap)"
                    }
                    appendTerminal(TerminalLineKind.LOCAL, text)
                }
                return
            }
            is ParsedTerminalCommand.Cd -> {
                val vols = StorageManagerHelper.listMountedVolumes(getApplication())
                val arg = cmd.path?.trim()
                val argLower = arg?.lowercase(Locale.US)
                val targetDir = when {
                    arg.isNullOrBlank() || argLower == "download" || argLower == "downloads" ->
                        StorageManagerHelper.downloadsDir()
                    argLower == "internal" ->
                        vols.firstOrNull { it.isPrimary }?.rootDir ?: StorageManagerHelper.storageRootDir()
                    argLower == "sd" || argLower == "sdcard" || argLower == "microsd" ->
                        vols.firstOrNull { it.isRemovable && !it.isUsbDrive }?.rootDir
                            ?: vols.firstOrNull { it.isRemovable }?.rootDir
                            ?: run {
                                appendTerminal(TerminalLineKind.WARN, "No removable microSD card detected. Run 'drives' to inspect.")
                                return
                            }
                    argLower == "usb" ->
                        vols.firstOrNull { it.isUsbDrive }?.rootDir
                            ?: vols.firstOrNull { it.isRemovable }?.rootDir
                            ?: run {
                                appendTerminal(TerminalLineKind.WARN, "No USB drive detected. Run 'drives' to inspect.")
                                return
                            }
                    arg == ".." -> {
                        val volRoot = StorageManagerHelper.findVolumeRootForPath(vols, File(_terminalCwd.value))
                        val cur = File(_terminalCwd.value)
                        if (volRoot != null && cur.canonicalPath == volRoot.canonicalPath) cur
                        else cur.parentFile ?: StorageManagerHelper.storageRootDir()
                    }
                    arg.startsWith("/") -> File(arg)
                    else -> {
                        vols.firstOrNull { it.label.equals(arg, ignoreCase = true) || it.uuid.equals(arg, ignoreCase = true) }?.rootDir
                            ?: File(_terminalCwd.value, arg)
                    }
                }
                if (targetDir.exists() && targetDir.isDirectory && targetDir.canRead()) {
                    _terminalCwd.value = targetDir.canonicalPath
                    appendTerminal(TerminalLineKind.LOCAL, _terminalCwd.value)
                } else {
                    appendTerminal(
                        TerminalLineKind.WARN,
                        "Cannot open '${targetDir.path}' (missing or All Files Access not granted)."
                    )
                }
                return
            }
            is ParsedTerminalCommand.Ls -> {
                val dir = when {
                    cmd.path == null -> File(_terminalCwd.value)
                    cmd.path.startsWith("/") -> File(cmd.path)
                    else -> File(_terminalCwd.value, cmd.path)
                }
                val res = StorageManagerHelper.listDirectory(
                    dir = dir,
                    filter = com.example.core.storage.FileFilterKind.ALL,
                    sort = com.example.core.storage.FileSortMode.NAME,
                    query = ""
                )
                res.fold(
                    onSuccess = { list ->
                        if (list.isEmpty()) {
                            appendTerminal(TerminalLineKind.LOCAL, "(empty directory: ${dir.absolutePath})")
                        } else {
                            val lines = list.take(60).joinToString("\n") { e ->
                                if (e.isDirectory) "d  ${e.name}/"
                                else {
                                    val badge = e.magic?.badge?.let { " [$it]" }.orEmpty()
                                    "-  ${e.name}  (${formatByteSize(e.sizeBytes)})$badge"
                                }
                            }
                            val extra = if (list.size > 60) "\n… (+${list.size - 60} more)" else ""
                            appendTerminal(TerminalLineKind.LOCAL, lines + extra)
                        }
                    },
                    onFailure = { e ->
                        appendTerminal(
                            TerminalLineKind.WARN,
                            "ls failed: ${e.message}. Grant All Files Access or tap FILE to browse."
                        )
                    }
                )
                return
            }
            is ParsedTerminalCommand.Inspect -> {
                val file = resolveTerminalFileRef(cmd.fileRef)
                if (file == null) {
                    appendTerminal(TerminalLineKind.FAIL, "File not found: '${cmd.fileRef}'. Tap FILE to attach it first.")
                    return
                }
                vmScope.launch(Dispatchers.IO) {
                    val magic = StorageManagerHelper.detectHeaderMagic(getApplication<Application>().contentResolver, file.uri, file.name)
                    val warn = StorageManagerHelper.checkMagicMismatch(file.name, magic)
                    appendTerminal(
                        if (warn != null) TerminalLineKind.WARN else TerminalLineKind.INFO,
                        "File: ${file.name}\nSize: ${formatByteSize(file.size)}\nMagic: ${magic.badge} — ${magic.detail}" +
                            if (warn != null) "\nWARN: $warn" else ""
                    )
                }
                return
            }
            is ParsedTerminalCommand.Hash -> {
                val file = resolveTerminalFileRef(cmd.fileRef)
                if (file == null) {
                    appendTerminal(TerminalLineKind.FAIL, "File not found: '${cmd.fileRef}'. Tap FILE to attach it first.")
                    return
                }
                appendTerminal(TerminalLineKind.INFO, "Computing streaming SHA-256 for ${file.name}…")
                vmScope.launch(Dispatchers.IO) {
                    val res = StorageManagerHelper.computeSha256(getApplication<Application>().contentResolver, file.uri)
                    res.fold(
                        onSuccess = { hex -> appendTerminal(TerminalLineKind.OKAY, "SHA-256 ${file.name}:\n$hex") },
                        onFailure = { e -> appendTerminal(TerminalLineKind.FAIL, "Hash failed: ${e.message}") }
                    )
                }
                return
            }
            is ParsedTerminalCommand.Unknown -> {
                appendTerminal(TerminalLineKind.WARN, cmd.message)
                return
            }
            is ParsedTerminalCommand.Boot -> {
                val file = resolveTerminalFileRef(cmd.fileRef)
                if (file == null) {
                    appendTerminal(TerminalLineKind.FAIL, "File not found: '${cmd.fileRef}'. Tap FILE to attach a .img first.")
                    return
                }
                if (requireFastbootOrWarn()) executeBootInternal(file, logToTerminal = true)
                return
            }
            is ParsedTerminalCommand.Flash -> {
                val file = resolveTerminalFileRef(cmd.fileRef)
                if (file == null) {
                    appendTerminal(TerminalLineKind.FAIL, "File not found: '${cmd.fileRef}'. Tap FILE to attach a .img first.")
                    return
                }
                if (FastbootEngine.isProtectedPartition(cmd.partition)) {
                    appendTerminal(
                        TerminalLineKind.FAIL,
                        "BLOCKED: '${cmd.partition}' is a RED protected partition. Use the Flash tab confirmation gate."
                    )
                    return
                }
                if (cmd.disableVerity || cmd.disableVerification) {
                    val magic = StorageManagerHelper.detectHeaderMagic(
                        getApplication<Application>().contentResolver,
                        file.uri,
                        file.name
                    )
                    if (magic.kind != FileMagicKind.VBMETA) {
                        appendTerminal(
                            TerminalLineKind.FAIL,
                            "Refusing --disable-verity/--disable-verification on '${file.name}': expected AVB0 (vbmeta), got ${magic.badge}."
                        )
                        return
                    }
                    _vbmetaPatchModal.value = VbmetaPatchModalState(
                        partition = cmd.partition,
                        fileName = file.name,
                        uriString = file.uri.toString(),
                        sizeBytes = file.size,
                        disableVerity = cmd.disableVerity,
                        disableVerification = cmd.disableVerification
                    )
                    return
                }
                if (requireFastbootOrWarn()) {
                    executeTerminalFlashInternal(cmd.partition, file)
                }
                return
            }
            is ParsedTerminalCommand.Erase -> {
                if (FastbootEngine.isProtectedPartition(cmd.partition)) {
                    appendTerminal(
                        TerminalLineKind.FAIL,
                        "BLOCKED: '${cmd.partition}' is a RED protected partition. Use the Flash tab confirmation gate."
                    )
                    return
                }
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("erase:${cmd.partition}")
                return
            }
            is ParsedTerminalCommand.Flashing -> {
                if (cmd.subcommand == "lock") {
                    _dangerLockModal.value = DangerLockModalState(
                        command = "flashing lock",
                        detail = "Relocking the bootloader with custom ROMs, root, or disabled vbmeta WILL brick/bootloop the device and wipe userdata. Only confirm if 100% stock signed firmware is installed."
                    )
                    return
                }
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("flashing ${cmd.subcommand}")
                return
            }
            is ParsedTerminalCommand.SetActive -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("set_active:${cmd.slot}")
                return
            }
            is ParsedTerminalCommand.GetVar -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("getvar:${cmd.name}")
                return
            }
            ParsedTerminalCommand.ContinueBoot -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("continue")
                return
            }
            is ParsedTerminalCommand.Reboot -> {
                val wire = when (cmd.target) {
                    null, "system" -> "reboot"
                    "bootloader" -> "reboot-bootloader"
                    "fastboot", "fastbootd" -> "reboot-fastboot"
                    "recovery" -> "reboot-recovery"
                    else -> "reboot-${cmd.target}"
                }
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand(wire)
                return
            }
            ParsedTerminalCommand.PowerDown -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("powerdown")
                return
            }
            is ParsedTerminalCommand.Oem -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("oem ${cmd.args}")
                return
            }
            is ParsedTerminalCommand.SnapshotUpdate -> {
                if (requireFastbootOrWarn()) sendRawTerminalWireCommand("snapshot-update:${cmd.action}")
                return
            }
            is ParsedTerminalCommand.CreateLogicalPartition -> {
                if (requireFastbootOrWarn(userspaceHint = true)) {
                    sendRawTerminalWireCommand("create-logical-partition:${cmd.name}:${cmd.size}")
                }
                return
            }
            is ParsedTerminalCommand.DeleteLogicalPartition -> {
                if (requireFastbootOrWarn(userspaceHint = true)) {
                    sendRawTerminalWireCommand("delete-logical-partition:${cmd.name}")
                }
                return
            }
            is ParsedTerminalCommand.ResizeLogicalPartition -> {
                if (requireFastbootOrWarn(userspaceHint = true)) {
                    sendRawTerminalWireCommand("resize-logical-partition:${cmd.name}:${cmd.size}")
                }
                return
            }
        }
    }

    private fun requireFastbootOrWarn(userspaceHint: Boolean = false): Boolean {
        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            appendTerminal(
                TerminalLineKind.FAIL,
                "FAIL Not connected in Fastboot mode (current: ${snap.mode.label})."
            )
            return false
        }
        if (userspaceHint && snap.mode != DeviceMode.FASTBOOTD) {
            appendTerminal(
                TerminalLineKind.WARN,
                "WARN Dynamic logical partition commands typically require fastbootd (userspace). Run 'reboot fastboot' if rejected."
            )
        }
        return true
    }

    private fun executeTerminalFlashInternal(partition: String, image: PickedFile) {
        launchUsbJob(stage = "FASTBOOT_FLASH", label = "Flash $partition") { token ->
            if (!ensureConnected(token, "FASTBOOT_FLASH")) {
                appendTerminal(TerminalLineKind.CANCEL, "CANCEL Could not open USB device.")
                return@launchUsbJob
            }
            val magic = StorageManagerHelper.detectHeaderMagic(
                getApplication<Application>().contentResolver,
                image.uri,
                image.name
            )
            StorageManagerHelper.checkPartitionMagicWarning(partition, magic)?.let { warn ->
                appendTerminal(TerminalLineKind.WARN, "WARN $warn")
            }
            val maxDl = _fastbootState.value.maxDownloadSizeBytes ?: 0L
            appendTerminal(TerminalLineKind.TX, "TX  smart-flash -> $partition (${formatByteSize(image.size)})")
            val res = fastbootEngine.downloadAndFlashSmart(
                context = getApplication(),
                resolver = getApplication<Application>().contentResolver,
                imageUri = image.uri,
                imageSize = image.size,
                partition = partition,
                maxDownloadSize = maxDl,
                token = token
            ) { p ->
                lastSentBytes = p.sentBytes
                lastTotalBytes = p.totalBytes
                _fastbootState.update { it.copy(progress = p) }
                val pct = if (p.totalBytes > 0) ((p.sentBytes * 100L) / p.totalBytes).toInt() else 0
                val text = "${p.phase}: $pct% (${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)})" +
                    if (p.speedMBps > 0.0) " • %.2f MB/s".format(p.speedMBps) else ""
                upsertTerminalProgress(text)
                _operationState.value = OperationState.Running(
                    stage = "FASTBOOT_FLASH",
                    label = "${p.phase}: ${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)}",
                    progress = if (p.totalBytes > 0) p.sentBytes.toFloat() / p.totalBytes else null,
                    detail = if (p.speedMBps > 0.0) "%.2f MB/s".format(p.speedMBps) else ""
                )
            }
            when (res) {
                is FastbootEngine.FbResult.Ok -> {
                    val chunks = res.value
                    val note = if (chunks > 1) " ($chunks sparse chunks)" else ""
                    appendTerminal(TerminalLineKind.OKAY, "OKAY Flashed '${image.name}' -> $partition$note.")
                    recordSuccess("FASTBOOT_FLASH", "Flash Complete", "Flashed $partition (${formatByteSize(image.size)})$note OK.")
                }
                is FastbootEngine.FbResult.Err -> {
                    appendTerminal(TerminalLineKind.FAIL, "FAIL ${res.error.detail}")
                    handleMtkError(res.error)
                }
            }
        }
    }

    private fun sendRawTerminalWireCommand(wireCommand: String) {
        launchUsbJob(stage = "FASTBOOT_CMD", label = wireCommand) { token ->
            if (!ensureConnected(token, "FASTBOOT_CMD")) {
                appendTerminal(TerminalLineKind.CANCEL, "CANCEL Could not open USB device.")
                return@launchUsbJob
            }
            appendTerminal(TerminalLineKind.TX, "TX  $wireCommand")
            try {
                if (wireCommand.startsWith("set_active:", true)) {
                    val slot = wireCommand.substringAfter(':').trim()
                    when (val res = fastbootEngine.setActiveSlot(slot, token, logger.nowTimeText())) {
                        is FastbootEngine.FbResult.Ok -> {
                            _bootControlState.value = res.value
                            appendTerminal(TerminalLineKind.OKAY, "OKAY ${res.value.infoMessage}")
                            recordSuccess("FASTBOOT_CMD", "Command OK", res.value.infoMessage)
                        }
                        is FastbootEngine.FbResult.Err -> {
                            appendTerminal(TerminalLineKind.FAIL, "FAIL ${res.error.detail}")
                            handleMtkError(res.error)
                        }
                    }
                } else {
                    when (val res = fastbootEngine.runRawCommand(wireCommand, token)) {
                        is FastbootEngine.FbResult.Ok -> {
                            val (resp, infoLines) = res.value
                            infoLines.forEach { appendTerminal(TerminalLineKind.INFO, "INFO $it") }
                            when (resp) {
                                is FastbootResponse.Okay -> {
                                    appendTerminal(TerminalLineKind.OKAY, "OKAY ${resp.message}".trim())
                                    recordSuccess("FASTBOOT_CMD", "OKAY", resp.message.ifBlank { wireCommand })
                                }
                                is FastbootResponse.Fail -> {
                                    appendTerminal(TerminalLineKind.FAIL, "FAIL ${resp.message}")
                                }
                                else -> appendTerminal(TerminalLineKind.INFO, resp.toString())
                            }
                            if (wireCommand.equals("getvar:all", true)) {
                                val parsedMap = linkedMapOf<String, String>()
                                infoLines.forEach { line ->
                                    val idx = line.indexOf(':')
                                    if (idx > 0) {
                                        parsedMap[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                                    }
                                }
                                if (parsedMap.isNotEmpty()) updateFastbootVars(parsedMap)
                            }
                        }
                        is FastbootEngine.FbResult.Err -> {
                            val kind = if (res.error is MtkError.UserCancelled) TerminalLineKind.CANCEL else TerminalLineKind.FAIL
                            appendTerminal(kind, "${res.error.code}: ${res.error.detail}")
                            handleMtkError(res.error)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                appendTerminal(TerminalLineKind.CANCEL, "CANCEL USER_CANCELLED (${ce.message ?: "aborted"})")
                throw ce
            }
        }
    }

    fun requestFlashSelectedPartition() {
        if (activeJob?.isActive == true) return
        val state = _fastbootState.value
        val image = state.pickedImage
        if (image == null) {
            handleMtkError(
                MtkError.InvalidImageOrSparse("Select an .img file via SAF before flashing.", atStage = "FASTBOOT_FLASH")
            )
            return
        }
        val partition = state.resolvedPartition
        if (partition.isBlank()) {
            handleMtkError(
                MtkError.FastbootProtocolError("flash:", "Target partition name is empty.", atStage = "FASTBOOT_FLASH")
            )
            return
        }
        if (FastbootEngine.isProtectedPartition(partition)) {
            logger.warn("SAFE", "Blocked direct flash to protected partition '$partition' — confirmation required.")
            _protectedModal.value = ProtectedPartitionModalState(
                partition = partition,
                actionLabel = "Flash $partition",
                isErase = false
            )
            return
        }
        val hexLen = if (image.size in 1..0xFFFFFFFFL) {
            String.format(Locale.US, "%08x", image.size)
        } else {
            "invalid"
        }
        _preFlashModal.value = PreFlashConfirmModalState(
            partition = partition,
            downloadCommand = "download:$hexLen",
            flashCommand = "flash:$partition",
            fileName = image.name,
            fileSize = image.size,
            formatLabel = state.sparseInfo?.format?.label ?: "PENDING INSPECT"
        )
    }

    fun confirmPreFlashModal() {
        val modal = _preFlashModal.value ?: return
        _preFlashModal.value = null
        val image = _fastbootState.value.pickedImage ?: return
        logger.info("SAFE", "User confirmed ${modal.flashCommand} (userdata / metadata / preloader untouched).")
        executeFlashInternal(modal.partition, image)
    }

    fun dismissPreFlashModal() {
        _preFlashModal.value = null
    }

    fun requestErasePartition(partition: String) {
        if (activeJob?.isActive == true) return
        val target = partition.trim()
        if (target.isBlank()) return
        if (FastbootEngine.isProtectedPartition(target)) {
            _protectedModal.value = ProtectedPartitionModalState(
                partition = target,
                actionLabel = "Erase $target",
                isErase = true
            )
            return
        }
        executeEraseInternal(target)
    }

    fun confirmProtectedModal() {
        val modal = _protectedModal.value ?: return
        _protectedModal.value = null
        logger.warn("SAFE", "Protected partition '${modal.partition}' unlocked via explicit typed confirmation.")
        if (modal.isErase) {
            executeEraseInternal(modal.partition)
        } else {
            val image = _fastbootState.value.pickedImage ?: return
            executeFlashInternal(modal.partition, image)
        }
    }

    fun dismissProtectedModal() {
        _protectedModal.value = null
    }

    private fun executeFlashInternal(partition: String, image: PickedFile) {
        launchUsbJob(stage = "FASTBOOT_FLASH", label = "Flash $partition") { token ->
            if (!ensureConnected(token, "FASTBOOT_FLASH")) return@launchUsbJob
            lastTotalBytes = image.size
            lastSentBytes = 0L
            val maxDl = _fastbootState.value.maxDownloadSizeBytes ?: 0L
            val res = fastbootEngine.downloadAndFlashSmart(
                context = getApplication(),
                resolver = getApplication<Application>().contentResolver,
                imageUri = image.uri,
                imageSize = image.size,
                partition = partition,
                maxDownloadSize = maxDl,
                token = token
            ) { p ->
                lastSentBytes = p.sentBytes
                lastTotalBytes = p.totalBytes
                _fastbootState.update { it.copy(progress = p) }
                val pct = if (p.totalBytes > 0) p.sentBytes.toFloat() / p.totalBytes else null
                _operationState.value = OperationState.Running(
                    stage = "FASTBOOT_FLASH",
                    label = "${p.phase}: ${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)}",
                    progress = pct,
                    detail = if (p.speedMBps > 0.0) "%.2f MB/s".format(p.speedMBps) else ""
                )
            }
            when (res) {
                is FastbootEngine.FbResult.Ok -> {
                    val chunks = res.value
                    val note = if (chunks > 1) " ($chunks sparse chunks)" else ""
                    recordSuccess(
                        stage = "FASTBOOT_FLASH",
                        title = "Flash Complete",
                        message = "Flashed $partition (${formatByteSize(image.size)})$note OK."
                    )
                }
                is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
            }
        }
    }

    private fun executeEraseInternal(partition: String) {
        launchUsbJob(stage = "FASTBOOT_ERASE", label = "Erase $partition") { token ->
            if (!ensureConnected(token, "FASTBOOT_ERASE")) return@launchUsbJob
            when (val res = fastbootEngine.erasePartition(partition, token)) {
                is FastbootEngine.FbResult.Ok -> recordSuccess(
                    stage = "FASTBOOT_ERASE",
                    title = "Erase Complete",
                    message = "Erased $partition OK."
                )
                is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
            }
        }
    }

    fun rebootFastboot(command: String) {
        if (command.contains("bootloader") || command.contains("fastboot")) {
            modeRefresh.notifyFastbootRebootIssued()
        }
        launchUsbJob(stage = "FASTBOOT_REBOOT", label = command, closeOnSuccess = true) { token ->
            if (!ensureConnected(token, "FASTBOOT_REBOOT")) return@launchUsbJob
            when (val res = fastbootEngine.reboot(command, token)) {
                is FastbootEngine.FbResult.Ok -> recordSuccess(
                    stage = "FASTBOOT_REBOOT",
                    title = "Reboot Sent",
                    message = "Sent '$command' OK."
                )
                is FastbootEngine.FbResult.Err -> handleMtkError(res.error)
            }
        }
    }

    // --- Logs Export & Clear ---

    fun exportFullLogText(): String = logger.exportText(_attemptSummary.value)

    fun exportAttemptReportText(attemptIdFilter: Long? = null): String {
        val summary = if (attemptIdFilter != null && attemptIdFilter > 0L) {
            logger.attemptHistory.value.firstOrNull { it.attemptId == attemptIdFilter } ?: _attemptSummary.value
        } else {
            _attemptSummary.value
        }
        return logger.exportAttemptReport(summary, attemptIdFilter)
    }

    fun writeLogsToUri(uri: Uri) {
        val text = exportFullLogText()
        vmScope.launch(Dispatchers.IO) {
            try {
                val stream = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: throw IOException("Unable to open output stream for log export.")
                stream.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                }
                logger.info("LOG", "Exported ${logger.entries.value.size} log entries to file.")
            } catch (e: IOException) {
                logger.error("LOG", "Failed exporting logs: ${e.message}")
            } catch (e: SecurityException) {
                logger.error("LOG", "Permission denied exporting logs: ${e.message}")
            }
        }
    }

    // --- ROM / GSI Installer Suite Actions ---

    fun onGsiImagePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        val variant = GsiRomAnalyzer.decodeGsiFilename(picked.name)
        _romGsiState.update {
            it.copy(
                gsiFile = picked,
                gsiVariant = variant,
                gsiSparseInfo = null,
                gsiExpandedSizeBytes = if (variant.compressedFormat == CompressedFormat.NONE) picked.size else 0L,
                gsiSha256 = null,
                gsiDecompressedTempPath = null,
                gsiDecompressStatus = null,
                errorNote = null
            )
        }
        logger.info("GSI", "Selected GSI: ${picked.name} (${formatByteSize(picked.size)}) [${variant.arch}, ${variant.partitionLayout}, ${variant.appsBundle}]")
        if (variant.compressedFormat == CompressedFormat.NONE) {
            vmScope.launch(Dispatchers.IO) {
                val (sparse, _) = GsiRomAnalyzer.inspectImageFormatAndAvb(
                    getApplication<Application>().contentResolver,
                    picked.uri,
                    picked.name,
                    picked.size
                )
                val expanded = sparse?.expandedSize?.takeIf { it > 0L } ?: picked.size
                _romGsiState.update { st ->
                    if (st.gsiFile?.uri == picked.uri) {
                        st.copy(gsiSparseInfo = sparse, gsiExpandedSizeBytes = expanded)
                    } else st
                }
                logger.info("GSI", "Inspected GSI: format=${sparse?.format?.label ?: "RAW"} expanded=${formatByteSize(expanded)}")
            }
        }
    }

    fun clearGsiImage() {
        _romGsiState.value.gsiDecompressedTempPath?.let { path ->
            TempCacheManager.safeDelete(File(path))
        }
        _romGsiState.update {
            it.copy(
                gsiFile = null,
                gsiVariant = null,
                gsiSparseInfo = null,
                gsiExpandedSizeBytes = 0L,
                gsiSha256 = null,
                gsiDecompressedTempPath = null,
                gsiDecompressStatus = null,
                errorNote = null
            )
        }
    }

    fun decompressGsiGzip() {
        val current = _romGsiState.value.gsiFile ?: return
        if (activeJob?.isActive == true) {
            logger.warn("GSI", "Another operation is running — cancel it first.")
            return
        }
        _romGsiState.update { it.copy(gsiDecompressing = true, gsiDecompressStatus = "Starting decompression…", errorNote = null) }
        val token = CancellationToken()
        activeToken = token
        activeStage = "GSI_DECOMPRESS"
        activeJob = vmScope.launch {
            try {
                val res = TempCacheManager.decompressGzipToTemp(
                    context = getApplication(),
                    resolver = getApplication<Application>().contentResolver,
                    sourceUri = current.uri,
                    sourceName = current.name,
                    compressedSizeBytes = current.size,
                    token = token
                ) { prog ->
                    _romGsiState.update { it.copy(gsiDecompressStatus = prog.status) }
                }
                res.fold(
                    onSuccess = { outFile ->
                        val outUri = Uri.fromFile(outFile)
                        val variant = GsiRomAnalyzer.decodeGsiFilename(outFile.name)
                        val (sparse, _) = withContext(Dispatchers.IO) {
                            GsiRomAnalyzer.inspectImageFormatAndAvb(
                                getApplication<Application>().contentResolver,
                                outUri,
                                outFile.name,
                                outFile.length()
                            )
                        }
                        val expanded = sparse?.expandedSize?.takeIf { it > 0L } ?: outFile.length()
                        _romGsiState.update {
                            it.copy(
                                gsiFile = PickedFile(outUri, outFile.name, outFile.length()),
                                gsiVariant = variant,
                                gsiSparseInfo = sparse,
                                gsiExpandedSizeBytes = expanded,
                                gsiDecompressedTempPath = outFile.absolutePath,
                                gsiDecompressing = false,
                                gsiDecompressStatus = "Decompressed to cache (${formatByteSize(outFile.length())})",
                                gsiSha256 = null
                            )
                        }
                        logger.info("GSI", "Decompressed ${current.name} -> ${outFile.name} (${formatByteSize(outFile.length())})")
                    },
                    onFailure = { e ->
                        _romGsiState.update {
                            it.copy(
                                gsiDecompressing = false,
                                gsiDecompressStatus = null,
                                errorNote = e.message ?: "Decompression failed."
                            )
                        }
                        logger.error("GSI", "Decompress failed: ${e.message}")
                    }
                )
            } catch (ce: CancellationException) {
                _romGsiState.update { it.copy(gsiDecompressing = false, gsiDecompressStatus = "Cancelled") }
                throw ce
            } finally {
                if (activeToken === token) {
                    activeToken = null
                    activeJob = null
                }
            }
        }
    }

    fun computeGsiSha256() {
        val file = _romGsiState.value.gsiFile ?: return
        _romGsiState.update { it.copy(gsiHashing = true, gsiSha256 = null) }
        vmScope.launch {
            val res = TempCacheManager.computeSha256(getApplication<Application>().contentResolver, file.uri)
            res.fold(
                onSuccess = { hex ->
                    _romGsiState.update { it.copy(gsiHashing = false, gsiSha256 = hex) }
                    logger.info("GSI", "SHA-256(${file.name}) = $hex")
                },
                onFailure = { e ->
                    _romGsiState.update { it.copy(gsiHashing = false, errorNote = "SHA-256 failed: ${e.message}") }
                }
            )
        }
    }

    fun setGsiTargetSlot(slot: String) {
        val clean = slot.trim().lowercase(Locale.US).removePrefix("_").takeIf { it == "a" || it == "b" } ?: "a"
        _romGsiState.update { it.copy(targetSlot = clean) }
    }

    fun runGsiPreflight() {
        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            _romGsiState.update {
                it.copy(
                    preflight = it.preflight.copy(
                        fitLevel = FitCheckLevel.BLOCKED,
                        fitMessage = "Connect device in Fastboot or fastbootd mode (current: ${snap.mode.label})."
                    )
                )
            }
            return
        }
        val slot = _romGsiState.value.targetSlot
        _romGsiState.update { it.copy(preflightRunning = true, errorNote = null) }
        launchUsbJob(stage = "GSI_PREFLIGHT", label = "GSI Pre-Flight Check") { token ->
            try {
                if (!ensureConnected(token, "GSI_PREFLIGHT")) return@launchUsbJob
                val vars = linkedMapOf<String, String>()
                val keys = listOf(
                    "product",
                    "unlocked",
                    "current-slot",
                    "is-userspace",
                    "max-download-size",
                    "super-partition-name",
                    "is-logical:system_$slot",
                    "partition-size:system_$slot",
                    "partition-size:product_$slot",
                    "partition-size:vbmeta_$slot"
                )
                for (k in keys) {
                    token.throwIfCancelled()
                    when (val r = fastbootEngine.getVar(k, token)) {
                        is FastbootEngine.FbResult.Ok -> if (r.value.isNotBlank()) vars[k] = r.value.trim()
                        is FastbootEngine.FbResult.Err -> if (r.error is MtkError.UserCancelled) throw CancellationException(r.error.detail)
                    }
                }
                val merged = _fastbootState.value.vars + vars
                updateFastbootVars(merged)

                val unlocked = vars["unlocked"] ?: "unknown"
                val isUserspace = vars["is-userspace"].equals("yes", true) || vars["is-userspace"] == "true"
                val maxDl = vars["max-download-size"]?.let { parseFlexibleLong(it) } ?: 0L
                val isLogical = vars["is-logical:system_$slot"].equals("yes", true)
                val sysSize = vars["partition-size:system_$slot"]?.let { parseFlexibleLong(it) } ?: 0L
                val prodSize = vars["partition-size:product_$slot"]?.let { parseFlexibleLong(it) } ?: 0L
                val vbSize = vars["partition-size:vbmeta_$slot"]?.let { parseFlexibleLong(it) } ?: 0L
                val needed = maxOf(_romGsiState.value.gsiExpandedSizeBytes, _romGsiState.value.gsiFile?.size ?: 0L)
                val shortfall = if (sysSize > 0L && needed > sysSize) needed - sysSize else 0L

                val (fitLevel, fitMsg, needsResize) = when {
                    unlocked.equals("no", true) -> Triple(
                        FitCheckLevel.BLOCKED,
                        "Bootloader is LOCKED (unlocked=no). Unlock before flashing unsigned GSI.",
                        false
                    )
                    needed <= 0L -> Triple(
                        FitCheckLevel.UNKNOWN,
                        "Device queried OK. Select a GSI image to compare partition size.",
                        false
                    )
                    sysSize > 0L && needed <= sysSize -> Triple(
                        FitCheckLevel.FITS_DIRECT,
                        "GSI (${formatByteSize(needed)}) fits inside system_$slot (${formatByteSize(sysSize)}).",
                        false
                    )
                    sysSize > 0L && needed > sysSize -> Triple(
                        FitCheckLevel.NEEDS_RESIZE,
                        "GSI needs +${formatByteSize(shortfall)} more than system_$slot (${formatByteSize(sysSize)}). Resize in fastbootd.",
                        true
                    )
                    else -> Triple(
                        FitCheckLevel.UNKNOWN,
                        "Could not read partition-size:system_$slot (try switching to fastbootd).",
                        false
                    )
                }

                _romGsiState.update { st ->
                    val autoSlot = vars["current-slot"]?.trim()?.removePrefix("_")?.lowercase(Locale.US)
                    st.copy(
                        targetSlot = if (autoSlot == "a" || autoSlot == "b") autoSlot else st.targetSlot,
                        preflightRunning = false,
                        preflight = GsiPreflightInfo(
                            checkedAtText = logger.nowTimeText(),
                            product = vars["product"] ?: "—",
                            unlocked = unlocked,
                            currentSlot = vars["current-slot"] ?: "—",
                            isUserspace = isUserspace,
                            maxDownloadSizeBytes = maxDl,
                            superPartitionName = vars["super-partition-name"] ?: "super",
                            isSystemLogical = isLogical,
                            systemPartitionSizeBytes = sysSize,
                            productPartitionSizeBytes = prodSize,
                            vbmetaPartitionSizeBytes = vbSize,
                            fitLevel = fitLevel,
                            fitMessage = fitMsg,
                            needsLogicalResize = needsResize,
                            shortfallBytes = shortfall
                        )
                    )
                }
                recordSuccess("GSI_PREFLIGHT", "Pre-Flight Complete", fitMsg)
            } finally {
                _romGsiState.update { it.copy(preflightRunning = false) }
            }
        }
    }

    fun onRomVbmetaPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _romGsiState.update { it.copy(vbmetaFile = picked, vbmetaAvbInfo = null) }
        vmScope.launch(Dispatchers.IO) {
            val info = AvbPatcher.inspect(getApplication<Application>().contentResolver, picked.uri).getOrNull()
            _romGsiState.update { it.copy(vbmetaAvbInfo = info) }
            logger.info("AVB", "Inspected ${picked.name}: ${info?.note ?: "unreadable"}")
        }
    }

    fun clearRomVbmeta() {
        _romGsiState.update { it.copy(vbmetaFile = null, vbmetaAvbInfo = null) }
    }

    fun setAvbDisableVerity(enabled: Boolean) {
        _romGsiState.update { it.copy(disableVerity = enabled) }
    }

    fun setAvbDisableVerification(enabled: Boolean) {
        _romGsiState.update { it.copy(disableVerification = enabled) }
    }

    fun addOrUpdateLogicalAction(name: String, sizeBytes: Long, deleteInstead: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _romGsiState.update { st ->
            val filtered = st.logicalActions.filterNot { it.name.equals(clean, ignoreCase = true) }
            st.copy(logicalActions = filtered + LogicalPartitionResizeOption(clean, sizeBytes, deleteInstead))
        }
    }

    fun removeLogicalAction(name: String) {
        _romGsiState.update { st ->
            st.copy(logicalActions = st.logicalActions.filterNot { it.name.equals(name, ignoreCase = true) })
        }
    }

    fun setGsiCleanFlashWipe(cleanFlash: Boolean) {
        _romGsiState.update { it.copy(cleanFlashWipe = cleanFlash) }
    }

    fun openReviewGsiPlan() {
        val st = _romGsiState.value
        val gsi = st.gsiFile ?: return
        val maxDl = st.preflight.maxDownloadSizeBytes.takeIf { it > 0L }
            ?: _fastbootState.value.maxDownloadSizeBytes
            ?: 0L
        val plan = InstallPlanEngine.buildGsiPlan(
            gsiUri = gsi.uri,
            gsiName = gsi.name,
            gsiFileSize = gsi.size,
            gsiExpandedSize = maxOf(st.gsiExpandedSizeBytes, gsi.size),
            targetSlot = st.targetSlot,
            maxDownloadSize = maxDl,
            isUserspaceFastbootd = st.preflight.isUserspace || usbSnapshot.value.mode == DeviceMode.FASTBOOTD,
            needsLogicalResize = st.preflight.needsLogicalResize,
            vbmetaSourceUri = st.vbmetaFile?.uri,
            vbmetaSourceName = st.vbmetaFile?.name,
            vbmetaSourceSize = st.vbmetaFile?.size ?: 0L,
            disableVerity = st.disableVerity,
            disableVerification = st.disableVerification,
            logicalActions = st.logicalActions,
            cleanFlashWipe = st.cleanFlashWipe
        )
        _romGsiState.update { it.copy(reviewPlan = plan, errorNote = null) }
    }

    fun onRomFolderTreePicked(treeUri: Uri) {
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Session-scoped permission remains active
        }
        _romGsiState.update { it.copy(romFolderLoading = true, errorNote = null) }
        vmScope.launch(Dispatchers.IO) {
            val res = GsiRomAnalyzer.inspectFastbootFolderFromTree(getApplication(), treeUri)
            res.fold(
                onSuccess = { insp ->
                    val defaults = insp.images.filter { it.selectedByDefault }.map { it.name }.toSet()
                    _romGsiState.update {
                        it.copy(
                            romFolderLoading = false,
                            romFolderInspection = insp,
                            romFolderSelectedNames = defaults
                        )
                    }
                    logger.info("ROM", "Scanned folder '${insp.folderName}': ${insp.images.size} image(s), ${defaults.size} pre-selected.")
                },
                onFailure = { e ->
                    _romGsiState.update { it.copy(romFolderLoading = false, errorNote = e.message) }
                    logger.error("ROM", "Folder scan failed: ${e.message}")
                }
            )
        }
    }

    fun toggleRomFolderImage(name: String) {
        val st = _romGsiState.value
        val item = st.romFolderInspection?.images?.firstOrNull { it.name == name } ?: return
        if (item.safetyTier == SafetyTier.RED && !st.unlockRedFolderImages) return
        _romGsiState.update {
            val next = if (name in it.romFolderSelectedNames) it.romFolderSelectedNames - name else it.romFolderSelectedNames + name
            it.copy(romFolderSelectedNames = next)
        }
    }

    fun setUnlockRedFolderImages(unlocked: Boolean) {
        _romGsiState.update { st ->
            val filtered = if (!unlocked && st.romFolderInspection != null) {
                val redNames = st.romFolderInspection.images.filter { it.safetyTier == SafetyTier.RED }.map { it.name }.toSet()
                st.romFolderSelectedNames - redNames
            } else st.romFolderSelectedNames
            st.copy(unlockRedFolderImages = unlocked, romFolderSelectedNames = filtered)
        }
    }

    fun openReviewRomFolderPlan() {
        val st = _romGsiState.value
        val insp = st.romFolderInspection ?: return
        val selected = insp.images.filter { it.name in st.romFolderSelectedNames }
        if (selected.isEmpty()) return
        val maxDl = st.preflight.maxDownloadSizeBytes.takeIf { it > 0L }
            ?: _fastbootState.value.maxDownloadSizeBytes
            ?: 0L
        val plan = InstallPlanEngine.buildRomFolderPlan(
            folderName = insp.folderName,
            selectedImages = selected,
            targetSlot = st.targetSlot,
            maxDownloadSize = maxDl,
            cleanFlashWipe = st.cleanFlashWipe
        )
        _romGsiState.update { it.copy(reviewPlan = plan, errorNote = null) }
    }

    fun onRomZipPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _romGsiState.update { it.copy(romZipLoading = true, romZipInspection = null, romZipUri = picked.uri, errorNote = null) }
        val connectedProduct = _fastbootState.value.vars["product"]
        vmScope.launch(Dispatchers.IO) {
            val res = GsiRomAnalyzer.inspectRomZip(
                resolver = getApplication<Application>().contentResolver,
                uri = picked.uri,
                fileName = picked.name,
                fileSizeBytes = picked.size,
                connectedProduct = connectedProduct
            )
            res.fold(
                onSuccess = { insp ->
                    _romGsiState.update { it.copy(romZipLoading = false, romZipInspection = insp, romZipUri = picked.uri) }
                    logger.info("ROM", "ZIP inspected: ${insp.fileName} -> ${insp.zipType.label}")
                },
                onFailure = { e ->
                    _romGsiState.update { it.copy(romZipLoading = false, errorNote = "ZIP inspect failed: ${e.message}") }
                }
            )
        }
    }

    fun setReviewCleanFlash(cleanFlash: Boolean) {
        _romGsiState.update { st ->
            val current = st.reviewPlan ?: return@update st.copy(cleanFlashWipe = cleanFlash)
            val updated = if (current.title.startsWith("GSI Install Plan") && st.gsiFile != null) {
                val maxDl = current.maxDownloadSizeBytes
                InstallPlanEngine.buildGsiPlan(
                    gsiUri = st.gsiFile.uri,
                    gsiName = st.gsiFile.name,
                    gsiFileSize = st.gsiFile.size,
                    gsiExpandedSize = maxOf(st.gsiExpandedSizeBytes, st.gsiFile.size),
                    targetSlot = st.targetSlot,
                    maxDownloadSize = maxDl,
                    isUserspaceFastbootd = st.preflight.isUserspace || usbSnapshot.value.mode == DeviceMode.FASTBOOTD,
                    needsLogicalResize = st.preflight.needsLogicalResize,
                    vbmetaSourceUri = st.vbmetaFile?.uri,
                    vbmetaSourceName = st.vbmetaFile?.name,
                    vbmetaSourceSize = st.vbmetaFile?.size ?: 0L,
                    disableVerity = st.disableVerity,
                    disableVerification = st.disableVerification,
                    logicalActions = st.logicalActions,
                    cleanFlashWipe = cleanFlash
                )
            } else if (st.romFolderInspection != null) {
                val selected = st.romFolderInspection.images.filter { it.name in st.romFolderSelectedNames }
                InstallPlanEngine.buildRomFolderPlan(
                    folderName = st.romFolderInspection.folderName,
                    selectedImages = selected,
                    targetSlot = st.targetSlot,
                    maxDownloadSize = current.maxDownloadSizeBytes,
                    cleanFlashWipe = cleanFlash
                )
            } else current
            st.copy(cleanFlashWipe = cleanFlash, reviewPlan = updated)
        }
    }

    fun dismissReviewPlan() {
        _romGsiState.update { it.copy(reviewPlan = null) }
    }

    fun dismissExecutionCard() {
        _romGsiState.update { it.copy(executingPlan = null, activePlanProgress = null) }
    }

    private fun updateExecutingStep(stepId: String, status: InstallStepStatus, detail: String? = null) {
        _romGsiState.update { st ->
            val plan = st.executingPlan ?: return@update st
            val nextSteps = plan.steps.map { s ->
                if (s.id == stepId) s.copy(status = status, statusDetail = detail ?: s.statusDetail) else s
            }
            st.copy(executingPlan = plan.copy(steps = nextSteps))
        }
    }

    fun executeReviewPlan() {
        val plan = _romGsiState.value.reviewPlan ?: return
        _romGsiState.update { it.copy(reviewPlan = null, executingPlan = plan, activePlanProgress = null, errorNote = null) }

        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            val err = MtkError.FastbootProtocolError(
                command = "install_plan",
                deviceMessage = "Device must be connected in Fastboot or fastbootd mode (current: ${snap.mode.label}).",
                atStage = "ROM_GSI_PLAN"
            )
            handleMtkError(err)
            plan.steps.firstOrNull()?.let { updateExecutingStep(it.id, InstallStepStatus.FAILED, err.detail) }
            return
        }

        launchUsbJob(stage = "ROM_GSI_PLAN", label = plan.title) { token ->
            val jobId = "plan_${System.nanoTime()}"
            var planOutcome: String? = null
            var planCancelled = false
            InstallPlanEngine.notifyPlanStarted(jobId, plan) { token.cancel() }
            try {
            val appCtx = getApplication<Application>()
            val resolver = appCtx.contentResolver
            if (!ensureConnected(token, "ROM_GSI_PLAN")) {
                planOutcome = "Device not connected."
                return@launchUsbJob
            }

            for ((stepIdx, step) in plan.steps.withIndex()) {
                token.throwIfCancelled("Cancelled before step '${step.title}'")
                InstallPlanEngine.notifyPlanProgress(jobId, plan, stepIdx, step.title)
                updateExecutingStep(step.id, InstallStepStatus.RUNNING)

                when (val act = step.action) {
                    is InstallStepAction.PreflightCheck -> {
                        val unlocked = fastbootEngine.getVar("unlocked", token)
                        if (unlocked is FastbootEngine.FbResult.Ok && unlocked.value.equals("no", true)) {
                            val err = MtkError.FastbootProtocolError("unlocked", "Bootloader is locked (unlocked=no).", "ROM_GSI_PLAN")
                            updateExecutingStep(step.id, InstallStepStatus.FAILED, err.detail)
                            handleMtkError(err)
                            return@launchUsbJob
                        }
                        updateExecutingStep(step.id, InstallStepStatus.DONE, "Bootloader unlocked & USB ready.")
                    }

                    is InstallStepAction.PatchVbmeta -> {
                        val patchRes = withContext(Dispatchers.IO) {
                            AvbPatcher.createPatchedTempCopy(
                                context = appCtx,
                                resolver = resolver,
                                sourceUri = act.sourceUri,
                                sourceFileName = act.sourceName,
                                sourceSizeBytes = act.sourceSizeBytes,
                                disableVerity = act.disableVerity,
                                disableVerification = act.disableVerification
                            )
                        }
                        val patched = patchRes.getOrElse { e ->
                            val err = MtkError.InvalidImageOrSparse(e.message ?: "Failed patching vbmeta copy.", "AVB_PATCH")
                            updateExecutingStep(step.id, InstallStepStatus.FAILED, err.detail)
                            handleMtkError(err)
                            return@launchUsbJob
                        }
                        try {
                            val fl = fastbootEngine.downloadAndFlashSmart(
                                context = appCtx,
                                resolver = resolver,
                                imageUri = Uri.fromFile(patched.patchedFile),
                                imageSize = patched.sizeBytes,
                                partition = act.targetPartition,
                                maxDownloadSize = plan.maxDownloadSizeBytes,
                                token = token
                            ) { p ->
                                _romGsiState.update { it.copy(activePlanProgress = p) }
                            }
                            if (fl is FastbootEngine.FbResult.Err) {
                                updateExecutingStep(step.id, InstallStepStatus.FAILED, fl.error.detail)
                                handleMtkError(fl.error)
                                return@launchUsbJob
                            }
                            updateExecutingStep(step.id, InstallStepStatus.DONE, "flags 0x%02X -> 0x%02X".format(patched.originalFlags, patched.newFlags))
                        } finally {
                            withContext(NonCancellable) {
                                TempCacheManager.safeDelete(patched.patchedFile)
                            }
                        }
                    }

                    InstallStepAction.RebootFastbootd -> {
                        when (val rb = fastbootEngine.reboot("reboot-fastboot", token)) {
                            is FastbootEngine.FbResult.Err -> {
                                updateExecutingStep(step.id, InstallStepStatus.FAILED, rb.error.detail)
                                handleMtkError(rb.error)
                                return@launchUsbJob
                            }
                            is FastbootEngine.FbResult.Ok -> {
                                updateExecutingStep(step.id, InstallStepStatus.DONE, "Rebooted to fastbootd — reconnect & re-run Pre-Flight/Plan.")
                                recordSuccess("ROM_GSI_PLAN", "Rebooting to fastbootd", "Wait for device to enumerate in fastbootd, then tap Review Install Plan again.")
                                return@launchUsbJob
                            }
                        }
                    }

                    is InstallStepAction.DeleteLogicalPartition -> {
                        when (val del = fastbootEngine.runRawCommand("delete-logical-partition:${act.name}", token)) {
                            is FastbootEngine.FbResult.Err -> {
                                updateExecutingStep(step.id, InstallStepStatus.FAILED, del.error.detail)
                                handleMtkError(del.error)
                                return@launchUsbJob
                            }
                            is FastbootEngine.FbResult.Ok -> updateExecutingStep(step.id, InstallStepStatus.DONE, "Deleted ${act.name}")
                        }
                    }

                    is InstallStepAction.ResizeLogicalPartition -> {
                        when (val rz = fastbootEngine.runRawCommand("resize-logical-partition:${act.name}:${act.sizeBytes}", token)) {
                            is FastbootEngine.FbResult.Err -> {
                                updateExecutingStep(step.id, InstallStepStatus.FAILED, rz.error.detail)
                                handleMtkError(rz.error)
                                return@launchUsbJob
                            }
                            is FastbootEngine.FbResult.Ok -> updateExecutingStep(step.id, InstallStepStatus.DONE, "Resized ${act.name} -> ${formatByteSize(act.sizeBytes)}")
                        }
                    }

                    is InstallStepAction.FlashImageChunked -> {
                        lastTotalBytes = act.sourceSizeBytes
                        lastSentBytes = 0L
                        val fl = fastbootEngine.downloadAndFlashSmart(
                            context = appCtx,
                            resolver = resolver,
                            imageUri = act.sourceUri,
                            imageSize = act.sourceSizeBytes,
                            partition = act.partition,
                            maxDownloadSize = plan.maxDownloadSizeBytes,
                            token = token
                        ) { p ->
                            lastSentBytes = p.sentBytes
                            lastTotalBytes = p.totalBytes
                            _romGsiState.update { it.copy(activePlanProgress = p) }
                            val pct = if (p.totalBytes > 0L) p.sentBytes.toFloat() / p.totalBytes.toFloat() else null
                            _operationState.value = OperationState.Running(
                                stage = "ROM_GSI_PLAN",
                                label = "${act.partition}: ${p.phase}",
                                progress = pct,
                                detail = "${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)}"
                            )
                        }
                        when (fl) {
                            is FastbootEngine.FbResult.Err -> {
                                updateExecutingStep(step.id, InstallStepStatus.FAILED, fl.error.detail)
                                handleMtkError(fl.error)
                                return@launchUsbJob
                            }
                            is FastbootEngine.FbResult.Ok -> {
                                val chunks = fl.value
                                updateExecutingStep(step.id, InstallStepStatus.DONE, "OK ($chunks chunk${if (chunks == 1) "" else "s"})")
                            }
                        }
                    }

                    InstallStepAction.WipeUserdataAndMetadata -> {
                        val u = fastbootEngine.erasePartition("userdata", token)
                        if (u is FastbootEngine.FbResult.Err) {
                            updateExecutingStep(step.id, InstallStepStatus.FAILED, u.error.detail)
                            handleMtkError(u.error)
                            return@launchUsbJob
                        }
                        val m = fastbootEngine.erasePartition("metadata", token)
                        if (m is FastbootEngine.FbResult.Err) {
                            updateExecutingStep(step.id, InstallStepStatus.FAILED, m.error.detail)
                            handleMtkError(m.error)
                            return@launchUsbJob
                        }
                        updateExecutingStep(step.id, InstallStepStatus.DONE, "Erased userdata & metadata")
                    }

                    is InstallStepAction.SummaryNote -> {
                        updateExecutingStep(step.id, InstallStepStatus.DONE, act.message)
                    }
                }
            }

            planOutcome = "OK"
            recordSuccess("ROM_GSI_PLAN", "Install Plan Complete", "${plan.title} finished cleanly.")
            } catch (ce: CancellationException) {
                planCancelled = true
                InstallPlanEngine.notifyPlanCancelled(jobId, plan, ce.message ?: "Install plan cancelled.")
                throw ce
            } finally {
                if (!planCancelled) {
                    val ok = planOutcome == "OK"
                    InstallPlanEngine.notifyPlanFinished(
                        jobId = jobId,
                        plan = plan,
                        success = ok,
                        message = if (ok) "${plan.title} finished cleanly." else (planOutcome ?: "Install plan stopped before completion.")
                    )
                }
            }
        }
    }

    fun writeDeviceVarsToUri(uri: Uri) {
        val vars = _fastbootState.value.vars
        val text = buildString {
            appendLine("# MtkRescue Fastboot Device Vars Backup")
            appendLine("# Captured: ${logger.nowTimeText()}")
            appendLine("# Active Slot Target: _${_romGsiState.value.targetSlot}")
            appendLine()
            vars.toSortedMap().forEach { (k, v) -> appendLine("$k=$v") }
        }
        vmScope.launch(Dispatchers.IO) {
            try {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                }
                logger.info("BACKUP", "Saved ${vars.size} Fastboot variable(s) to backup .txt.")
            } catch (e: Exception) {
                logger.error("BACKUP", "Failed saving device vars: ${e.message}")
            }
        }
    }

    /**
     * Clears log buffers ONLY — never touches SharedPreferences or loaded files.
     */
    fun clearLogs() {
        logger.clear()
        logger.info("LOG", "Console cleared (settings and loaded files preserved).")
    }

    // --- Attempt Summary & Error Handling Helpers ---

    private fun recordSuccess(stage: String, title: String, message: String) {
        _attemptSummary.value = logger.enrichAndStoreSummary(
            AttemptSummary(
                attemptId = logger.currentAttemptId.value,
                status = AttemptStatus.OK,
                code = "OK",
                title = title,
                detail = message,
                nextStep = "Proceed to the next action or safely disconnect USB.",
                stage = stage,
                timestampText = logger.nowTimeText()
            )
        )
        _operationState.value = OperationState.Success(stage = stage, message = message)
    }

    private fun recordFailureSummary(
        error: MtkError,
        attemptIdOverride: Long? = null
    ) {
        _attemptSummary.value = logger.enrichAndStoreSummary(
            AttemptSummary(
                attemptId = attemptIdOverride ?: logger.currentAttemptId.value,
                status = error.status,
                code = error.code,
                title = error.title,
                detail = error.detail,
                nextStep = error.nextStep,
                stage = error.stage,
                timestampText = logger.nowTimeText()
            )
        )
    }

    private fun handleMtkError(error: MtkError) {
        if (error !is MtkError.UserCancelled && userCancelledCurrentJob) {
            return
        }
        recordFailureSummary(error)
        _operationState.value = OperationState.Failed(error)
        when (error) {
            is MtkError.MissingAuthFile,
            is MtkError.SlaChallengeRequired,
            is MtkError.DaaRejected,
            is MtkError.NoSignerAvailable -> {
                _authPrompt.value = AuthPromptState(
                    visible = true,
                    error = error,
                    message = error.detail
                )
                logger.warn("AUTH", "${error.code} @ ${error.stage}: ${error.detail}", code = error.code)
            }
            is MtkError.UserCancelled -> {
                logger.cancel("CORE", "Stage=${error.stage}: ${error.detail}", code = error.code)
            }
            else -> {
                logger.error("CORE", "${error.code} @ ${error.stage}: ${error.detail}", code = error.code)
            }
        }
    }

    private fun queryFileMeta(uri: Uri): PickedFile? {
        val resolver = getApplication<Application>().contentResolver
        var name = uri.lastPathSegment ?: "selected_file"
        var size = -1L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        } catch (e: SecurityException) {
            logger.warn("SAF", "Could not query file metadata: ${e.message}")
        } catch (e: IllegalArgumentException) {
            logger.warn("SAF", "Invalid URI metadata query: ${e.message}")
        }
        return PickedFile(uri = uri, name = name, size = size)
    }

    private fun executeDaTerminalCommand(trimmed: String) {
        val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        val sub = parts.getOrNull(1)?.lowercase() ?: "info"
        when (sub) {
            "schema" -> {
                val (v5c, v5t) = _xflashMap.value.configuredCount()
                val (v6c, v6t) = _xmlV6Schema.value.configuredCount()
                val sb = StringBuilder()
                sb.appendLine("Active DA Engine: ${_activeDaProtocol.value.label}")
                sb.appendLine("V5 XFlash: $v5c/$v5t configured (missing: ${_xflashMap.value.missingCommands().size})")
                sb.append("V6 XML: $v6c/$v6t configured (missing: ${_xmlV6Schema.value.missingCommands().size})")
                appendTerminal(TerminalLineKind.INFO, sb.toString())
            }
            "info" -> {
                val session = activeDaSession
                val caps = session.capabilities
                appendTerminal(
                    TerminalLineKind.INFO,
                    "Engine=${caps.protocolType.label} read=${caps.supportsRead} write=${caps.supportsWrite} erase=${caps.supportsErase} sla=${caps.supportsSla} emi=${caps.supportsEmiInit} missing=${caps.missingCommands.size}"
                )
                queryActiveDaInfo()
            }
            "read" -> {
                val partition = parts.getOrNull(2)
                if (partition.isNullOrBlank()) {
                    appendTerminal(TerminalLineKind.FAIL, "Usage: da read <partition> [bytes]")
                    return
                }
                val expectedBytes = parts.getOrNull(3)?.let { parseFlexibleLong(it) } ?: 0L
                val outDir = File(StorageManagerHelper.downloadsDir(), "MtkRescue/pulled").apply { mkdirs() }
                val outFile = File(outDir, "${partition}_readback.img")
                val session = activeDaSession
                launchUsbJob(stage = "DA_READ", label = "DA Read $partition") { token ->
                    if (!ensureConnected(token, "DA_READ")) return@launchUsbJob
                    when (val res = session.readPartition(partition, outFile, expectedBytes, token)) {
                        is MtkResult.Ok -> {
                            appendTerminal(TerminalLineKind.OKAY, "Read ${res.value}B from '$partition' -> ${outFile.absolutePath}")
                            recordSuccess("DA_READ", "DA Read Complete", "Saved ${res.value} bytes to ${outFile.name}")
                        }
                        is MtkResult.Err -> {
                            appendTerminal(TerminalLineKind.FAIL, "${res.error.code}: ${res.error.detail}")
                            handleMtkError(res.error)
                        }
                    }
                }
            }
            "write" -> {
                val partition = parts.getOrNull(2)
                val targetName = parts.getOrNull(3)
                if (partition.isNullOrBlank() || targetName.isNullOrBlank()) {
                    appendTerminal(TerminalLineKind.FAIL, "Usage: da write <partition> <file.img>")
                    return
                }
                if (DaSafetyGuard.isProtected(partition)) {
                    appendTerminal(
                        TerminalLineKind.FAIL,
                        "Blocked by Data-Safe Guard: '$partition' is a hard-locked critical partition."
                    )
                    return
                }
                val attached = _attachedTerminalFiles.value.firstOrNull {
                    it.name.equals(targetName, ignoreCase = true)
                }
                val localFile = attached?.let {
                    File(it.path).takeIf { f -> f.exists() && f.isFile }
                } ?: File(_terminalCwd.value, targetName).takeIf { it.exists() && it.isFile }
                if (localFile == null) {
                    appendTerminal(TerminalLineKind.FAIL, "File '$targetName' not found in current dir or attached files.")
                    return
                }
                val session = activeDaSession
                launchUsbJob(stage = "DA_WRITE", label = "DA Write $partition") { token ->
                    if (!ensureConnected(token, "DA_WRITE")) return@launchUsbJob
                    when (val res = session.writePartition(partition, localFile, localFile.length(), token)) {
                        is MtkResult.Ok -> {
                            appendTerminal(TerminalLineKind.OKAY, "Wrote ${localFile.length()}B to '$partition'.")
                            recordSuccess("DA_WRITE", "DA Write Complete", "Flashed ${localFile.name} to $partition")
                        }
                        is MtkResult.Err -> {
                            appendTerminal(TerminalLineKind.FAIL, "${res.error.code}: ${res.error.detail}")
                            handleMtkError(res.error)
                        }
                    }
                }
            }
            "legacy" -> {
                _activeDaProtocol.value = DaProtocolType.LEGACY_MTK
                val map = _legacyDaMap.value
                val missing = map.missingCommands()
                appendTerminal(
                    TerminalLineKind.INFO,
                    "Switched active DA engine to Legacy MTK (${map.label}). " +
                        if (missing.isEmpty()) "Map ready." else "Unset keys (${missing.size}): ${missing.joinToString(", ")}"
                )
            }
            else -> appendTerminal(
                TerminalLineKind.FAIL,
                "Unknown da subcommand '$sub'. Available: da info | da schema | da legacy | da read <part> [bytes] | da write <part> <file>"
            )
        }
    }

    private fun resolveTerminalLocalFile(targetName: String): File? {
        val attached = _attachedTerminalFiles.value.firstOrNull {
            it.name.equals(targetName, ignoreCase = true)
        }
        return attached?.let { File(it.path).takeIf { f -> f.exists() && f.isFile } }
            ?: File(_terminalCwd.value, targetName).takeIf { it.exists() && it.isFile }
    }
}
