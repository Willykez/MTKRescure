package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.adb.AdbDeviceInfo
import com.example.core.adb.AdbSessionState
import com.example.core.diagnostics.CrashReportInfo
import com.example.core.model.AttemptSummary
import com.example.core.model.ConnectionStepperState
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.mtk.MtkDeviceTelemetry
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.ConnectionStepperCard
import com.example.ui.components.CrashReportBanner
import com.example.ui.components.FinalAttemptBanner
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkAmber
import com.example.ui.theme.MtkAmberActionBrush
import com.example.ui.theme.contrastForeground

@Composable
fun MonitorScreen(
    snapshot: UsbDeviceSnapshot,
    telemetry: MtkDeviceTelemetry,
    stepper: ConnectionStepperState,
    daProtocolLabel: String,
    storageLabel: String,
    operationState: OperationState,
    attemptSummary: AttemptSummary?,
    frozenTransferNote: String?,
    autoHandshakeArmed: Boolean = false,
    armedAttachCycle: Int = 0,
    unreadCrashReport: CrashReportInfo? = null,
    onDismissCrashReport: () -> Unit = {},
    onConnectHandshake: () -> Unit,
    onProbePreloader: () -> Unit,
    onCancel: () -> Unit,
    onDisconnect: () -> Unit,
    onRescan: () -> Unit,
    onDismissStatus: () -> Unit,
    onOpenRescueGuide: () -> Unit = {},
    onOpenTargetFiles: () -> Unit = {},
    fastbootVars: Map<String, String> = emptyMap(),
    maxDownloadSizeBytes: Long? = null,
    onReadGetvarAll: () -> Unit = {},
    onOpenRebootMenu: () -> Unit = {},
    adbState: AdbSessionState = AdbSessionState.Disconnected,
    adbDeviceInfo: AdbDeviceInfo = AdbDeviceInfo(),
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isRunning = operationState is OperationState.Running || autoHandshakeArmed
    val isAttached = snapshot.mode != DeviceMode.DISCONNECTED

    val statusColor = when {
        autoHandshakeArmed -> sem.warning
        snapshot.isConnected && snapshot.mode == DeviceMode.BROM -> sem.brom
        snapshot.isConnected -> sem.ok
        isAttached -> sem.warning
        else -> sem.mutedText
    }
    val statusContainer = when {
        autoHandshakeArmed -> sem.warningContainer
        snapshot.isConnected && snapshot.mode == DeviceMode.BROM -> sem.bromContainer
        snapshot.isConnected -> sem.okContainer
        isAttached -> sem.warningContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val topBreath = 10.dp
    val bottomPad = maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)
    val hGutter = tokens.horizontalGutterDp
    val vGap = 10.dp

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = hGutter,
            end = hGutter,
            top = topBreath,
            bottom = bottomPad
        ),
        verticalArrangement = Arrangement.spacedBy(vGap)
    ) {

        // Dismissible previous-session crash report banner (never blocking)
        if (unreadCrashReport != null) {
            item {
                CrashReportBanner(
                    report = unreadCrashReport,
                    onDismiss = onDismissCrashReport
                )
            }
        }

        // Connection Status Banner Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = statusContainer,
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = when {
                            snapshot.isConnected -> Icons.Rounded.CheckCircle
                            isAttached -> Icons.Rounded.Usb
                            else -> Icons.Rounded.UsbOff
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val headline = when {
                            autoHandshakeArmed && isAttached -> "Armed · ${snapshot.mode.label}"
                            autoHandshakeArmed -> "Waiting for USB OTG"
                            snapshot.isConnected -> "Connected · ${snapshot.mode.label}"
                            isAttached -> "Detected · ${snapshot.mode.label}"
                            else -> "Attach Device"
                        }
                        val subline = when {
                            autoHandshakeArmed -> {
                                if (armedAttachCycle > 0) "Cycle #$armedAttachCycle · 0E8D:2000 / 0003"
                                else "Plug in phone · 0E8D:2000 / 0003"
                            }
                            isAttached -> {
                                val shortSpeed = when {
                                    snapshot.speedLabel.contains("480") -> "480 Mbps"
                                    snapshot.speedLabel.contains("12") -> "12 Mbps"
                                    snapshot.speedLabel.contains("5+") -> "5 Gbps"
                                    else -> snapshot.speedLabel
                                }
                                "VID:%04X PID:%04X · %s".format(
                                    snapshot.vendorId,
                                    snapshot.productId,
                                    shortSpeed
                                )
                            }
                            else -> "USB / ADB / Fastboot / BROM / Preloader"
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subline,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onOpenRescueGuide, modifier = Modifier.testTag("monitor_rescue_guide_button")) {
                    Icon(Icons.Rounded.MedicalServices, "Rescue Guide", tint = sem.okTeal, modifier = Modifier.size(22.dp))
                }
                IconButton(
                        onClick = if (snapshot.isConnected && !isRunning) onDisconnect else onRescan,
                        modifier = Modifier.testTag(if (snapshot.isConnected) "disconnect_usb_button" else "rescan_usb_button")
                    ) {
                        Icon(
                            imageVector = if (snapshot.isConnected && !isRunning) Icons.Rounded.LinkOff else Icons.Rounded.Refresh,
                            contentDescription = if (snapshot.isConnected) "Disconnect USB" else "Rescan USB",
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Crisp ADB RSA authorization prompt banner
        if (adbState is AdbSessionState.AwaitingAuth) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monitor_adb_awaiting_auth_card"),
                    shape = RoundedCornerShape(14.dp),
                    color = sem.warningContainer,
                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Handshake, contentDescription = null, tint = sem.warning, modifier = Modifier.size(22.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Approve on device",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = sem.warning
                            )
                            Text(
                                text = "Allow USB debugging RSA key on the target phone.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.testTag("monitor_adb_auth_cancel_button")) {
                            Icon(Icons.Rounded.Cancel, contentDescription = "Cancel authorization", tint = sem.warning, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        // Subtle Rescue Guide & ADB Target Files shortcut row
        if (snapshot.mode.isAdbFamily) item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (snapshot.mode.isAdbFamily) {
                    Button(
                        onClick = onOpenTargetFiles,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sem.blue,
                            contentColor = contrastForeground(sem.blue)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("monitor_target_files_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (snapshot.mode == DeviceMode.ADB_SIDELOAD) "Sideload" else "Target Files",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Live Operation Banner (only visible when active/status)
        if (operationState !is OperationState.Idle) {
            item {
                OperationStatusBanner(
                    state = operationState,
                    onCancel = onCancel,
                    onDismiss = onDismissStatus
                )
            }
        } else if (attemptSummary != null) {
            item {
                FinalAttemptBanner(
                    summary = attemptSummary,
                    frozenTransferNote = frozenTransferNote
                )
            }
        }

        // 4-Step Connection Pipeline Stepper
        item {
            ConnectionStepperCard(stepper = stepper)
        }

        // Mode-adaptive 3-tile summary + unified Read Info & Reboot buttons
        item {
            val (m1Label, m1Val, m1Color) = when {
                snapshot.mode == DeviceMode.ADB_SIDELOAD -> Triple(
                    "Mode",
                    "Sideload",
                    statusColor
                )
                snapshot.mode.isAdbFamily -> Triple(
                    "Model",
                    adbDeviceInfo.model.ifBlank { "-" },
                    if (adbDeviceInfo.model.isNotBlank()) sem.blue else sem.mutedText
                )
                snapshot.mode.isFastbootFamily || fastbootVars.isNotEmpty() -> Triple(
                    "Slot",
                    fastbootVars["current-slot"]?.let { "_${it.removePrefix("_")}" } ?: "-",
                    sem.blue
                )
                snapshot.mode.isMtkMode -> Triple(
                    "Chip",
                    telemetry.chipProfile?.name?.takeIf { !telemetry.chipProfile.isGenericUnknown }
                        ?: telemetry.hwCode?.toHex16() ?: "-",
                    if (telemetry.hwCode != null) sem.okTeal else sem.mutedText
                )
                else -> Triple(
                    "Mode",
                    com.example.core.model.ModeCapability.shortModeName(snapshot.mode),
                    statusColor
                )
            }
            val (m2Label, m2Val, m2Color) = when {
                snapshot.mode == DeviceMode.ADB_SIDELOAD -> Triple(
                    "Banner",
                    adbDeviceInfo.banner.ifBlank { "sideload::" },
                    sem.okTeal
                )
                snapshot.mode.isAdbFamily -> {
                    val ver = when {
                        adbDeviceInfo.androidVersion.isNotBlank() && adbDeviceInfo.sdkInt.isNotBlank() ->
                            "${adbDeviceInfo.androidVersion} (${adbDeviceInfo.sdkInt})"
                        adbDeviceInfo.androidVersion.isNotBlank() -> adbDeviceInfo.androidVersion
                        else -> "-"
                    }
                    Triple("Android", ver, if (ver != "-") sem.okTeal else sem.mutedText)
                }
                snapshot.mode.isFastbootFamily || fastbootVars.isNotEmpty() -> {
                    val u = fastbootVars["unlocked"]?.ifBlank { "-" } ?: "-"
                    Triple(
                        "Unlocked",
                        u,
                        when {
                            u.equals("yes", true) -> sem.okTeal
                            u.equals("no", true) -> sem.warning
                            else -> sem.mutedText
                        }
                    )
                }
                snapshot.mode.isMtkMode -> {
                    val cfg = telemetry.targetConfig
                    val secSummary = if (cfg == null) {
                        "-"
                    } else {
                        buildList {
                            if (cfg.sbcEnabled) add("SBC")
                            if (cfg.daaEnabled) add("DAA")
                            if (cfg.slaEnabled) add("SLA")
                        }.ifEmpty { listOf("Open") }.joinToString("/")
                    }
                    Triple(
                        "Security",
                        secSummary,
                        if (cfg?.daaEnabled == true || cfg?.slaEnabled == true) sem.warning else sem.okTeal
                    )
                }
                else -> Triple(
                    "Link",
                    if (snapshot.isConnected) "Active" else if (isAttached) "Attached" else "-",
                    if (snapshot.isConnected) sem.okTeal else sem.mutedText
                )
            }
            val (m3Label, m3Val) = when {
                snapshot.mode == DeviceMode.ADB_SIDELOAD -> "Shell" to "Disabled"
                snapshot.mode.isAdbFamily -> {
                    val lockVal = when (adbDeviceInfo.flashLocked) {
                        "0" -> "Unlocked"
                        "1" -> "Locked"
                        else -> adbDeviceInfo.slotSuffix.ifBlank { "-" }
                    }
                    val lockLbl = if (adbDeviceInfo.flashLocked.isNotBlank()) "Lock" else "Slot"
                    lockLbl to lockVal
                }
                snapshot.mode.isFastbootFamily || fastbootVars.isNotEmpty() ->
                    "Max DL" to (maxDownloadSizeBytes?.let { formatByteSize(it) } ?: "-")
                snapshot.mode.isMtkMode ->
                    "Storage" to (storageLabel.ifBlank { "-" })
                else ->
                    "VID:PID" to (if (isAttached) "%04X:%04X".format(snapshot.vendorId, snapshot.productId) else "-")
            }

            LiquidGlassCard(overridePaddingDp = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeviceGridCell(m1Label, m1Val, Modifier.weight(1f), m1Color)
                    DeviceGridCell(m2Label, m2Val, Modifier.weight(1f), m2Color)
                    DeviceGridCell(m3Label, m3Val, Modifier.weight(1.15f))
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onReadGetvarAll,
                        enabled = !isRunning && isAttached,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isAttached) 0.5f else 0.25f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("device_read_info_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Read Info", maxLines = 1, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onOpenRebootMenu,
                        enabled = isAttached,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("device_reboot_button")
                    ) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reboot", maxLines = 1, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Expanded 2-Column Device Info Grid
        item {
            TelemetryCard(
                title = "Device Info",
                borderColor = sem.cardBorder, spacing = 10.dp) {
                val shortSpeed = when {
                    !isAttached -> "—"
                    snapshot.speedLabel.contains("480") -> "480 Mbps"
                    snapshot.speedLabel.contains("12") -> "12 Mbps"
                    snapshot.speedLabel.contains("5+") -> "5 Gbps"
                    else -> snapshot.speedLabel
                }
                val vidPidText = if (isAttached) "%04X:%04X".format(snapshot.vendorId, snapshot.productId) else "—"
                val cpuText = when {
                    telemetry.chipProfile != null && !telemetry.chipProfile.isGenericUnknown ->
                        "${telemetry.chipProfile.name} (${telemetry.hwCode?.toHex16() ?: "—"})"
                    telemetry.hwCode != null -> "MTK SoC (${telemetry.hwCode.toHex16()})"
                    else -> "—"
                }
                val meidText = telemetry.meIdHex?.takeIf { it.isNotBlank() } ?: "—"
                val socIdText = telemetry.socIdHex?.takeIf { it.isNotBlank() } ?: "—"

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DeviceGridCell(
                            label = "Mode",
                            value = snapshot.mode.label,
                            valueColor = statusColor,
                            modifier = Modifier.weight(1f)
                        )
                        DeviceGridCell(
                            label = "VID:PID",
                            value = vidPidText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DeviceGridCell(
                            label = "Speed",
                            value = shortSpeed,
                            modifier = Modifier.weight(1f)
                        )
                        DeviceGridCell(
                            label = "CPU / HW_CODE",
                            value = cpuText,
                            valueColor = if (telemetry.hwCode != null) sem.okTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DeviceGridCell(
                            label = "Storage",
                            value = storageLabel,
                            modifier = Modifier.weight(1f)
                        )
                        DeviceGridCell(
                            label = "DA Protocol",
                            value = daProtocolLabel,
                            valueColor = if (daProtocolLabel != "—") sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DeviceGridCell(
                            label = "MEID",
                            value = meidText,
                            modifier = Modifier.weight(1f)
                        )
                        DeviceGridCell(
                            label = "SOC ID",
                            value = socIdText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Security Status Card (3 equal-width rounded badges, typo-free exact labels)
        item {
            val cfg = telemetry.targetConfig
            TelemetryCard(
                title = "Security Status",
                borderColor = sem.cardBorder, spacing = 10.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecurityStatusTile(
                        label = if (cfg?.sbcEnabled == true) "SBC: ACTIVE\n(Secure Boot)" else "SBC: INACTIVE\n(Secure Boot)",
                        active = cfg?.sbcEnabled == true,
                        modifier = Modifier.weight(1f)
                    )
                    SecurityStatusTile(
                        label = if (cfg?.daaEnabled == true) "DAA: ACTIVE\n(DA Auth)" else "DAA: INACTIVE\n(DA Auth)",
                        active = cfg?.daaEnabled == true,
                        modifier = Modifier.weight(1f)
                    )
                    SecurityStatusTile(
                        label = if (cfg?.slaEnabled == true) "SLA: ACTIVE" else "SLA: INACTIVE",
                        active = cfg?.slaEnabled == true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Full-width stacked action buttons
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1.8f)) {
                if (isRunning) {
                    Button(
                        onClick = onCancel,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sem.warningContainer,
                            contentColor = sem.warning
                        ),
                        border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("monitor_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "STOP / CANCEL",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    val primaryLabel = if (
                        snapshot.mode == DeviceMode.FASTBOOT || snapshot.mode == DeviceMode.FASTBOOTD
                    ) {
                        "READ VARS"
                    } else {
                        "AUTO-HANDSHAKE"
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MtkAmberActionBrush)
                    ) {
                        Button(
                            onClick = onConnectHandshake,
                            enabled = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                contentColor = contrastForeground(MtkAmber),
                                disabledContainerColor = Color.Transparent,
                                disabledContentColor = sem.mutedText
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("connect_handshake_button")
                        ) {
                            Icon(Icons.Rounded.Handshake, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = primaryLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                }
                val probeGate = OpGate.evaluate(
                    action = OpAction.PROBE_PRELOADER,
                    deviceMode = snapshot.mode,
                    isBusy = isRunning
                )
                OutlinedButton(
                    onClick = onProbePreloader,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    enabled = probeGate.isAllowed,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, sem.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContentColor = sem.textMuted
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("probe_preloader_button")
                ) {
                    Text(
                        text = "Probe",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                }

                AnimatedVisibility(visible = !telemetry.lastProbeResult.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = sem.consoleBg,
                        border = BorderStroke(1.dp, sem.cardBorder)
                    ) {
                        Text(
                            text = telemetry.lastProbeResult.orEmpty(),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Compact USB Endpoint Metadata (only when attached)
        if (isAttached) {
            item {
                TelemetryCard(
                    title = "USB Interface & Profile",
                    borderColor = sem.cardBorder, spacing = 10.dp) {
                    HardwareTableRow(
                        "Data Interface",
                        snapshot.interfaceId?.let {
                            "IF#$it (0x%02X/0x%02X)".format(
                                snapshot.interfaceClass ?: 0,
                                snapshot.interfaceSubclass ?: 0
                            )
                        } ?: "—"
                    )
                    HardwareTableRow(
                        "Endpoints",
                        "IN ${snapshot.endpointInAddress?.let { "0x%02X".format(it) } ?: "—"} / OUT ${snapshot.endpointOutAddress?.let { "0x%02X".format(it) } ?: "—"}"
                    )
                    HardwareTableRow(
                        "Permission / FD",
                        "${if (snapshot.hasPermission) "GRANTED" else "PENDING"} • fd=${snapshot.fileDescriptor ?: "—"}"
                    )
                    val profile = telemetry.chipProfile
                    val profileText = when {
                        profile != null && profile.daPayloadAddr != null ->
                            "${profile.name} @ ${profile.daPayloadAddr.toHex32()}"
                        profile != null ->
                            "${profile.name} (DA addr from header)"
                        else -> "Read from DA header"
                    }
                    HardwareTableRow(
                        "ChipProfile DA",
                        profileText
                    )
                }
            }
        }

    }
}

@Composable
private fun HardwareTableRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun DeviceGridCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, sem.cardBorder.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SecurityStatusTile(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val corner = (tokens.cardCornerDp - 4.dp).coerceAtLeast(6.dp)
    val bg = if (active) sem.okContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    val border = if (active) sem.ok.copy(alpha = 0.65f) else sem.cardBorder
    val fg = if (active) sem.ok else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(corner))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MaterialTheme.typography.titleSmall.fontFamily,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp
        )
    }
}
