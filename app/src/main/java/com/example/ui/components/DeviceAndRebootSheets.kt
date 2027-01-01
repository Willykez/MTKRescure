package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.model.ModeCapability
import com.example.core.model.RebootActionSpec
import com.example.core.model.RebootTarget
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.GlassAlertDialog as AlertDialog
import com.example.ui.components.GlassSurface as Surface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground

/**
 * Unified USB device list bottom sheet launched from the top-bar status pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceListSheet(
    devices: List<UsbDeviceSnapshot>,
    activeDeviceName: String,
    onSelectDevice: (String) -> Unit,
    onScan: () -> Unit,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current

    LiquidBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (devices.isEmpty()) "USB Devices" else "USB Devices (${devices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = sem.textPrimary
                )
                IconButton(
                    onClick = onScan,
                    modifier = Modifier.testTag("device_sheet_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Scan USB devices",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (devices.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, sem.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UsbOff,
                            contentDescription = null,
                            tint = sem.danger,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "No Device",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = sem.textPrimary
                            )
                            Text(
                                text = "Attach via USB OTG and tap scan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.textSecondary
                            )
                        }
                    }
                }
            } else {
                devices.forEachIndexed { idx, dev ->
                    val isCurrent = dev.deviceName == activeDeviceName && dev.isConnected
                    val modeColor = modeAccentColor(dev.mode)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                onSelectDevice(dev.deviceName)
                                onDismiss()
                            }
                            .testTag("device_sheet_item_$idx"),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isCurrent) modeColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = if (isCurrent) 1.2.dp else 1.dp,
                            color = if (isCurrent) modeColor.copy(alpha = 0.65f) else sem.cardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(modeColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isCurrent) Icons.Rounded.CheckCircle else Icons.Rounded.Usb,
                                    contentDescription = null,
                                    tint = modeColor,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = ModeCapability.shortModeName(dev.mode),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = modeColor,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "%04X:%04X".format(dev.vendorId, dev.productId),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = sem.textSecondary,
                                        maxLines = 1
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(dev.productName?.takeIf { it.isNotBlank() } ?: "USB Device")
                                        append(" · ")
                                        append(if (dev.hasPermission) "Permitted" else "Needs permission")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val btnLabel = when {
                                isCurrent -> "Active"
                                dev.hasPermission -> "Connect"
                                else -> "Allow"
                            }
                            OutlinedButton(
                                onClick = {
                                    onSelectDevice(dev.deviceName)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                border = BorderStroke(1.dp, modeColor.copy(alpha = 0.55f)),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(
                                    text = btnLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = modeColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Unified 5-target Reboot menu bottom sheet (fixed order: System, Recovery, Bootloader, Fastbootd, Power Off).
 * Unsupported targets stay visible, dimmed, with a short muted tag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RebootMenuSheet(
    deviceMode: DeviceMode,
    hasActiveDaSession: Boolean,
    isTransferActive: Boolean,
    adbShellWired: Boolean = false,
    onSelectTarget: (RebootTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val targets = remember(deviceMode, hasActiveDaSession, adbShellWired) {
        ModeCapability.evaluateRebootTargets(
            mode = deviceMode,
            hasActiveDaSession = hasActiveDaSession,
            adbShellWired = adbShellWired
        )
    }
    var pendingConfirm by remember { mutableStateOf<RebootActionSpec?>(null) }

    LiquidBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Reboot",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = sem.textPrimary
                )
                Text(
                    text = ModeCapability.shortModeName(deviceMode),
                    style = MaterialTheme.typography.labelMedium,
                    color = modeAccentColor(deviceMode),
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.55f))

            targets.forEach { spec ->
                val isPowerOff = spec.target == RebootTarget.POWER_OFF
                val accent = when {
                    !spec.supported -> sem.mutedText
                    isPowerOff -> sem.danger
                    else -> MaterialTheme.colorScheme.primary
                }
                val icon: ImageVector = when (spec.target) {
                    RebootTarget.SYSTEM -> Icons.Rounded.RestartAlt
                    RebootTarget.RECOVERY -> Icons.Rounded.Security
                    RebootTarget.BOOTLOADER -> Icons.Rounded.Memory
                    RebootTarget.FASTBOOTD -> Icons.Rounded.SettingsApplications
                    RebootTarget.POWER_OFF -> Icons.Rounded.PowerSettingsNew
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (spec.supported) 1f else 0.52f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = spec.supported) {
                            val needsConfirm = isTransferActive || (spec.requiresActiveDaConfirm && hasActiveDaSession)
                            if (needsConfirm) {
                                pendingConfirm = spec
                            } else {
                                onDismiss()
                                onSelectTarget(spec.target)
                            }
                        }
                        .testTag(spec.target.testTag),
                    shape = RoundedCornerShape(16.dp),
                    color = if (spec.supported && isPowerOff) {
                        sem.dangerContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (spec.supported) accent.copy(alpha = 0.42f) else sem.cardBorder.copy(alpha = 0.45f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = spec.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (spec.supported) {
                                if (isPowerOff) sem.danger else sem.textPrimary
                            } else {
                                sem.textSecondary
                            },
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!spec.supported && spec.disabledTag.isNotEmpty()) {
                            Text(
                                text = spec.disabledTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.mutedText,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }

    pendingConfirm?.let { spec ->
        val reason = if (isTransferActive) {
            "Interrupt the active transfer and send ${spec.label}?"
        } else {
            "End the active DA session and power off the device?"
        }
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            title = { Text("Confirm ${spec.label}") },
            text = { Text(reason, style = MaterialTheme.typography.bodySmall, color = sem.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirm = null
                        onDismiss()
                        onSelectTarget(spec.target)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (spec.target == RebootTarget.POWER_OFF) sem.danger else MaterialTheme.colorScheme.primary,
                        contentColor = contrastForeground(
                            if (spec.target == RebootTarget.POWER_OFF) sem.danger else MaterialTheme.colorScheme.primary
                        )
                    )
                ) {
                    Text(spec.label, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
internal fun modeAccentColor(mode: DeviceMode): Color {
    val sem = LocalTelemetryColors.current
    return when (mode) {
        DeviceMode.DISCONNECTED -> sem.danger
        DeviceMode.BROM -> sem.brom
        DeviceMode.PRELOADER -> sem.warning
        DeviceMode.FASTBOOT -> sem.ok
        DeviceMode.FASTBOOTD -> sem.cancel
        DeviceMode.QUALCOMM_EDL -> sem.warning
        DeviceMode.ADB, DeviceMode.ADB_RECOVERY, DeviceMode.ADB_SIDELOAD -> sem.blue
        DeviceMode.UNKNOWN_USB -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}
