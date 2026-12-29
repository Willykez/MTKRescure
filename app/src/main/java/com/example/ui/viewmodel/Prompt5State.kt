package com.example.ui.viewmodel

import com.example.core.model.AttemptStatus
import com.example.core.model.AttemptSummary
import com.example.core.model.ConnectionStepState
import com.example.core.model.ConnectionStepperState
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.ScatterFilter
import com.example.core.model.ScatterFlashMode
import com.example.core.mtk.MtkDeviceTelemetry
import com.example.core.mtk.SafetyTier
import com.example.core.mtk.ScatterParseResult
import com.example.core.mtk.ScatterPartition
import com.example.core.usb.UsbDeviceSnapshot

data class ScatterUiState(
    val result: ScatterParseResult? = null,
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val flashMode: ScatterFlashMode = ScatterFlashMode.DOWNLOAD_ONLY,
    val firmwareUpgradeUnlocked: Boolean = false,
    val activeFilter: ScatterFilter = ScatterFilter.FOUND_ONLY,
    val searchQuery: String = "",
    val selectedPartitions: Set<String> = emptySet(),
    val reviewSheetVisible: Boolean = false
) {
    val allPartitions: List<ScatterPartition>
        get() = result?.partitions.orEmpty()

    val filteredPartitions: List<ScatterPartition>
        get() {
            val q = searchQuery.trim().lowercase()
            return allPartitions.filter { p ->
                val matchesFilter = when (activeFilter) {
                    ScatterFilter.FOUND_ONLY -> p.isFound
                    ScatterFilter.ALL -> true
                    ScatterFilter.GREEN -> p.tier == SafetyTier.GREEN
                    ScatterFilter.YELLOW -> p.tier == SafetyTier.YELLOW
                    ScatterFilter.RED -> p.tier == SafetyTier.RED
                }
                val matchesQuery = q.isEmpty() ||
                    p.name.lowercase().contains(q) ||
                    p.fileName.lowercase().contains(q) ||
                    p.region.lowercase().contains(q)
                matchesFilter && matchesQuery
            }
        }

    val selectedPartitionObjects: List<ScatterPartition>
        get() = allPartitions.filter { it.name in selectedPartitions }

    val selectedCount: Int
        get() = selectedPartitionObjects.size

    val selectedTotalBytes: Long
        get() = selectedPartitionObjects.sumOf { it.localSizeBytes?.coerceAtLeast(0L) ?: 0L }
}

