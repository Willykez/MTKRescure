package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.adb.AdbSessionState
import com.example.core.model.BootControlStatus
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.ScatterFilter
import com.example.core.model.ScatterFlashMode
import com.example.core.root.BootImageInfo
import com.example.ui.components.DaAuthSheet
import com.example.ui.components.DaAuthSheetProps
import com.example.ui.components.DaAuthSummaryRow
import com.example.ui.components.LiquidSegmentedSwitch
import com.example.ui.theme.LOCKED_HORIZONTAL_GUTTER_DP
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
    daAuthProps: DaAuthSheetProps = DaAuthSheetProps(),
    onOpenSideloadShortcut: () -> Unit = {},
    rootStockImage: BootImageInfo? = null,
    rootPatchedImage: BootImageInfo? = null,
    onPickRootStockImage: () -> Unit = {},
    onPickRootPatchedImage: () -> Unit = {},
    onPushRootStockToAdb: (File) -> Unit = {},
    onBootRootPatchedTemp: (File) -> Unit = {},
    onFlashRootPatchedToActiveSlot: (String, File, String?) -> Unit = { _, _, _ -> },
    onOpenRebootMenu: () -> Unit = {},
    adbState: AdbSessionState = AdbSessionState.Disconnected,
    sideloadPackageName: String? = null,
    sideloadPackageSize: Long = 0L,
    sideloadStatus: String? = null,
    onPickSideloadZip: () -> Unit = {},
    onClearSideloadZip: () -> Unit = {},
    onStartSideload: () -> Unit = {},
    onRebootToRecovery: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var modeTab by rememberSaveable { mutableIntStateOf(0) } // 0=Single, 1=Scatter, 2=A/B, 3=ROM / GSI, 4=Sideload
    var showDaAuthSheet by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(
                start = LOCKED_HORIZONTAL_GUTTER_DP,
                end = LOCKED_HORIZONTAL_GUTTER_DP,
                top = 6.dp,
                bottom = 4.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiquidSegmentedSwitch(
                labels = listOf("Single", "Scatter", "A/B", "ROM / GSI", "Sideload"),
                selectedIndex = modeTab,
                onSelectIndex = { modeTab = it },
                testTagPrefix = "flash_mode_tab",
                solidActivePill = true
            )

            DaAuthSummaryRow(
                props = daAuthProps,
                onClick = { showDaAuthSheet = true }
            )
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
                onOpenRebootMenu = onOpenRebootMenu,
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
            3 -> RomGsiScreen(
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
            else -> SideloadView(
                deviceMode = deviceMode,
                adbState = adbState,
                operationState = operationState,
                packageName = sideloadPackageName,
                packageSizeBytes = sideloadPackageSize,
                statusMessage = sideloadStatus,
                onPickZip = onPickSideloadZip,
                onClearZip = onClearSideloadZip,
                onStartSideload = onStartSideload,
                onRebootToRecovery = onRebootToRecovery,
                onCancel = onCancelOp,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showDaAuthSheet) {
        DaAuthSheet(
            props = daAuthProps,
            deviceMode = deviceMode,
            operationState = operationState,
            onCancel = onCancelOp,
            onDismissStatus = onDismissStatus,
            onDismiss = { showDaAuthSheet = false }
        )
    }
}
