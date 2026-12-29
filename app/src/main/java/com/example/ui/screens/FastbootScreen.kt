package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.example.core.fastboot.FastbootEngine
import com.example.core.fastboot.ImageFormat
import com.example.core.model.AttemptStatus
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.storage.StorageManagerHelper
import com.example.ui.components.FastbootGaugeCanvas
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TelemetryKeyValue
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.core.usb.UsbTransport
import com.example.ui.components.OpGateReasonLine
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkEmerald
import com.example.ui.theme.MtkEmeraldActionBrush
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkSwitchColors
import com.example.ui.theme.mtkTextFieldColors
import com.example.ui.viewmodel.FastbootUiState

private data class PartitionOption(
    val label: String,
    val base: String,
    val slot: String
)

private val SAFE_PARTITION_OPTIONS = listOf(
    PartitionOption("vendor_boot_a", "vendor_boot", "_a"),
    PartitionOption("vendor_boot_b", "vendor_boot", "_b"),
    PartitionOption("boot", "boot", ""),
    PartitionOption("recovery", "recovery", ""),
    PartitionOption("vbmeta", "vbmeta", ""),
    PartitionOption("system", "system", "")
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FastbootScreen(
    state: FastbootUiState,
    deviceMode: DeviceMode,
    isConnected: Boolean,
    operationState: OperationState,
    frozenTransferNote: String?,
    onPickImage: () -> Unit,
    onPickScatter: () -> Unit,
    onSelectBasePartition: (String) -> Unit,
    onSelectSlot: (String) -> Unit,
    onCustomPartitionChange: (String) -> Unit,
    onDataSafeModeChange: (Boolean) -> Unit,
    onVbmetaToggle: (Boolean) -> Unit,
    onBootImage: () -> Unit,
    onFlash: () -> Unit,
    onErasePartition: (String) -> Unit,
    onReadGetvarAll: () -> Unit,
    onRebootCommand: (String) -> Unit,
    onToggleAdvanced: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val isRunning = operationState is OperationState.Running
    val isCancelled = operationState is OperationState.Failed && operationState.error.status == AttemptStatus.CANCELLED
    val isError = operationState is OperationState.Failed && operationState.error.status != AttemptStatus.CANCELLED
    val inFastboot = deviceMode == DeviceMode.FASTBOOT || deviceMode == DeviceMode.FASTBOOTD

    var showViewAllSheet by remember { mutableStateOf(false) }
    var showRebootMenu by remember { mutableStateOf(false) }

    val resolvedTarget = state.resolvedPartition
    val targetIsProtected = FastbootEngine.isProtectedPartition(resolvedTarget)
    val maxDl = state.maxDownloadSizeBytes
    val sparse = state.sparseInfo
    val magic = state.imageMagic
    val magicMismatchWarning = remember(resolvedTarget, magic) {
        if (magic != null) StorageManagerHelper.checkPartitionMagicWarning(resolvedTarget, magic) else null
    }
    val exceedsMaxDl = maxDl != null && maxDl > 0L && (
        (sparse != null && sparse.fileSize > maxDl) ||
            (sparse?.format == ImageFormat.RAW && sparse.expandedSize > maxDl)
        )

    val activeProgress = state.progress
    val ratio = activeProgress?.let {
        if (it.totalBytes > 0L) (it.sentBytes.toFloat() / it.totalBytes).coerceIn(0f, 1f) else null
    }
    val remainingSec = if (activeProgress != null && activeProgress.speedMBps > 0.01 && activeProgress.totalBytes > activeProgress.sentBytes) {
        val remainMb = (activeProgress.totalBytes - activeProgress.sentBytes) / (1024.0 * 1024.0)
        (remainMb / activeProgress.speedMBps).toLong().coerceAtLeast(0L)
    } else null

    val modePillColor = when (deviceMode) {
        DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD -> sem.okTeal
        DeviceMode.PRELOADER, DeviceMode.BROM -> sem.warning
        else -> sem.danger
    }
    val unlockedVal = state.vars["unlocked"] ?: "—"
    val slotVal = state.vars["current-slot"]?.let { "_${it.removePrefix("_")}" } ?: "—"
    val maxDlLabel = maxDl?.let { formatByteSize(it) } ?: "—"
    val flashEnabled = state.pickedImage != null && (!state.dataSafeMode || !targetIsProtected)

    val tokens = LocalAppearanceTokens.current
    val bottomPad = 10.dp + tokens.extraBottomPadding
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = tokens.horizontalGutterDp,
            end = tokens.horizontalGutterDp,
            top = 10.dp,
            bottom = bottomPad
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacingDp)
    ) {
        // Show glowing circular gauge ONLY while actively transferring; otherwise compact live status header
        item {
            if (isRunning) {
                FastbootGaugeCanvas(
                    progressFraction = ratio,
                    isRunning = true,
                    isConnected = inFastboot || isConnected,
                    isCancelled = isCancelled,
                    isError = isError,
                    title = "Transferring…",
                    subtitle = activeProgress?.phase ?: operationState.label
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (inFastboot) sem.okTeal.copy(alpha = 0.45f) else sem.cardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = modePillColor.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, modePillColor.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = if (inFastboot) deviceMode.label else "DISCONNECTED",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = modePillColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = if (inFastboot) "Ready" else "Attach Fastboot",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(
                                onClick = onReadGetvarAll,
                                enabled = !isRunning && inFastboot,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("fastboot_header_refresh_vars")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Vars", fontSize = 11.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactStatusPill("Slot", slotVal, sem.blue, Modifier.weight(1f))
                            CompactStatusPill(
                                "Unlocked",
                                unlockedVal,
                                when {
                                    unlockedVal.equals("yes", true) -> sem.okTeal
                                    unlockedVal.equals("no", true) -> sem.warning
                                    else -> sem.mutedText
                                },
                                Modifier.weight(1f)
                            )
                            CompactStatusPill("Max DL", maxDlLabel, MaterialTheme.colorScheme.onSurface, Modifier.weight(1.25f))
                        }
                    }
                }
            }
        }

        // 3-Card Quick Action Row: Boot Image (Temp), Flash Partition, Reboot Menu
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionCard(
                    title = "Boot Image",
                    subtitle = "Temp RAM",
                    icon = Icons.Rounded.PlayArrow,
                    accent = sem.blue,
                    enabled = !isRunning && state.pickedImage != null,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_boot_image_card"),
                    onClick = onBootImage
                )
                QuickActionCard(
                    title = "Flash",
                    subtitle = resolvedTarget.take(12),
                    icon = Icons.Rounded.Bolt,
                    accent = sem.okTeal,
                    enabled = !isRunning && flashEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_flash_card"),
                    onClick = onFlash
                )
                QuickActionCard(
                    title = "Reboot",
                    subtitle = "Power menu",
                    icon = Icons.Rounded.PowerSettingsNew,
                    accent = sem.warning,
                    enabled = !isRunning && inFastboot,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_reboot_menu_card"),
                    onClick = { showRebootMenu = true }
                )
            }
        }

        if (operationState !is OperationState.Idle && !isRunning) {
            item {
                OperationStatusBanner(
                    state = operationState,
                    onCancel = onCancel,
                    onDismiss = onDismissStatus
                )
            }
        }

        // Compact Image File Picker Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, sem.cardBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.pickedImage?.name ?: "No .img file selected",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (state.pickedImage != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.pickedImage?.let {
                                    buildString {
                                        append(formatByteSize(it.size))
                                        magic?.let { m -> append(" • ${m.badge}") }
                                        sparse?.let { s -> append(" • ${s.format.label}") }
                                    }
                                } ?: "Tap to browse storage or use SAF fallback",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onPickImage,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = sem.slateButton,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.testTag("pick_image_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(".img", maxLines = 1)
                        }
                    }
                    if (magicMismatchWarning != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Header warning",
                                tint = sem.warning,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = magicMismatchWarning,
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.warning
                            )
                        }
                    }
                    if (exceedsMaxDl) {
                        Text(
                            text = "Warning: exceeds max-download-size (${formatByteSize(maxDl)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.warning
                        )
                    }
                }
            }
        }

        // Target Partition Card (safe partitions only on main card; protected inside View All)
        item {
            TelemetryCard(
                title = "Target Partition",
                borderColor = sem.cardBorder,
                trailing = {
                    Text(
                        text = "View All",
                        style = MaterialTheme.typography.labelLarge,
                        color = sem.blue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showViewAllSheet = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("view_all_partitions_link")
                    )
                }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SAFE_PARTITION_OPTIONS.forEach { opt ->
                        val selected = !state.useCustomPartition && resolvedTarget == opt.label
                        PartitionPillChip(
                            label = opt.label,
                            selected = selected,
                            onClick = {
                                onSelectBasePartition(opt.base)
                                onSelectSlot(opt.slot)
                            }
                        )
                    }
                }
                if (state.useCustomPartition && state.customPartition.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Custom target: $resolvedTarget${if (targetIsProtected) " (PROTECTED)" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if (targetIsProtected) sem.danger else sem.blue
                    )
                }
            }
        }

        // DATA-SAFE MODE ACTIVE • USERDATA PROTECTED Emerald Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (state.dataSafeMode) sem.okContainer else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (state.dataSafeMode) sem.ok.copy(alpha = 0.55f) else sem.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (state.dataSafeMode) sem.okTeal else sem.mutedText,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (state.dataSafeMode) "DATA-SAFE MODE ACTIVE • USERDATA PROTECTED"
                            else "DATA-SAFE GUARD PAUSED",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MaterialTheme.typography.titleSmall.fontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (state.dataSafeMode) sem.okTeal else sem.warning
                        )
                        Text(
                            text = "Flashing restricted to boot / vendor_boot / recovery / vbmeta",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.dataSafeMode,
                        onCheckedChange = onDataSafeModeChange,
                        colors = mtkSwitchColors(sem.ok),
                        modifier = Modifier.testTag("data_safe_switch")
                    )
                }
            }
        }

        // Progress Section (real values only; clean idle readout when not flashing)
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val pct = ratio?.let { (it * 100f).toInt() }
                val progressHeading = when {
                    activeProgress != null && !frozenTransferNote.isNullOrBlank() && !isRunning -> frozenTransferNote
                    activeProgress != null -> "Flashing $resolvedTarget: ${pct ?: 0}% • ${formatByteSize(activeProgress.sentBytes)} / ${formatByteSize(activeProgress.totalBytes)}"
                    else -> "No active transfer • Target: $resolvedTarget"
                }
                Text(
                    text = progressHeading,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = if (!frozenTransferNote.isNullOrBlank() && !isRunning) sem.warning
                    else MaterialTheme.colorScheme.onSurface
                )
                LinearProgressIndicator(
                    progress = { ratio ?: 0f },
                    color = if (!frozenTransferNote.isNullOrBlank() && !isRunning) sem.warning else sem.okTeal,
                    trackColor = sem.cardBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                val speedLine = when {
                    activeProgress != null && activeProgress.formattedSummary.isNotBlank() -> activeProgress.formattedSummary
                    activeProgress != null && activeProgress.speedMBps > 0.0 -> {
                        val eta = remainingSec?.let { s -> " • %d:%02d remaining".format(s / 60, s % 60) } ?: ""
                        "%.1f MB/s%s".format(activeProgress.speedMBps, eta)
                    }
                    else -> "USB streaming buffer: 64 KiB chunks"
                }
                Text(
                    text = speedLine,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            .testTag("fastboot_stop_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("STOP / CANCEL FLASH", fontWeight = FontWeight.Bold)
                    }
                } else {
                    val unlockedState = state.vars["unlocked"]?.lowercase()?.let {
                        when (it) {
                            "yes", "true", "1" -> true
                            "no", "false", "0" -> false
                            else -> null
                        }
                    }
                    val flashGate = OpGate.evaluate(
                        action = OpAction.FLASH_SINGLE_PARTITION,
                        deviceMode = deviceMode,
                        isBusy = isRunning,
                        unlocked = unlockedState,
                        hasRequiredFile = state.pickedImage != null,
                        dataSafeMode = state.dataSafeMode,
                        targetIsProtected = targetIsProtected
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (flashGate.isAllowed) MtkEmeraldActionBrush
                                else androidx.compose.ui.graphics.SolidColor(sem.slateButton)
                            )
                    ) {
                        Button(
                            onClick = onFlash,
                            enabled = flashGate.isAllowed,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                contentColor = contrastForeground(MtkEmerald),
                                disabledContainerColor = Color.Transparent,
                                disabledContentColor = sem.textMuted
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("flash_partition_button")
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "FLASH PARTITION",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    OpGateReasonLine(gate = flashGate)
                }

                val rebootGate = OpGate.evaluate(
                    action = OpAction.REBOOT_FASTBOOTD,
                    deviceMode = deviceMode,
                    isBusy = isRunning
                )
                OutlinedButton(
                    onClick = { onRebootCommand("reboot-fastboot") },
                    enabled = rebootGate.isAllowed,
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
                        .testTag("reboot_reboot_fastboot_chip")
                ) {
                    Text(
                        text = "REBOOT TO FASTBOOTD",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                OpGateReasonLine(gate = rebootGate)
            }
        }

        item { Spacer(modifier = Modifier.height(6.dp)) }
    }

    // "View All" Bottom Sheet: slot selectors, scatter, getvar:all, reboot options, locked protected partitions
    if (showViewAllSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var eraseTarget by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showViewAllSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = sem.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("All Partitions & Fastboot Tools", style = MaterialTheme.typography.headlineSmall)

                // Slot selector
                Text("Active Slot Suffix", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("_a" to "Slot A (_a)", "_b" to "Slot B (_b)", "" to "No suffix").forEach { (suffix, label) ->
                        FilterChip(
                            selected = !state.useCustomPartition && state.selectedSlot == suffix,
                            onClick = { onSelectSlot(suffix) },
                            label = { Text(label) }
                        )
                    }
                }

                // Custom partition & Scatter
                OutlinedTextField(
                    value = state.customPartition,
                    onValueChange = onCustomPartitionChange,
                    label = { Text("Custom Partition Override") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    colors = mtkTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_partition_input")
                )
                OutlinedButton(
                    onClick = onPickScatter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_scatter_button")
                ) {
                    Text(state.scatterSummary ?: "Select Scatter (.txt / .xml)", maxLines = 1)
                }

                // Locked Protected Partitions (userdata, metadata, preloader)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = sem.dangerContainer,
                    border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = sem.danger, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Protected Partitions (Locked)",
                                style = MaterialTheme.typography.titleSmall,
                                color = sem.danger
                            )
                        }
                        Text(
                            text = "Tap to trigger typed-name confirmation guard. Never flashed directly in Data-Safe Mode.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("userdata", "metadata", "preloader").forEach { part ->
                                OutlinedButton(
                                    onClick = {
                                        onCustomPartitionChange(part)
                                        showViewAllSheet = false
                                        onFlash()
                                    },
                                    enabled = !isRunning && state.pickedImage != null,
                                    border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.65f)),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("protected_chip_$part")
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = sem.danger, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(part, color = sem.danger, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // vbmeta reminder toggle
                if (resolvedTarget.startsWith("vbmeta")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("vbmeta Disable Verity Reminder", style = MaterialTheme.typography.titleSmall)
                            Text("Logs byte 0x7B patching note before flash.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.vbmetaDisableVerityNote,
                            onCheckedChange = onVbmetaToggle,
                            colors = mtkSwitchColors()
                        )
                    }
                }

                HorizontalDivider(color = sem.cardBorder)

                // getvar:all table
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fastboot Variables (getvar:all)", style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = onReadGetvarAll,
                        enabled = !isRunning,
                        modifier = Modifier.testTag("read_getvar_all_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Read")
                    }
                }
                if (state.vars.isEmpty()) {
                    Text("No variables read yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    state.vars.entries.take(16).forEach { (k, v) ->
                        TelemetryKeyValue(k, v, valueColor = sem.brom)
                    }
                }

                // Reboot controls
                Text("Reboot Controls", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "reboot" to "Reboot",
                        "reboot-bootloader" to "Bootloader",
                        "reboot-fastboot" to "fastbootd",
                        "reboot-recovery" to "Recovery",
                        "powerdown" to "Power Off"
                    ).forEach { (cmd, label) ->
                        FilterChip(
                            selected = false,
                            enabled = !isRunning,
                            onClick = {
                                showViewAllSheet = false
                                onRebootCommand(cmd)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                // Advanced single-partition erase
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.danger, modifier = Modifier.size(16.dp))
                        Text("Unlock Single-Partition Erase", style = MaterialTheme.typography.bodySmall, color = sem.danger)
                    }
                    Switch(
                        checked = state.advancedUnlocked,
                        onCheckedChange = onToggleAdvanced,
                        colors = mtkSwitchColors(sem.danger)
                    )
                }
                if (state.advancedUnlocked) {
                    OutlinedTextField(
                        value = eraseTarget,
                        onValueChange = { eraseTarget = it },
                        label = { Text("Partition to erase") },
                        singleLine = true,
                        colors = mtkTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            showViewAllSheet = false
                            onErasePartition(eraseTarget)
                        },
                        enabled = !isRunning && eraseTarget.isNotBlank(),
                        border = BorderStroke(1.dp, sem.danger),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Erase Partition", color = sem.danger)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
    if (showRebootMenu) {
        AlertDialog(
            onDismissRequest = { showRebootMenu = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            title = { Text("Reboot / Power Menu", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "System" to "reboot",
                        "Bootloader (Fastboot)" to "reboot-bootloader",
                        "FastbootD (Userspace)" to "reboot-fastboot",
                        "Recovery" to "reboot-recovery",
                        "Power Off" to "powerdown"
                    ).forEach { (label, wire) ->
                        OutlinedButton(
                            onClick = {
                                showRebootMenu = false
                                onRebootCommand(wire)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (wire == "powerdown") sem.danger.copy(alpha = 0.55f) else sem.cardBorder
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (wire == "powerdown") sem.danger else MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(label, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRebootMenu = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun CompactStatusPill(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (enabled) accent.copy(alpha = 0.5f) else sem.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (enabled) accent else sem.mutedText,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else sem.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 9.sp,
                fontFamily = JetBrainsMonoFontFamily,
                color = if (enabled) accent else sem.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PartitionPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest
    val border = if (selected) MaterialTheme.colorScheme.primary else sem.cardBorder
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg
        )
    }
}