object ConnectionStepperMapper {
    fun compute(
        snapshot: UsbDeviceSnapshot,
        telemetry: MtkDeviceTelemetry,
        opState: OperationState,
        attemptSummary: AttemptSummary?
    ): ConnectionStepperState {
        val attached = snapshot.mode != DeviceMode.DISCONNECTED
        val isFastboot = snapshot.mode == DeviceMode.FASTBOOT || snapshot.mode == DeviceMode.FASTBOOTD
        val runningStage = (opState as? OperationState.Running)?.stage.orEmpty()
        val failedError = (opState as? OperationState.Failed)?.error
        val summaryStage = attemptSummary?.stage.orEmpty()
        val summaryStatus = attemptSummary?.status

        // Step 1: USB Detected
        val step1 = when {
            runningStage == "USB_PERMISSION" -> ConnectionStepState.ACTIVE
            attached && (snapshot.hasPermission || snapshot.isConnected) -> ConnectionStepState.COMPLETED
            attached -> ConnectionStepState.ACTIVE
            failedError != null && (failedError.stage == "USB_PERMISSION" || failedError.code.startsWith("USB_")) -> {
                if (failedError.status == AttemptStatus.CANCELLED) ConnectionStepState.CANCELLED else ConnectionStepState.ERROR
            }
            else -> ConnectionStepState.PENDING
        }

        // Step 2: Handshake / Fastboot Enum
        val isHandshakeStage = runningStage == "PRELOADER_HANDSHAKE" ||
            runningStage == "READ_TELEMETRY" ||
            runningStage == "FASTBOOT_GETVAR" ||
            runningStage == "PRELOADER_PROBE"
        val handshakeDone = telemetry.handshakeOk || (isFastboot && snapshot.isConnected)
        val step2 = when {
            isHandshakeStage -> ConnectionStepState.ACTIVE
            handshakeDone -> ConnectionStepState.COMPLETED
            summaryStage in setOf("PRELOADER_HANDSHAKE", "READ_TELEMETRY", "FASTBOOT_GETVAR", "PRELOADER_PROBE") &&
                summaryStatus == AttemptStatus.CANCELLED -> ConnectionStepState.CANCELLED
            summaryStage in setOf("PRELOADER_HANDSHAKE", "READ_TELEMETRY", "FASTBOOT_GETVAR", "PRELOADER_PROBE") &&
                summaryStatus != null && summaryStatus != AttemptStatus.OK -> ConnectionStepState.ERROR
            else -> ConnectionStepState.PENDING
        }

        // Step 3: Sending DA (not needed if in Fastboot)
        val daStageSet = setOf("SEND_DA", "SEND_AUTH", "SEND_CERT", "BROM_PAYLOAD", "JUMP_DA")
        val isDaStage = runningStage in daStageSet
        val daDone = isFastboot && snapshot.isConnected ||
            (summaryStage in setOf("SEND_DA", "JUMP_DA") && summaryStatus == AttemptStatus.OK)
        val step3 = when {
            isDaStage -> ConnectionStepState.ACTIVE
            daDone -> ConnectionStepState.COMPLETED
            summaryStage in daStageSet && summaryStatus == AttemptStatus.CANCELLED -> ConnectionStepState.CANCELLED
            summaryStage in daStageSet && summaryStatus != null && summaryStatus != AttemptStatus.OK -> ConnectionStepState.ERROR
            else -> ConnectionStepState.PENDING
        }

        // Step 4: Ready (DA / Fastboot)
        val isReadyRunning = runningStage in setOf("FASTBOOT_FLASH", "FASTBOOT_ERASE", "FASTBOOT_SLOT", "FASTBOOT_CMD", "SCATTER_FLASH")
        val readyDone = (isFastboot && snapshot.isConnected) ||
            (summaryStage == "JUMP_DA" && summaryStatus == AttemptStatus.OK)
        val step4 = when {
            isReadyRunning -> ConnectionStepState.ACTIVE
            readyDone -> ConnectionStepState.COMPLETED
            summaryStage in setOf("FASTBOOT_FLASH", "FASTBOOT_ERASE", "FASTBOOT_SLOT", "SCATTER_FLASH") &&
                summaryStatus == AttemptStatus.CANCELLED -> ConnectionStepState.CANCELLED
            summaryStage in setOf("FASTBOOT_FLASH", "FASTBOOT_ERASE", "FASTBOOT_SLOT", "SCATTER_FLASH") &&
                summaryStatus != null && summaryStatus != AttemptStatus.OK -> ConnectionStepState.ERROR
            else -> ConnectionStepState.PENDING
        }

        val readyLabel = if (isFastboot) "Ready\n(Fastboot)" else "Ready\n(DA)"
        val note = when {
            opState is OperationState.Running -> opState.label
            failedError != null -> "${failedError.code} @ ${failedError.stage}"
            readyDone && isFastboot -> "Fastboot ready for A/B slot, terminal, and rescue flash."
            readyDone -> "DA session active."
            handshakeDone -> "Handshake OK — load a signed DA or probe to Fastboot."
            attached -> "${snapshot.mode.label} detected — tap Connect & Handshake."
            else -> "Waiting for USB OTG device (BROM 0E8D:0003 / Preloader 0E8D:2000 / Fastboot)."
        }

        return ConnectionStepperState(
            usbDetected = step1,
            handshake = step2,
            sendingDa = step3,
            ready = step4,
            readyLabel = readyLabel,
            statusNote = note
        )
    }
}
