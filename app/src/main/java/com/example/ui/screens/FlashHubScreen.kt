package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.core.model.BootControlStatus
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.ScatterFilter
import com.example.core.model.ScatterFlashMode
import com.example.core.root.BootImageInfo
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.FastbootUiState
import com.example.ui.viewmodel.RomGsiUiState
import com.example.ui.viewmodel.ScatterUiState
import java.io.File

@Composable
fun FlashHubScreen(
    fastbootState: FastbootUiState,
    scatterState: ScatterUiState,
    bootControlState: BootControlStatus,
    romGsiState: RomGsiUiState,
    deviceMode: DeviceMode,
    isConnected: Boolean,
    operationState: OperationState,
    frozenTransferNote: String?,
    onPickImage: () -> Unit,
    onPickScatterFolder: () -> Unit,
    onPickScatterFile: () -> Unit,
    onSelectBasePartition: (String) -> Unit,
    onSelectSlot: (String) -> Unit,
    onCustomPartitionChange: (String) -> Unit,
    onDataSafeModeChange: (Boolean) -> Unit,
    onVbmetaToggle: (Boolean) -> Unit,
    onBootImage: () -> Unit,
    onFlashSingle: () -> Unit,
    onErasePartition: (String) -> Unit,
    onReadGetvarAll: () -> Unit,
    onRebootCommand: (String) -> Unit,
    onToggleAdvanced: (Boolean) -> Unit,
    onScatterModeChange: (ScatterFlashMode) -> Unit,
    onFirmwareUpgradeToggle: (Boolean) -> Unit,
    onScatterFilterChange: (ScatterFilter) -> Unit,
    onScatterSearchChange: (String) -> Unit,
    onScatterTogglePartition: (String) -> Unit,
    onScatterSelectRecommended: () -> Unit,
    onScatterClearSelection: () -> Unit,
    onScatterReviewFlash: () -> Unit,
    onScatterDismissReview: () -> Unit,
    onScatterConfirmFlash: () -> Unit,
    onRefreshBootControl: () -> Unit,
    onSetSlotActive: (String) -> Unit,
    onPickGsiImage: () -> Unit,
    onClearGsiImage: () -> Unit,
    onDecompressGsiGzip: () -> Unit,
    onComputeGsiSha256: () -> Unit,
    onGsiTargetSlotChange: (String) -> Unit,
    onRunGsiPreflight: () -> Unit,
    onPickRomVbmeta: () -> Unit,
    onClearRomVbmeta: () -> Unit,
    onToggleAvbVerity: (Boolean) -> Unit,
    onToggleAvbVerification: (Boolean) -> Unit,
    onRebootFastbootd: () -> Unit,
    onAddOrUpdateLogicalAction: (String, Long, Boolean) -> Unit,
    onRemoveLogicalAction: (String) -> Unit,
    onOpenReviewGsiPlan: () -> Unit,
    onPickRomFolder: () -> Unit,
    onToggleRomFolderImage: (String) -> Unit,
    onToggleUnlockRedFolder: (Boolean) -> Unit,
    onOpenReviewRomFolderPlan: () -> Unit,
    onPickRomZip: () -> Unit,
    onExportDeviceVars: () -> Unit,
    onSetReviewCleanFlash: (Boolean) -> Unit,
    onExecuteReviewPlan: () -> Unit,
    onDismissReviewPlan: () -> Unit,
    onDismissExecutionCard: () -> Unit,
    onCancelOp: () -> Unit,
    onDismissStatus: () -> Unit,
    onOpenRescueGuide: () -> Unit = {},
    onOpenSideloadShortcut: () -> Unit = {},
    rootStockImage: BootImageInfo? = null,
    rootPatchedImage: BootImageInfo? = null,
    onPickRootStockImage: () -> Unit = {},
    onPickRootPatchedImage: () -> Unit = {},
    onPushRootStockToAdb: (File) -> Unit = {},
    onBootRootPatchedTemp: (File) -> Unit = {},
    onFlashRootPatchedToActiveSlot: (String, File, String?) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    var modeTab by rememberSaveable { mutableIntStateOf(0) } // 0=Single, 1=Scatter, 2=A/B, 3=ROM / GSI

    Column(modifier = modifier.fillMaxSize()) {
        // Horizontally scrollable mode chips so nothing clips even at 360dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("Single", "Scatter", "A/B", "ROM / GSI").forEachIndexed { idx, label ->
                val active = modeTab == idx
                Surface(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { modeTab = idx }
                        .testTag("flash_mode_tab_$idx"),
                    color = if (active) sem.blueContainer else sem.bottomBarBg,
                    border = BorderStroke(
                        1.dp,
                        if (active) sem.blue.copy(alpha = 0.75f) else sem.cardBorder
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            IconButton(
                onClick = onOpenRescueGuide,
                modifier = Modifier.testTag("flash_rescue_guide_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MedicalServices,
                    contentDescription = "Open Safety Rescue Guide",
                    tint = sem.okTeal
                )
            }
        }

        when (modeTab) {
            0 -> FastbootScreen(
                state = fastbootState,
                deviceMode = deviceMode,
                isConnected = isConnected,
                operationState = operationState,
                frozenTransferNote = frozenTransferNote,
                onPickImage = onPickImage,
                onPickScatter = onPickScatterFile,
                onSelectBasePartition = onSelectBasePartition,
                onSelectSlot = onSelectSlot,
                onCustomPartitionChange = onCustomPartitionChange,
                onDataSafeModeChange = onDataSafeModeChange,
                onVbmetaToggle = onVbmetaToggle,
                onBootImage = onBootImage,
                onFlash = onFlashSingle,
                onErasePartition = onErasePartition,
                onReadGetvarAll = onReadGetvarAll,
                onRebootCommand = onRebootCommand,
                onToggleAdvanced = onToggleAdvanced,
                onCancel = onCancelOp,
                onDismissStatus = onDismissStatus,
                modifier = Modifier.weight(1f)
            )
            1 -> ScatterToolView(
                state = scatterState,
                deviceMode = deviceMode,
                operationState = operationState,
                onPickScatterFolder = onPickScatterFolder,
                onPickScatterFile = onPickScatterFile,
                onModeChange = onScatterModeChange,
                onFirmwareUpgradeToggle = onFirmwareUpgradeToggle,
                onFilterChange = onScatterFilterChange,
                onSearchChange = onScatterSearchChange,
                onTogglePartition = onScatterTogglePartition,
                onSelectRecommended = onScatterSelectRecommended,
                onClearSelection = onScatterClearSelection,
                onReviewFlash = onScatterReviewFlash,
                onDismissReview = onScatterDismissReview,
                onConfirmFlash = onScatterConfirmFlash,
                onCancelOp = onCancelOp,
                onDismissStatus = onDismissStatus,
                modifier = Modifier.weight(1f)
            )
            2 -> AbSlotsView(
                bootControl = bootControlState,
                deviceMode = deviceMode,
                operationState = operationState,
                onRefresh = onRefreshBootControl,
                onSetSlotActive = onSetSlotActive,
                onCancelOp = onCancelOp,
                onDismissStatus = onDismissStatus,
                modifier = Modifier.weight(1f)
            )
            else -> RomGsiScreen(
                state = romGsiState,
                deviceMode = deviceMode,
                operationState = operationState,
                hasFastbootVars = fastbootState.vars.isNotEmpty(),
                onPickGsiImage = onPickGsiImage,
                onClearGsiImage = onClearGsiImage,
                onDecompressGsiGzip = onDecompressGsiGzip,
                onComputeGsiSha256 = onComputeGsiSha256,
                onTargetSlotChange = onGsiTargetSlotChange,
                onRunPreflight = onRunGsiPreflight,
                onPickVbmeta = onPickRomVbmeta,
                onClearVbmeta = onClearRomVbmeta,
                onToggleDisableVerity = onToggleAvbVerity,
                onToggleDisableVerification = onToggleAvbVerification,
                onRebootFastbootd = onRebootFastbootd,
                onAddOrUpdateLogicalAction = onAddOrUpdateLogicalAction,
                onRemoveLogicalAction = onRemoveLogicalAction,
                onOpenReviewGsiPlan = onOpenReviewGsiPlan,
                onPickRomFolder = onPickRomFolder,
                onToggleRomFolderImage = onToggleRomFolderImage,
                onToggleUnlockRedFolder = onToggleUnlockRedFolder,
                onOpenReviewRomFolderPlan = onOpenReviewRomFolderPlan,
                onPickRomZip = onPickRomZip,
                onExportDeviceVars = onExportDeviceVars,
                onSetReviewCleanFlash = onSetReviewCleanFlash,
                onExecuteReviewPlan = onExecuteReviewPlan,
                onDismissReviewPlan = onDismissReviewPlan,
                onDismissExecutionCard = onDismissExecutionCard,
                onCancelOp = onCancelOp,
                onOpenSideloadShortcut = onOpenSideloadShortcut,
                rootStockImage = rootStockImage,
                rootPatchedImage = rootPatchedImage,
                onPickRootStockImage = onPickRootStockImage,
                onPickRootPatchedImage = onPickRootPatchedImage,
                onPushRootStockToAdb = onPushRootStockToAdb,
                onBootRootPatchedTemp = onBootRootPatchedTemp,
                onFlashRootPatchedToActiveSlot = onFlashRootPatchedToActiveSlot,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
