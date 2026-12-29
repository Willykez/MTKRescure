package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import com.example.core.fastboot.FastbootEngine
import com.example.core.fastboot.SparseImageInfo
import com.example.core.fastboot.SparseImageParser
import com.example.core.fastboot.TransferProgress
import com.example.core.log.EventLogger
import com.example.core.model.AttemptStatus
import com.example.core.model.AttemptSummary
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.model.LogEntry
import com.example.core.model.MtkError
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.model.parseFlexibleLong
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.mtk.ChipProfileRegistry
import com.example.core.mtk.DaInspectionResult
import com.example.core.mtk.DaInspector
import com.example.core.mtk.MtkDeviceTelemetry
import com.example.core.mtk.MtkProtocol
import com.example.core.mtk.MtkResult
import com.example.core.mtk.OfflineLogParser
import com.example.core.mtk.ParsedLogResult
import com.example.core.mtk.TargetConfig
import com.example.core.mtk.XFlashCommandMap
import com.example.core.mtk.XFlashProtocol
import com.example.core.usb.UsbDeviceSnapshot
import com.example.core.usb.UsbTransport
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
    val loadAddressHex: String = ChipProfileRegistry.MT6768.daPayloadAddr.toHex32(),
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

data class FastbootUiState(
    val pickedImage: PickedFile? = null,
    val sparseInfo: SparseImageInfo? = null,
    val pickedScatter: PickedFile? = null,
    val scatterSummary: String? = null,
    val selectedBasePartition: String = "vendor_boot",
    val selectedSlot: String = "_a",
    val customPartition: String = "",
    val useCustomPartition: Boolean = false,
    val vbmetaDisableVerityNote: Boolean = false,
    val vars: Map<String, String> = emptyMap(),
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
    private val fastbootEngine = FastbootEngine(usbTransport, logger)

    val usbSnapshot: StateFlow<UsbDeviceSnapshot> = usbTransport.snapshot
    val logs: StateFlow<List<LogEntry>> = logger.entries
    val attemptLogs: StateFlow<List<LogEntry>> = logger.attemptEntries

    private val _useDynamicColor = MutableStateFlow(prefs.getBoolean("dynamic_color", false))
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

    private val _bromPayloadFile = MutableStateFlow<PickedFile?>(null)
    val bromPayloadFile: StateFlow<PickedFile?> = _bromPayloadFile.asStateFlow()

    private val _bromPayloadAddrHex = MutableStateFlow(
        ChipProfileRegistry.MT6768.bromPayloadAddr.toHex32()
    )
    val bromPayloadAddrHex: StateFlow<String> = _bromPayloadAddrHex.asStateFlow()

    private val _xflashMap = MutableStateFlow(loadSavedXFlashMap())
    val xflashMap: StateFlow<XFlashCommandMap> = _xflashMap.asStateFlow()

    private val _fastbootState = MutableStateFlow(FastbootUiState())
    val fastbootState: StateFlow<FastbootUiState> = _fastbootState.asStateFlow()

    private val _pendingDaAction = MutableStateFlow<PendingDaActionModal?>(null)
    val pendingDaAction: StateFlow<PendingDaActionModal?> = _pendingDaAction.asStateFlow()

    private val _authPrompt = MutableStateFlow(AuthPromptState())
    val authPrompt: StateFlow<AuthPromptState> = _authPrompt.asStateFlow()

    private val _protectedModal = MutableStateFlow<ProtectedPartitionModalState?>(null)
    val protectedModal: StateFlow<ProtectedPartitionModalState?> = _protectedModal.asStateFlow()

    private val _preFlashModal = MutableStateFlow<PreFlashConfirmModalState?>(null)
    val preFlashModal: StateFlow<PreFlashConfirmModalState?> = _preFlashModal.asStateFlow()

    // Strictly opt-in, in-memory only (NOT persisted in SharedPreferences)
    private val _testModeEnabled = MutableStateFlow(false)
    val testModeEnabled: StateFlow<Boolean> = _testModeEnabled.asStateFlow()

    private val _pastedLogInput = MutableStateFlow("")
    val pastedLogInput: StateFlow<String> = _pastedLogInput.asStateFlow()

    private val _parsedLogResult = MutableStateFlow<ParsedLogResult?>(null)
    val parsedLogResult: StateFlow<ParsedLogResult?> = _parsedLogResult.asStateFlow()

    private var activeJob: Job? = null
    private var activeToken: CancellationToken? = null
    private var activeStage: String = "IDLE"
    private var lastSentBytes: Long = 0L
    private var lastTotalBytes: Long = 0L
    private var userCancelledCurrentJob: Boolean = false
    private var scanLoopJob: Job? = null

    init {
        logger.info("CORE", "MtkRescue telemetry console initialized.")
        logger.info("CORE", "ChipProfile loaded: MT6768/MT6769 (HW_CODE 0x0707, WDT 0x10007000, DA 0x201000).")
        logger.info("SAFE", "Data-Safe Guard active: userdata, metadata, preloader, md_udc, persist locked.")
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
        usbTransport.unregisterReceivers()
    }

    override fun onCleared() {
        cancelActiveOperation(stage = activeStage, reason = "ViewModel cleared", userInitiated = false)
        usbTransport.unregisterReceivers()
        usbTransport.disconnect("VIEWMODEL_CLEARED")
        vmScope.cancel()
        super.onCleared()
    }

    fun setDynamicColor(enabled: Boolean) {
        _useDynamicColor.value = enabled
        prefs.edit().putBoolean("dynamic_color", enabled).apply()
        logger.info("UI", "Dynamic Color ${if (enabled) "enabled" else "disabled (MtkRescue telemetry palette)"}.")
    }

    // --- Offline Log Parser Test Mode (opt-in, in-memory only) ---

    fun setTestModeEnabled(enabled: Boolean) {
        _testModeEnabled.value = enabled
        if (!enabled) {
            _parsedLogResult.value = null
            logger.info("TEST", "Offline Log Test Mode turned OFF.")
        } else {
            logger.warn("TEST", "OFFLINE LOG TEST MODE ENABLED — no real USB device is simulated.")
        }
    }

    fun updatePastedLogInput(text: String) {
        _pastedLogInput.value = text
    }

    fun loadSampleLogFormat() {
        _pastedLogInput.value = OfflineLogParser.SAMPLE_LOG_FORMAT
        logger.info("TEST", "Loaded sample @PLOG format into parser input.")
    }

    fun parsePastedLog() {
        if (!_testModeEnabled.value) return
        val result = OfflineLogParser.parse(_pastedLogInput.value)
        _parsedLogResult.value = result
        logger.info(
            "TEST",
            "Parsed ${result.matchedLines} line(s) from text [PARSED FROM TEXT]: " +
                "mode=${result.detectedMode?.label ?: "—"} hw=${result.hwCode?.toHex16() ?: "—"} " +
                "cfg=${result.targetConfig?.raw?.toHex32() ?: "—"}"
        )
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

    fun connectAndHandshake() {
        launchUsbJob(stage = "PRELOADER_HANDSHAKE", label = "Connect & Handshake", closeOnSuccess = false) { token ->
            if (!ensureConnected(token, "PRELOADER_HANDSHAKE")) return@launchUsbJob
            val mode = usbTransport.currentMode
            if (mode == DeviceMode.FASTBOOT || mode == DeviceMode.FASTBOOTD) {
                activeStage = "FASTBOOT_GETVAR"
                _operationState.value = OperationState.Running(
                    stage = "FASTBOOT_GETVAR",
                    label = "Querying Fastboot variables…"
                )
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
                return@launchUsbJob
            }

            activeStage = "PRELOADER_HANDSHAKE"
            _operationState.value = OperationState.Running(
                stage = "PRELOADER_HANDSHAKE",
                label = "MediaTek sync handshake…"
            )
            when (val hs = mtkProtocol.handshake(token = token)) {
                is MtkResult.Err -> {
                    handleMtkError(hs.error)
                    return@launchUsbJob
                }
                is MtkResult.Ok -> Unit
            }

            activeStage = "READ_TELEMETRY"
            _operationState.value = OperationState.Running(
                stage = "READ_TELEMETRY",
                label = "Reading HW_CODE / TARGET_CONFIG…"
            )
            when (val tel = mtkProtocol.readTelemetry(token)) {
                is MtkResult.Ok -> {
                    _mtkTelemetry.value = tel.value.copy(isParsedFromText = false)
                    tel.value.chipProfile?.let { profile ->
                        _bromPayloadAddrHex.value = profile.bromPayloadAddr.toHex32()
                        _daParams.update { it.copy(loadAddressHex = profile.daPayloadAddr.toHex32()) }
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
                        message = "Handshake OK — HW_CODE=${tel.value.hwCode?.toHex16() ?: "N/A"}"
                    )
                }
                is MtkResult.Err -> handleMtkError(tel.error)
            }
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
                    val firstValid = info.entries.firstOrNull { it.valid } ?: info.entries.firstOrNull()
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
                        "Detected ${info.format.label} | ver=${info.headerVersion} entries=${info.entryCount}"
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
        if (_authPrompt.value.visible) {
            _authPrompt.value = AuthPromptState(visible = false)
            requestDaAction(DaActionType.SEND_AUTH)
        }
    }

    fun onCertFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _certFile.value = picked
        logger.info("CERT", "Loaded external cert: ${picked.name} (${formatByteSize(picked.size)})")
    }

    fun onBromPayloadPicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _bromPayloadFile.value = picked
        logger.info("PAYLOAD", "Loaded external BROM payload: ${picked.name} (${formatByteSize(picked.size)})")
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
        val loadAddr = parseFlexibleLong(params.loadAddressHex) ?: ChipProfileRegistry.MT6768.daPayloadAddr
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
        val loadAddr = parseFlexibleLong(_daParams.value.loadAddressHex) ?: ChipProfileRegistry.MT6768.daPayloadAddr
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
            if (!ensureConnected(token, "SEND_AUTH")) return@launchUsbJob
            when (val res = mtkProtocol.sendAuth(bytes, token)) {
                is MtkResult.Ok -> recordSuccess(
                    stage = "SEND_AUTH",
                    title = "SEND_AUTH Accepted",
                    message = "SEND_AUTH accepted."
                )
                is MtkResult.Err -> handleMtkError(res.error)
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
            if (!ensureConnected(token, "SEND_CERT")) return@launchUsbJob
            when (val res = mtkProtocol.sendCert(bytes, token)) {
                is MtkResult.Ok -> recordSuccess(
                    stage = "SEND_CERT",
                    title = "SEND_CERT Accepted",
                    message = "SEND_CERT accepted."
                )
                is MtkResult.Err -> handleMtkError(res.error)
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
        val addr = parseFlexibleLong(_bromPayloadAddrHex.value) ?: ChipProfileRegistry.MT6768.bromPayloadAddr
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

    // --- Fastboot Actions ---

    fun onImagePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        logger.info("FB", "Inspecting image: ${picked.name} (${formatByteSize(picked.size)})")
        _fastbootState.update { it.copy(pickedImage = picked, sparseInfo = null) }
        vmScope.launch(Dispatchers.IO) {
            val res = SparseImageParser.inspect(
                getApplication<Application>().contentResolver,
                picked.uri,
                picked.name,
                picked.size
            )
            res.fold(
                onSuccess = { info ->
                    _fastbootState.update { it.copy(sparseInfo = info) }
                    logger.info(
                        "FB",
                        "Image format: ${info.format.label} | file=${formatByteSize(info.fileSize)} expanded=${formatByteSize(info.expandedSize)} | ${info.validationNote}"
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
        val maxDl = vars["max-download-size"]?.let { parseFlexibleLong(it) }
        _fastbootState.update {
            it.copy(vars = vars, maxDownloadSizeBytes = maxDl)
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
            val res = fastbootEngine.downloadAndFlash(
                resolver = getApplication<Application>().contentResolver,
                imageUri = image.uri,
                imageSize = image.size,
                partition = partition,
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
                is FastbootEngine.FbResult.Ok -> recordSuccess(
                    stage = "FASTBOOT_FLASH",
                    title = "Flash Complete",
                    message = "Flashed $partition (${formatByteSize(image.size)}) OK."
                )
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

    fun exportAttemptReportText(): String = logger.exportAttemptReport(_attemptSummary.value)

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

    /**
     * Clears log buffers ONLY — never touches SharedPreferences, loaded files, or test mode state.
     */
    fun clearLogs() {
        logger.clear()
        logger.info("LOG", "Console cleared (settings and loaded files preserved).")
    }

    // --- Attempt Summary & Error Handling Helpers ---

    private fun recordSuccess(stage: String, title: String, message: String) {
        _attemptSummary.value = AttemptSummary(
            attemptId = logger.currentAttemptId.value,
            status = AttemptStatus.OK,
            code = "OK",
            title = title,
            detail = message,
            nextStep = "Proceed to the next action or safely disconnect USB.",
            stage = stage,
            timestampText = logger.nowTimeText()
        )
        _operationState.value = OperationState.Success(stage = stage, message = message)
    }

    private fun recordFailureSummary(
        error: MtkError,
        attemptIdOverride: Long? = null
    ) {
        _attemptSummary.value = AttemptSummary(
            attemptId = attemptIdOverride ?: logger.currentAttemptId.value,
            status = error.status,
            code = error.code,
            title = error.title,
            detail = error.detail,
            nextStep = error.nextStep,
            stage = error.stage,
            timestampText = logger.nowTimeText()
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
}
