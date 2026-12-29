package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import com.example.core.fastboot.FastbootEngine
import com.example.core.fastboot.FastbootResponse
import com.example.core.fastboot.SparseImageInfo
import com.example.core.fastboot.SparseImageParser
import com.example.core.fastboot.TransferProgress
import com.example.core.log.EventLogger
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
import com.example.core.mtk.ChipProfileRegistry
import com.example.core.mtk.DaInspectionResult
import com.example.core.mtk.DaInspector
import com.example.core.mtk.MtkDeviceTelemetry
import com.example.core.mtk.MtkProtocol
import com.example.core.mtk.MtkResult
import com.example.core.mtk.OfflineLogParser
import com.example.core.mtk.ParsedLogResult
import com.example.core.mtk.SafetyTier
import com.example.core.mtk.ScatterParser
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

    private val _preloaderFile = MutableStateFlow<PickedFile?>(null)
    val preloaderFile: StateFlow<PickedFile?> = _preloaderFile.asStateFlow()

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

    private val _scatterState = MutableStateFlow(ScatterUiState())
    val scatterState: StateFlow<ScatterUiState> = _scatterState.asStateFlow()

    private val _bootControlState = MutableStateFlow(BootControlStatus())
    val bootControlState: StateFlow<BootControlStatus> = _bootControlState.asStateFlow()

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

    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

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

    // Armed auto-handshake mode (pre-attach trigger for short Preloader/BROM windows)
    private val _autoHandshakeArmed = MutableStateFlow(false)
    val autoHandshakeArmed: StateFlow<Boolean> = _autoHandshakeArmed.asStateFlow()

    private val _armedAttachCycle = MutableStateFlow(0)
    val armedAttachCycle: StateFlow<Int> = _armedAttachCycle.asStateFlow()

    private val _armedStatusText = MutableStateFlow("")
    val armedStatusText: StateFlow<String> = _armedStatusText.asStateFlow()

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
    private var armedTimeoutJob: Job? = null
    private var armedPollJob: Job? = null
    @Volatile
    private var lastHandledAttachEpoch: Long = -1L
    @Volatile
    private var lastArmedDeviceName: String? = null
    @Volatile
    private var armedWaitingPermissionFor: String? = null

    init {
        logger.info("CORE", "MtkRescue telemetry console initialized.")
        logger.info("CORE", "ChipProfile loaded: MT6768/MT6769 (HW_CODE 0x0707, WDT 0x10007000, DA 0x201000).")
        logger.info("SAFE", "Data-Safe Guard active: userdata, metadata, preloader, md_udc, persist locked.")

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
        usbTransport.unregisterReceivers()
    }

    override fun onCleared() {
        usbTransport.onMtkDeviceAttached = null
        usbTransport.onMtkPermissionGranted = null
        usbTransport.onActiveDeviceDetached = null
        disarmAutoHandshake(logReason = null)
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
    fun connectAndHandshake(armedTimeoutMs: Long = 60_000L) {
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

    fun onPreloaderFilePicked(uri: Uri) {
        val picked = queryFileMeta(uri) ?: return
        _preloaderFile.value = picked
        logger.info("DA", "Loaded optional Preloader EMI file: ${picked.name} (${formatByteSize(picked.size)})")
    }

    fun clearDaFile() {
        _daInspection.value = null
        logger.info("DA", "Cleared selected DA file.")
    }

    fun clearAuthFile() {
        _authFile.value = null
        logger.info("AUTH", "Cleared selected AUTH file.")
    }

    fun clearCertFile() {
        _certFile.value = null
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
        if (vars.isNotEmpty()) {
            _bootControlState.value = fastbootEngine.buildBootControlFromVars(vars, logger.nowTimeText())
        }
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
                val res = fastbootEngine.downloadAndFlash(
                    resolver = resolver,
                    imageUri = uri,
                    imageSize = size,
                    partition = part.name,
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

    // --- Interactive Fastboot Terminal ---

    private fun appendTerminal(kind: TerminalLineKind, text: String) {
        val line = TerminalLine(
            id = terminalLineSeq++,
            timeText = logger.nowTimeText(),
            kind = kind,
            text = text
        )
        _terminalLines.update { existing -> (existing + line).takeLast(500) }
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
        val img = _fastbootState.value.pickedImage
        if (img != null) {
            appendTerminal(
                TerminalLineKind.LOCAL,
                "Selected SAF image: ${img.name} (${formatByteSize(img.size)})"
            )
        } else {
            appendTerminal(
                TerminalLineKind.INFO,
                "No image selected yet. Pick a .img file from the Flash tab."
            )
        }
    }

    fun executeTerminalCommand(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        _terminalHistory.update { hist ->
            if (hist.lastOrNull() == trimmed) hist else (hist + trimmed).takeLast(40)
        }
        appendTerminal(TerminalLineKind.COMMAND, "> $trimmed")

        val lower = trimmed.lowercase(Locale.US)
        when (lower) {
            "clear" -> {
                clearTerminal()
                return
            }
            "help" -> {
                appendTerminal(
                    TerminalLineKind.INFO,
                    "Available commands:\n" +
                        "  fastboot devices      List attached USB device\n" +
                        "  getvar all            Read all Fastboot variables\n" +
                        "  getvar <name>         Query a single variable\n" +
                        "  set_active <a|b>      Switch slot with read-back verify\n" +
                        "  reboot-bootloader     Reboot to bootloader\n" +
                        "  reboot-fastboot       Reboot to fastbootd\n" +
                        "  reboot-recovery       Reboot to recovery\n" +
                        "  clear                 Clear terminal output"
                )
                return
            }
            "fastboot devices", "devices" -> {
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
        }

        // Explicitly reject ADB commands rather than forwarding or mocking output
        if (lower == "adb" || lower.startsWith("adb ") || lower == "getprop" || lower.startsWith("getprop ")) {
            appendTerminal(
                TerminalLineKind.FAIL,
                "Not supported over raw Fastboot — requires ADB transport."
            )
            return
        }

        // Normalize common host fastboot syntax into raw wire commands
        val wireCommand = when {
            lower == "getvar all" -> "getvar:all"
            lower.startsWith("getvar ") -> "getvar:${trimmed.substring(7).trim()}"
            lower == "set_active a" || lower == "set_active b" -> "set_active:${lower.last()}"
            lower == "reboot-fastboot" || lower == "reboot fastboot" -> "reboot-fastboot"
            lower == "reboot-bootloader" || lower == "reboot bootloader" -> "reboot-bootloader"
            lower == "reboot-recovery" || lower == "reboot recovery" -> "reboot-recovery"
            lower.startsWith("fastboot ") -> {
                val sub = trimmed.substring(9).trim()
                when {
                    sub.startsWith("getvar ", true) -> "getvar:${sub.substring(7).trim()}"
                    else -> sub
                }
            }
            else -> trimmed
        }

        // Safety guard against accidental destructive commands typed raw
        if (wireCommand.startsWith("erase:", true) || wireCommand.startsWith("flash:", true)) {
            val part = wireCommand.substringAfter(':').trim()
            if (FastbootEngine.isProtectedPartition(part)) {
                appendTerminal(
                    TerminalLineKind.FAIL,
                    "BLOCKED: '$part' is a RED critical partition. Use the Flash tab confirmation gate."
                )
                return
            }
        }

        val snap = usbSnapshot.value
        if (snap.mode != DeviceMode.FASTBOOT && snap.mode != DeviceMode.FASTBOOTD) {
            appendTerminal(
                TerminalLineKind.FAIL,
                "FAIL Not connected in Fastboot mode (current: ${snap.mode.label})."
            )
            return
        }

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
