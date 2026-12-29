package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.FastbootUiState
import com.example.ui.viewmodel.ScatterUiState

@Composable
fun FlashHubScreen(
    fastbootState: FastbootUiState,
    scatterState: ScatterUiState,
    bootControlState: BootControlStatus,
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
    onCancelOp: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    var modeTab by rememberSaveable { mutableIntStateOf(0) } // 0=Single, 1=Scatter, 2=A/B Slots

    Column(modifier = modifier.fillMaxSize()) {
        // Segmented top switch: [ Single Image ] [ Scatter Tool ] [ A/B Slots ]
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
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
                listOf("Single Image", "Scatter Tool", "A/B Slots").forEachIndexed { idx, label ->
                    val active = modeTab == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { modeTab = idx }
                            .testTag("flash_mode_tab_$idx"),
                        color = if (active) sem.blueContainer else Color.Transparent,
                        border = if (active) BorderStroke(1.dp, sem.blue.copy(alpha = 0.7f)) else null,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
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
            else -> AbSlotsView(
                bootControl = bootControlState,
                deviceMode = deviceMode,
                operationState = operationState,
                onRefresh = onRefreshBootControl,
                onSetSlotActive = onSetSlotActive,
                onCancelOp = onCancelOp,
                onDismissStatus = onDismissStatus,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
