package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.AbSlotInfo
import com.example.core.model.BootControlSource
import com.example.core.model.BootControlStatus
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.core.state.GateResult
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.components.OpGateReasonLine
import com.example.ui.theme.LocalTelemetryColors

@Composable
fun AbSlotsView(
    bootControl: BootControlStatus,
    deviceMode: DeviceMode,
    operationState: OperationState,
    onRefresh: () -> Unit,
    onSetSlotActive: (String) -> Unit,
    onCancelOp: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val isRunning = operationState is OperationState.Running
    val inFastboot = deviceMode == DeviceMode.FASTBOOT || deviceMode == DeviceMode.FASTBOOTD
    var subTab by remember { mutableIntStateOf(0) } // 0=Status, 1=A/B Slot, 2=Security

    val tokens = LocalAppearanceTokens.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = tokens.horizontalGutterDp,
            end = tokens.horizontalGutterDp,
            top = 8.dp,
            bottom = 8.dp + tokens.extraBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacingDp)
    ) {
        if (operationState !is OperationState.Idle) {
            item {
                OperationStatusBanner(
                    state = operationState,
                    onCancel = onCancelOp,
                    onDismiss = onDismissStatus
                )
            }
        }

        // Sub-tab segmented switch: [ Status ] [ A/B Slot ] [ Security ]
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = sem.bottomBarBg,
                border = BorderStroke(1.dp, sem.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("STATUS", "A/B SLOT", "SECURITY").forEachIndexed { idx, label ->
                        val active = subTab == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { subTab = idx }
                                .testTag("ab_subtab_$idx"),
                            color = if (active) sem.okContainer else Color.Transparent,
                            border = if (active) BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.65f)) else null,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) sem.okTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        when (subTab) {
            0 -> {
                item {
                    TelemetryCard(
                        title = "BootControl Status",
                        borderColor = if (inFastboot) sem.okTeal.copy(alpha = 0.6f) else sem.cardBorder,
                        trailing = {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (inFastboot) sem.okContainer else sem.warningContainer,
                                border = BorderStroke(1.dp, if (inFastboot) sem.okTeal.copy(alpha = 0.5f) else sem.warning.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = if (inFastboot) "FASTBOOT LIVE" else bootControl.source.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (inFastboot) sem.okTeal else sem.warning,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (inFastboot) sem.okContainer.copy(alpha = 0.6f) else sem.warningContainer,
                                border = BorderStroke(1.dp, if (inFastboot) sem.okTeal.copy(alpha = 0.4f) else sem.warning.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (inFastboot) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = if (inFastboot) sem.okTeal else sem.warning,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (bootControl.source == BootControlSource.FASTBOOT) {
                                            bootControl.infoMessage
                                        } else if (inFastboot) {
                                            "Fastboot connected — tap Refresh to read live A/B slot telemetry."
                                        } else {
                                            bootControl.infoMessage
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            SlotMetaRow("Offset / Source", bootControl.offsetHex)
                            SlotMetaRow("Slot count", bootControl.slotCount)
                            SlotMetaRow("Next Boot Slot", bootControl.nextBootSlot)
                            SlotMetaRow("Current Slot Suffix", bootControl.currentSlotSuffix)
                            SlotMetaRow("CRC32", bootControl.crc32Hex)
                            bootControl.lastVerifiedAt?.let {
                                SlotMetaRow("Last verified", it)
                            }
                        }
                    }
                }
                item {
                    val refreshGate = OpGate.evaluate(
                        action = OpAction.READ_FASTBOOT_VARS,
                        deviceMode = deviceMode,
                        isBusy = isRunning
                    )
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = refreshGate.isAllowed,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (inFastboot) sem.okTeal.copy(alpha = 0.7f) else sem.cardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (inFastboot) sem.okContainer else sem.slateButton,
                            contentColor = if (inFastboot) sem.okTeal else MaterialTheme.colorScheme.onSurface,
                            disabledContentColor = sem.textMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("refresh_bootcontrol_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("REFRESH BOOTCONTROL", fontWeight = FontWeight.SemiBold)
                    }
                    OpGateReasonLine(gate = refreshGate)
                }
            }

            1 -> {
                item {
                    Text(
                        text = "Slot switching sends set_active:a/b in Fastboot (or updates BootControl metadata in DA mode), then performs read-back verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item {
                    val slotAGate = OpGate.evaluate(
                        action = OpAction.SET_SLOT_ACTIVE,
                        deviceMode = deviceMode,
                        isBusy = isRunning
                    )
                    SlotDetailCard(
                        title = "SLOT A",
                        slot = bootControl.slotA,
                        isCurrent = bootControl.currentSlotSuffix.equals("_a", ignoreCase = true),
                        gate = slotAGate,
                        onSetActive = { onSetSlotActive("a") }
                    )
                }
                item {
                    val slotBGate = OpGate.evaluate(
                        action = OpAction.SET_SLOT_ACTIVE,
                        deviceMode = deviceMode,
                        isBusy = isRunning
                    )
                    SlotDetailCard(
                        title = "SLOT B",
                        slot = bootControl.slotB,
                        isCurrent = bootControl.currentSlotSuffix.equals("_b", ignoreCase = true),
                        gate = slotBGate,
                        onSetActive = { onSetSlotActive("b") }
                    )
                }
            }

            else -> {
                item {
                    TelemetryCard(title = "Bootloader Security State", borderColor = sem.cardBorder) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = sem.blue)
                            Text(
                                text = "Read-Only Verification Telemetry",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        SlotMetaRow("unlocked", bootControl.bootloaderUnlocked)
                        SlotMetaRow("verifiedbootstate", bootControl.verifiedBootState)
                        SlotMetaRow("secure", bootControl.secureBoot)
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = sem.consoleBg,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = bootControl.flashLockNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun SlotDetailCard(
    title: String,
    slot: AbSlotInfo,
    isCurrent: Boolean,
    gate: GateResult,
    onSetActive: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val enabled = gate.isAllowed
    TelemetryCard(
        title = title,
        borderColor = if (isCurrent) sem.okTeal.copy(alpha = 0.7f) else sem.cardBorder,
        trailing = {
            if (isCurrent) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = sem.okContainer,
                    border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "ACTIVE",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        fontWeight = FontWeight.Bold,
                        color = sem.okTeal,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) {
        SlotMetaRow("Priority", slot.priority)
        SlotMetaRow("Tries remaining", slot.triesRemaining)
        SlotMetaRow("Successful boot", slot.successfulBoot)
        SlotMetaRow("Bootable", slot.bootable)
        SlotMetaRow("Verity", slot.verity)
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onSetActive,
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isCurrent) sem.okContainer else sem.blueContainer,
                contentColor = if (isCurrent) sem.okTeal else sem.blue,
                disabledContainerColor = sem.slateButton.copy(alpha = 0.5f),
                disabledContentColor = sem.mutedText
            ),
            border = BorderStroke(1.dp, if (enabled) (if (isCurrent) sem.okTeal else sem.blue).copy(alpha = 0.6f) else sem.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("set_slot_${slot.suffix}_active_button")
        ) {
            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("SET $title ACTIVE", fontWeight = FontWeight.SemiBold)
        }
        OpGateReasonLine(gate = gate)
    }
}

@Composable
private fun SlotMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
