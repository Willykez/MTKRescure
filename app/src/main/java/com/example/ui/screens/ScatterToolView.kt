package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.ScatterFilter
import com.example.core.model.ScatterFlashMode
import com.example.core.model.formatByteSize
import com.example.core.mtk.SafetyTier
import com.example.core.mtk.ScatterPartition
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.components.LazyListFastScroll
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.OpGateReasonLine
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkEmerald
import com.example.ui.theme.MtkEmeraldActionBrush
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkSwitchColors
import com.example.ui.theme.mtkTextFieldColors
import com.example.ui.viewmodel.ScatterUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScatterToolView(
    state: ScatterUiState,
    deviceMode: DeviceMode,
    operationState: OperationState,
    onPickScatterFolder: () -> Unit,
    onPickScatterFile: () -> Unit,
    onModeChange: (ScatterFlashMode) -> Unit,
    onFirmwareUpgradeToggle: (Boolean) -> Unit,
    onFilterChange: (ScatterFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onTogglePartition: (String) -> Unit,
    onSelectRecommended: () -> Unit,
    onClearSelection: () -> Unit,
    onReviewFlash: () -> Unit,
    onDismissReview: () -> Unit,
    onConfirmFlash: () -> Unit,
    onCancelOp: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val isRunning = operationState is OperationState.Running

    val tokens = LocalAppearanceTokens.current
    val bottomClearance = maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)
    val listState = rememberLazyListState()
    val visiblePartitions = state.filteredPartitions
    val headerItemsCount = (if (operationState !is OperationState.Idle) 1 else 0) +
        1 + // Scatter source card
        (if (state.result != null) 3 else 0) // Identity + Flash mode + Filter bar
    Box(modifier = modifier.fillMaxSize()) {
        LazyListFastScroll(
            listState = listState,
            itemCount = visiblePartitions.size,
            bottomInset = 92.dp + bottomClearance,
            headerOffsetItems = headerItemsCount,
            bubbleText = { idx -> visiblePartitions.getOrNull(idx)?.name ?: "" },
            bubbleDotColor = { idx ->
                when (visiblePartitions.getOrNull(idx)?.tier) {
                    SafetyTier.GREEN -> sem.ok
                    SafetyTier.YELLOW -> sem.warning
                    SafetyTier.RED -> sem.danger
                    null -> null
                }
            }
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = tokens.horizontalGutterDp,
                end = tokens.horizontalGutterDp,
                top = 8.dp,
                bottom = 92.dp + bottomClearance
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

            // Pick Scatter Folder (recommended) OR Single Scatter File
            item {
                TelemetryCard(title = "Scatter Source (SAF)", borderColor = sem.cardBorder) {
                    val res = state.result
                    if (res != null) {
                        Text(
                            text = res.identity.scatterFileName,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = sem.okTeal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = res.folderName?.let { "Folder: $it" }
                                ?: "Single file mode — pick folder to match sibling .img/.bin files",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    } else {
                        Text(
                            text = "Pick a firmware folder to auto-match MT*_Android_scatter.txt and sibling .img/.bin files, or load a single scatter file to preview partitions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onPickScatterFolder,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = sem.blueContainer,
                                contentColor = sem.blue
                            ),
                            border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_scatter_folder_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pick Folder", maxLines = 1, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onPickScatterFile,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = sem.slateButton,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_scatter_file_button")
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scatter .txt", maxLines = 1, fontSize = 12.sp)
                        }
                    }

                    if (state.isLoading) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Scanning scatter & sibling images…", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    state.loadError?.let { err ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = sem.dangerContainer,
                            border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.danger,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Firmware Identity Strip + Summary Chip
            state.result?.let { parsed ->
                item {
                    TelemetryCard(
                        title = "Firmware Identity",
                        borderColor = sem.cardBorder,
                        trailing = {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = sem.okContainer,
                                border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = parsed.summaryChipText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.okTeal,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IdentityMiniCell("Platform", parsed.identity.platform, Modifier.weight(1f))
                            IdentityMiniCell("Project", parsed.identity.project, Modifier.weight(1f))
                            IdentityMiniCell("Config", parsed.identity.configVersion, Modifier.weight(0.8f))
                        }
                    }
                }

                // Flash Mode Selector (Download Only vs Firmware Upgrade locked behind caution toggle)
                item {
                    TelemetryCard(title = "Flash Mode", borderColor = sem.cardBorder) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScatterFlashMode.entries.forEach { mode ->
                                val selected = state.flashMode == mode
                                val isFw = mode == ScatterFlashMode.FIRMWARE_UPGRADE
                                val locked = isFw && !state.firmwareUpgradeUnlocked
                                val accent = if (isFw) sem.warning else sem.okTeal
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = !locked) { onModeChange(mode) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) accent.copy(alpha = 0.16f) else sem.consoleBg,
                                    border = BorderStroke(1.dp, if (selected) accent else sem.cardBorder)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        if (locked) {
                                            Icon(
                                                Icons.Rounded.Lock,
                                                contentDescription = null,
                                                tint = sem.mutedText,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                            color = when {
                                                locked -> sem.mutedText
                                                selected -> accent
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Unlock Firmware Upgrade Mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.firmwareUpgradeUnlocked) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Download Only is default & safest; anti-rollback is never bypassed.",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.firmwareUpgradeUnlocked,
                                onCheckedChange = onFirmwareUpgradeToggle,
                                colors = mtkSwitchColors(sem.warning),
                                modifier = Modifier.testTag("unlock_firmware_upgrade_switch")
                            )
                        }
                    }
                }

                // Filter Chips + Search + Select Recommended / Clear
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ScatterFilter.entries.forEach { f ->
                                val selected = state.activeFilter == f
                                val chipColor = when (f) {
                                    ScatterFilter.GREEN -> sem.ok
                                    ScatterFilter.YELLOW -> sem.warning
                                    ScatterFilter.RED -> sem.danger
                                    else -> sem.blue
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { onFilterChange(f) },
                                    label = {
                                        Text(
                                            text = f.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = chipColor.copy(alpha = 0.2f),
                                        selectedLabelColor = chipColor
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = sem.cardBorder,
                                        selectedBorderColor = chipColor
                                    )
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchChange,
                            placeholder = { Text("Search partitions…", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = mtkTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scatter_search_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onSelectRecommended,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.ok.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = sem.okContainer,
                                    contentColor = sem.ok
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("select_recommended_button")
                            ) {
                                Text("Select Recommended", maxLines = 1, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onClearSelection,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = sem.slateButton,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .weight(0.65f)
                                    .height(48.dp)
                                    .testTag("clear_scatter_selection_button")
                            ) {
                                Text("Clear", maxLines = 1, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Partition Rows
                val visible = state.filteredPartitions
                if (visible.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (state.activeFilter == ScatterFilter.FOUND_ONLY) {
                                    "No matching image files found in the selected folder. Tap 'All' to inspect scatter entries."
                                } else {
                                    "No partitions match the current filter."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(visible, key = { "${it.index}_${it.name}" }) { part ->
                        ScatterPartitionRow(
                            partition = part,
                            selected = part.name in state.selectedPartitions,
                            onClick = { onTogglePartition(part.name) }
                        )
                    }
                }
            }
        }
        }

        // Sticky Bottom Action Bar directly above NavigationBar (inside Scaffold innerPadding)
        if (state.result != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = bottomClearance),
                color = sem.bottomBarBg,
                border = BorderStroke(1.dp, sem.bottomBarDivider),
                shadowElevation = 6.dp
            ) {
                val reviewGate = OpGate.evaluate(
                    action = OpAction.SCATTER_REVIEW_FLASH,
                    deviceMode = deviceMode,
                    isBusy = isRunning,
                    hasRequiredFile = state.selectedCount > 0
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.selectedCount} selected • Total ${formatByteSize(state.selectedTotalBytes)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.flashMode.label} • ${deviceMode.label}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OpGateReasonLine(gate = reviewGate, centered = false)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (reviewGate.isAllowed) MtkEmeraldActionBrush
                                    else androidx.compose.ui.graphics.SolidColor(sem.slateButton)
                                )
                        ) {
                            Button(
                                onClick = onReviewFlash,
                                enabled = reviewGate.isAllowed,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = contrastForeground(MtkEmerald),
                                    disabledContainerColor = Color.Transparent,
                                    disabledContentColor = sem.textMuted
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("review_scatter_flash_button")
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("REVIEW FLASH", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    // Review Flash ModalBottomSheet (nothing writes before explicit confirmation)
    if (state.reviewSheetVisible) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissReview,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = sem.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = sem.okTeal)
                    Text(
                        text = "Review Flash Queue",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.okContainer,
                    border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Protected: userdata, metadata, preloader untouched.\n" +
                            "Target mode: ${if (deviceMode == DeviceMode.FASTBOOT || deviceMode == DeviceMode.FASTBOOTD) deviceMode.label else "FASTBOOT (connect device before flashing)"} • ${state.flashMode.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.okTeal,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(sem.consoleBg)
                        .border(1.dp, sem.cardBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.selectedPartitionObjects.forEach { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "flash:${p.name}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                color = sem.ok
                            )
                            Text(
                                text = formatByteSize(p.localSizeBytes ?: -1L),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(color = sem.cardBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissReview,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onConfirmFlash,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sem.ok,
                            contentColor = contrastForeground(sem.ok)
                        ),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp)
                            .testTag("confirm_scatter_flash_button")
                    ) {
                        Text("Confirm & Flash", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun IdentityMiniCell(label: String, value: String, modifier: Modifier = Modifier) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, sem.cardBorder.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label.uppercase(), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ScatterPartitionRow(
    partition: ScatterPartition,
    selected: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tierColor = when (partition.tier) {
        SafetyTier.GREEN -> sem.ok
        SafetyTier.YELLOW -> sem.warning
        SafetyTier.RED -> sem.danger
    }
    val tierBg = when (partition.tier) {
        SafetyTier.GREEN -> sem.okContainer
        SafetyTier.YELLOW -> sem.warningContainer
        SafetyTier.RED -> sem.dangerContainer
    }
    val isRed = partition.tier == SafetyTier.RED
    val badgeColor = when {
        !partition.isFound -> sem.mutedText
        partition.exceedsSlot -> sem.danger
        else -> sem.okTeal
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("scatter_row_${partition.name}"),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) sem.blueContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) sem.blue else if (isRed) sem.danger.copy(alpha = 0.45f) else sem.cardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = when {
                    isRed -> Icons.Rounded.Lock
                    selected -> Icons.Rounded.CheckBox
                    else -> Icons.Rounded.CheckBoxOutlineBlank
                },
                contentDescription = null,
                tint = when {
                    isRed -> sem.danger
                    selected -> sem.blue
                    !partition.isFound || partition.exceedsSlot -> sem.mutedText.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = partition.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tierBg,
                        border = BorderStroke(1.dp, tierColor.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = partition.tier.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = tierColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${partition.startAddrHex} • ${partition.region}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (partition.exceedsSlot) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.danger, modifier = Modifier.size(12.dp))
                    }
                    Text(
                        text = partition.sizeBadgeText(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = if (partition.isFound) FontWeight.SemiBold else FontWeight.Normal,
                        color = badgeColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
