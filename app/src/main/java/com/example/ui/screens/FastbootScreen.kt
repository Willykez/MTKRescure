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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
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
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Switch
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
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.core.storage.StorageManagerHelper
import com.example.ui.components.FastbootGaugeCanvas
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidSwitch
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.TelemetryKeyValue
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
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
    val tokens = LocalAppearanceTokens.current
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
    val showProgress = isRunning || (activeProgress != null && !frozenTransferNote.isNullOrBlank())
    val ratio = activeProgress?.let {
        if (it.totalBytes > 0L) (it.sentBytes.toFloat() / it.totalBytes).coerceIn(0f, 1f) else null
    }
    val remainingSec = if (activeProgress != null && activeProgress.speedMBps > 0.01 && activeProgress.totalBytes > activeProgress.sentBytes) {
        val remainMb = (activeProgress.totalBytes - activeProgress.sentBytes) / (1024.0 * 1024.0)
        (remainMb / activeProgress.speedMBps).toLong().coerceAtLeast(0L)
    } else null

    val unlockedVal = state.vars["unlocked"] ?: "—"
    val slotVal = state.vars["current-slot"]?.let { "_${it.removePrefix("_")}" } ?: "—"
    val maxDlLabel = maxDl?.let { formatByteSize(it) } ?: "—"
    val bottomPad = 14.dp + maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = tokens.horizontalGutterDp,
            end = tokens.horizontalGutterDp,
            top = 8.dp,
            bottom = bottomPad
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacingDp)
    ) {
        // Active transfer gauge OR live compact Fastboot vars strip when connected (zero duplicate DISCONNECTED card)
        if (isRunning) {
            item {
                FastbootGaugeCanvas(
                    progressFraction = ratio,
                    isRunning = true,
                    isConnected = inFastboot || isConnected,
                    isCancelled = isCancelled,
                    isError = isError,
                    title = "Transferring…",
                    subtitle = activeProgress?.phase ?: operationState.label
                )
            }
        } else if (inFastboot || state.vars.isNotEmpty()) {
            item {
                LiquidGlassCard(overridePaddingDp = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactStatMini("Slot", slotVal, sem.blue, Modifier.weight(1f))
                        CompactStatMini(
                            "Unlocked",
                            unlockedVal,
                            when {
                                unlockedVal.equals("yes", true) -> sem.okTeal
                                unlockedVal.equals("no", true) -> sem.warning
                                else -> sem.mutedText
                            },
                            Modifier.weight(1f)
                        )
                        CompactStatMini("Max DL", maxDlLabel, sem.textPrimary, Modifier.weight(1.2f))
                        TextButton(
                            onClick = onReadGetvarAll,
                            enabled = inFastboot,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("fastboot_header_refresh_vars")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Read Vars", modifier = Modifier.size(16.dp))
                        }
                    }
                }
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

        // Concise Image Picker Card
        item {
            LiquidGlassCard(overridePaddingDp = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.pickedImage?.name ?: "Select .img",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (state.pickedImage != null) sem.textPrimary else sem.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.pickedImage != null) {
                            Text(
                                text = buildString {
                                    append(formatByteSize(state.pickedImage.size))
                                    magic?.let { m -> append(" · ${m.badge}") }
                                    sparse?.let { s -> append(" · ${s.format.label}") }
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = sem.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onPickImage,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, sem.cardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = sem.slateButton,
                            contentColor = sem.textPrimary
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("pick_image_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.pickedImage != null) "Change" else ".img", maxLines = 1)
                    }
                }
                if (magicMismatchWarning != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = "Header warning", tint = sem.warning, modifier = Modifier.size(14.dp))
                        Text(magicMismatchWarning, style = MaterialTheme.typography.labelSmall, color = sem.warning)
                    }
                }
                if (exceedsMaxDl) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Exceeds Max DL (${formatByteSize(maxDl)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = sem.warning
                    )
                }
            }
        }

        // Partition Selector Card
        item {
            LiquidGlassCard(overridePaddingDp = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Partition", style = MaterialTheme.typography.titleSmall, color = sem.textPrimary)
                    TextButton(
                        onClick = { showViewAllSheet = true },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("view_all_partitions_link")
                    ) {
                        Text("View All", color = MaterialTheme.colorScheme.primary)
                    }
                }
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
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "$resolvedTarget${if (targetIsProtected) " (PROTECTED)" else ""}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (targetIsProtected) sem.danger else sem.blue
                    )
                }
            }
        }

        // Data-Safe Mode card (fixed semantic Emerald)
        item {
            LiquidGlassCard(
                containerColor = if (state.dataSafeMode) sem.okContainer else null,
                borderColor = if (state.dataSafeMode) sem.ok.copy(alpha = 0.55f) else sem.cardBorder,
                overridePaddingDp = 14.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (state.dataSafeMode) sem.okTeal else sem.mutedText,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Data-Safe Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (state.dataSafeMode) sem.okTeal else sem.warning
                        )
                        Text(
                            text = if (state.dataSafeMode) "Protects userdata" else "Guard paused",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.textSecondary
                        )
                    }
                    LiquidSwitch(
                        checked = state.dataSafeMode,
                        onCheckedChange = onDataSafeModeChange,
                        accentColor = sem.ok,
                        modifier = Modifier.testTag("data_safe_switch")
                    )
                }
            }
        }

        // Progress bar strictly hidden when idle
        if (showProgress && activeProgress != null) {
            item {
                LiquidGlassCard(denseData = true, overridePaddingDp = 12.dp) {
                    val pct = ratio?.let { (it * 100f).toInt() }
                    val progressHeading = when {
                        !frozenTransferNote.isNullOrBlank() && !isRunning -> frozenTransferNote
                        else -> "Flashing $resolvedTarget · ${pct ?: 0}% · ${formatByteSize(activeProgress.sentBytes)} / ${formatByteSize(activeProgress.totalBytes)}"
                    }
                    Text(
                        text = progressHeading,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (!frozenTransferNote.isNullOrBlank() && !isRunning) sem.warning else sem.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio ?: 0f },
                        color = if (!frozenTransferNote.isNullOrBlank() && !isRunning) sem.warning else sem.okTeal,
                        trackColor = sem.cardBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    if (activeProgress.formattedSummary.isNotBlank() || activeProgress.speedMBps > 0.0) {
                        Spacer(Modifier.height(4.dp))
                        val speedLine = if (activeProgress.formattedSummary.isNotBlank()) {
                            activeProgress.formattedSummary
                        } else {
                            val eta = remainingSec?.let { s -> " · %d:%02d left".format(s / 60, s % 60) } ?: ""
                            "%.1f MB/s%s".format(activeProgress.speedMBps, eta)
                        }
                        Text(
                            text = speedLine,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = sem.textSecondary
                        )
                    }
                }
            }
        }

        // Single Primary Flash Button + Compact Secondary Row (Boot Image, Reboot / Fastbootd)
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRunning) {
                    Button(
                        onClick = onCancel,
                        shape = RoundedCornerShape(14.dp),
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
                        Spacer(Modifier.width(8.dp))
                        Text("Cancel Flash", fontWeight = FontWeight.Bold)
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
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (flashGate.isAllowed) MtkEmeraldActionBrush
                                else androidx.compose.ui.graphics.SolidColor(sem.slateButton)
                            )
                    ) {
                        Button(
                            onClick = onFlash,
                            enabled = flashGate.isAllowed,
                            shape = RoundedCornerShape(14.dp),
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
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Flash $resolvedTarget",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Compact Secondary Row: Boot Image & Reboot / Fastbootd
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onBootImage,
                        enabled = !isRunning && state.pickedImage != null,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_boot_image_card")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Boot Image", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showRebootMenu = true },
                        enabled = !isRunning && inFastboot,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_reboot_menu_card")
                    ) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reboot", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    // "View All" Bottom Sheet
    if (showViewAllSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var eraseTarget by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showViewAllSheet = false },
            sheetState = sheetState,
            containerColor = if (tokens.isAmoled) Color(0xFF0A0F18) else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = sem.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("All Partitions", style = MaterialTheme.typography.headlineSmall)

                Text("Slot Suffix", style = MaterialTheme.typography.labelMedium, color = sem.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("_a" to "_a", "_b" to "_b", "" to "None").forEach { (suffix, label) ->
                        FilterChip(
                            selected = !state.useCustomPartition && state.selectedSlot == suffix,
                            onClick = { onSelectSlot(suffix) },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = state.customPartition,
                    onValueChange = onCustomPartitionChange,
                    label = { Text("Custom Partition") },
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
                        .height(48.dp)
                        .testTag("pick_scatter_button")
                ) {
                    Text(state.scatterSummary ?: "Select Scatter (.txt / .xml)", maxLines = 1)
                }

                // Protected partitions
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
                            Text("Protected", style = MaterialTheme.typography.titleSmall, color = sem.danger)
                        }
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
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("protected_chip_$part")
                                ) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = sem.danger, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(part, color = sem.danger, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                if (resolvedTarget.startsWith("vbmeta")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("vbmeta Disable Verity Note", style = MaterialTheme.typography.titleSmall)
                        Switch(
                            checked = state.vbmetaDisableVerityNote,
                            onCheckedChange = onVbmetaToggle,
                            colors = mtkSwitchColors()
                        )
                    }
                }

                HorizontalDivider(color = sem.cardBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fastboot Variables", style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = onReadGetvarAll,
                        enabled = !isRunning && inFastboot,
                        modifier = Modifier.testTag("read_getvar_all_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Read")
                    }
                }
                if (state.vars.isEmpty()) {
                    Text("None read", style = MaterialTheme.typography.bodySmall, color = sem.textSecondary)
                } else {
                    state.vars.entries.take(16).forEach { (k, v) ->
                        TelemetryKeyValue(k, v, valueColor = sem.brom)
                    }
                }

                Text("Reboot", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "reboot" to "System",
                        "reboot-bootloader" to "Bootloader",
                        "reboot-fastboot" to "FastbootD",
                        "reboot-recovery" to "Recovery",
                        "powerdown" to "Power Off"
                    ).forEach { (cmd, label) ->
                        FilterChip(
                            selected = false,
                            enabled = !isRunning && inFastboot,
                            onClick = {
                                showViewAllSheet = false
                                onRebootCommand(cmd)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.danger, modifier = Modifier.size(16.dp))
                        Text("Single-Partition Erase", style = MaterialTheme.typography.bodySmall, color = sem.danger)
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
                        label = { Text("Partition") },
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Erase", color = sem.danger)
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showRebootMenu) {
        AlertDialog(
            onDismissRequest = { showRebootMenu = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            title = { Text("Reboot", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "System" to "reboot",
                        "Bootloader" to "reboot-bootloader",
                        "FastbootD" to "reboot-fastboot",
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
                                contentColor = if (wire == "powerdown") sem.danger else sem.textPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .let { m -> if (wire == "reboot-fastboot") m.testTag("reboot_reboot_fastboot_chip") else m }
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
private fun CompactStatMini(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = sem.textSecondary, maxLines = 1)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PartitionPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val primary = MaterialTheme.colorScheme.primary
    val bg = if (selected) primary else sem.surfaceCard
    val border = if (selected) primary else sem.cardBorder
    val fg = if (selected) ContrastVerifier.bestForegroundFor(primary) else sem.textPrimary

    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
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
            color = fg,
            maxLines = 1,
            softWrap = false
        )
    }
}
