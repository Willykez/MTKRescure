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
    val bottomPad = 14.dp + maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)
    val hGutter = tokens.horizontalGutterDp
    val vGap = tokens.sectionSpacingDp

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

        // Subtle Rescue Guide & ADB Target Files shortcut row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenRescueGuide,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, sem.cardBorder),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("monitor_rescue_guide_button")
                ) {
                    Icon(Icons.Rounded.MedicalServices, contentDescription = null, tint = sem.okTeal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rescue Guide", fontSize = 12.sp, maxLines = 1)
                }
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

        // Fastboot Slot / Unlocked / Max DL quick card when in Fastboot or vars are populated
        if (snapshot.mode == DeviceMode.FASTBOOT || snapshot.mode == DeviceMode.FASTBOOTD || fastbootVars.isNotEmpty()) {
            item {
                val slotVal = fastbootVars["current-slot"]?.let { "_${it.removePrefix("_")}" } ?: "—"
                val unlockedVal = fastbootVars["unlocked"] ?: "—"
                val maxDlLabel = maxDownloadSizeBytes?.let { formatByteSize(it) } ?: "—"
                LiquidGlassCard(overridePaddingDp = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DeviceGridCell("Slot", slotVal, Modifier.weight(1f), sem.blue)
                        DeviceGridCell(
                            "Unlocked",
                            unlockedVal,
                            Modifier.weight(1f),
                            when {
                                unlockedVal.equals("yes", true) -> sem.okTeal
                                unlockedVal.equals("no", true) -> sem.warning
                                else -> sem.mutedText
                            }
                        )
                        DeviceGridCell("Max DL", maxDlLabel, Modifier.weight(1.2f))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onReadGetvarAll,
                        enabled = !isRunning && (snapshot.mode == DeviceMode.FASTBOOT || snapshot.mode == DeviceMode.FASTBOOTD),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("device_read_vars_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Read Vars")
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
                        "READ FASTBOOT VARS"
                    } else {
                        "WAIT & AUTO-HANDSHAKE"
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

                val probeGate = OpGate.evaluate(
                    action = OpAction.PROBE_PRELOADER,
                    deviceMode = snapshot.mode,
                    isBusy = isRunning
                )
                OutlinedButton(
                    onClick = onProbePreloader,
                    enabled = probeGate.isAllowed,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, sem.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContentColor = sem.textMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("probe_preloader_button")
                ) {
                    Text(
                        text = "Probe Fastboot",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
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

        item { Spacer(modifier = Modifier.height(6.dp)) }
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
