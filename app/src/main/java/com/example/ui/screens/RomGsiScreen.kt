package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.fastboot.SparseSplitter
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.mtk.SafetyTier
import com.example.core.rom.RomZipType
import com.example.core.root.BootImageInfo
import com.example.core.storage.TextPreviewResult
import com.example.core.storage.TextPreviewSource
import com.example.core.storage.ZipTools
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.PayloadInspectorSheet
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TextPreviewSheet
import com.example.ui.components.ZipBrowserSheet
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.components.OpGateReasonLine
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.mtkCheckboxColors
import com.example.ui.theme.mtkSwitchColors
import com.example.ui.viewmodel.FitCheckLevel
import com.example.ui.viewmodel.RomGsiUiState
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RomGsiScreen(
    state: RomGsiUiState,
    deviceMode: DeviceMode,
    operationState: OperationState,
    hasFastbootVars: Boolean,
    onPickGsiImage: () -> Unit,
    onClearGsiImage: () -> Unit,
    onDecompressGsiGzip: () -> Unit,
    onComputeGsiSha256: () -> Unit,
    onTargetSlotChange: (String) -> Unit,
    onRunPreflight: () -> Unit,
    onPickVbmeta: () -> Unit,
    onClearVbmeta: () -> Unit,
    onToggleDisableVerity: (Boolean) -> Unit,
    onToggleDisableVerification: (Boolean) -> Unit,
    onRebootFastbootd: () -> Unit,
    onAddOrUpdateLogicalAction: (name: String, sizeBytes: Long, deleteInstead: Boolean) -> Unit,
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
    val tokens = LocalAppearanceTokens.current
    val isRunning = operationState is OperationState.Running
    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0=GSI, 1=ROM Folder, 2=ZIP/Payload, 3=Root Helper
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showLogicalDialog by rememberSaveable { mutableStateOf(false) }
    var expandLogicalStep by rememberSaveable { mutableStateOf(false) }
    var showZipBrowser by remember { mutableStateOf(false) }
    var showPayloadInspector by remember { mutableStateOf(false) }
    var metadataPreviewSource by remember { mutableStateOf<TextPreviewSource?>(null) }

    val bottomPad = 16.dp + maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)

    Column(modifier = modifier.fillMaxSize()) {
        // Scrollable sub-tab selector so 4 tabs never clip at 360dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = tokens.horizontalGutterDp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("GSI Image", "ROM Folder", "ZIP / Payload", "Root Helper").forEachIndexed { idx, label ->
                val active = subTab == idx
                Surface(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { subTab = idx }
                        .testTag("rom_subtab_$idx"),
                    color = if (active) sem.blueContainer else sem.bottomBarBg,
                    border = BorderStroke(1.dp, if (active) sem.blue.copy(alpha = 0.65f) else sem.cardBorder),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 14.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = tokens.horizontalGutterDp,
                end = tokens.horizontalGutterDp,
                top = 6.dp,
                bottom = bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacingDp)
        ) {
            // Active/last execution card across sub-tabs
            state.executingPlan?.let { execPlan ->
                item {
                    PlanExecutionCard(
                        plan = execPlan,
                        progress = state.activePlanProgress,
                        isRunning = isRunning,
                        onCancel = onCancelOp,
                        onDismiss = onDismissExecutionCard
                    )
                }
            }

            if (!state.errorNote.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = sem.dangerContainer,
                        border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = sem.danger, modifier = Modifier.size(18.dp))
                            Text(
                                text = state.errorNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.danger,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            when (subTab) {
                0 -> {
                    // STEP 1: Select GSI & Inspect
                    item {
                        TelemetryCard(title = "1. Select GSI & Inspect", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = onPickGsiImage,
                                    enabled = !isRunning && !state.gsiDecompressing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("pick_gsi_image_button")
                                ) {
                                    Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.gsiFile == null) "Select GSI (.img / .gz)" else "Change GSI", maxLines = 1)
                                }
                                if (state.gsiFile != null) {
                                    IconButton(
                                        onClick = onClearGsiImage,
                                        enabled = !isRunning && !state.gsiDecompressing
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear GSI image")
                                    }
                                }
                            }

                            state.gsiFile?.let { file ->
                                val variant = state.gsiVariant
                                val sparse = state.gsiSparseInfo
                                val effectiveBudget = SparseSplitter.computeEffectiveBudget(state.preflight.maxDownloadSizeBytes)
                                val estChunks = SparseSplitter.estimateChunkCount(file.size, state.preflight.maxDownloadSizeBytes)

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (variant != null) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            BadgeChip(variant.arch, sem.blue, sem.blueContainer)
                                            BadgeChip(variant.partitionLayout, if (variant.isAbLayout == false) sem.warning else sem.ok, if (variant.isAbLayout == false) sem.warningContainer else sem.okContainer)
                                            BadgeChip(variant.appsBundle, sem.blue, sem.blueContainer)
                                            BadgeChip(variant.rootFlag, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerLowest)
                                            variant.specialTags.forEach { tag ->
                                                BadgeChip(tag, sem.blue, sem.blueContainer)
                                            }
                                        }
                                        variant.warnings.forEach { warn ->
                                            WarningNoteBanner(warn, if (variant.compressedFormat.supportedInApp) sem.warning else sem.danger)
                                        }
                                    }

                                    // Size & sparse metadata
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, sem.cardBorder.copy(alpha = 0.7f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            val fmtLabel = sparse?.format?.label ?: variant?.compressedFormat?.label ?: "Pending inspect"
                                            MetaRow("Format", fmtLabel)
                                            MetaRow("File Size", formatByteSize(file.size))
                                            if (state.gsiExpandedSizeBytes > 0L) {
                                                MetaRow("Expanded Size", "${formatByteSize(state.gsiExpandedSizeBytes)} (${state.gsiExpandedSizeBytes} B)")
                                            }
                                            if (state.preflight.maxDownloadSizeBytes > 0L && (variant?.compressedFormat?.supportedInApp == true)) {
                                                MetaRow("Est. Chunks", "~$estChunks @ ${formatByteSize(effectiveBudget)}")
                                            }
                                        }
                                    }

                                    // One-tap .img.gz decompress button
                                    if (variant?.compressedFormat?.name == "GZIP" && state.gsiDecompressedTempPath == null) {
                                        OutlinedButton(
                                            onClick = onDecompressGsiGzip,
                                            enabled = !isRunning && !state.gsiDecompressing,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("decompress_gsi_gzip_button")
                                        ) {
                                            if (state.gsiDecompressing) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                Spacer(Modifier.width(8.dp))
                                                Text(state.gsiDecompressStatus ?: "Decompressing…")
                                            } else {
                                                Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Decompress .img.gz to Cache")
                                            }
                                        }
                                    } else if (!state.gsiDecompressStatus.isNullOrBlank()) {
                                        Text(
                                            text = "✓ ${state.gsiDecompressStatus}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = sem.ok
                                        )
                                    }

                                    // Streaming SHA-256 button
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = onComputeGsiSha256,
                                            enabled = !state.gsiHashing,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("hash_gsi_button")
                                        ) {
                                            if (state.gsiHashing) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            } else {
                                                Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (state.gsiHashing) "Hashing…" else "SHA-256")
                                        }
                                        Text(
                                            text = "Streaming 64 KiB buffer",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    state.gsiSha256?.let { hash ->
                                        SelectionContainer {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = sem.consoleBg,
                                                border = BorderStroke(1.dp, sem.cardBorder),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = hash,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = 10.sp,
                                                    color = sem.ok,
                                                    modifier = Modifier.padding(8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // STEP 2: Target & Device Pre-Flight
                    item {
                        TelemetryCard(title = "2. Target & Device Pre-Flight", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Target Slot:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                listOf("a", "b").forEach { s ->
                                    val selected = state.targetSlot.equals(s, true)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) sem.blueContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, if (selected) sem.blue else sem.cardBorder),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onTargetSlotChange(s) }
                                            .testTag("gsi_slot_$s")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        ) {
                                            Text(
                                                text = "Slot _$s",
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) sem.blue else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = onRunPreflight,
                                    enabled = !isRunning && !state.preflightRunning,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("run_gsi_preflight_button")
                                ) {
                                    Text(if (state.preflightRunning) "Checking…" else "Pre-Flight")
                                }
                            }

                            val pf = state.preflight
                            val (fitColor, fitBg) = when (pf.fitLevel) {
                                FitCheckLevel.FITS_DIRECT -> sem.ok to sem.okContainer
                                FitCheckLevel.NEEDS_RESIZE -> sem.warning to sem.warningContainer
                                FitCheckLevel.BLOCKED -> sem.danger to sem.dangerContainer
                                FitCheckLevel.UNKNOWN -> sem.mutedText to MaterialTheme.colorScheme.surfaceContainerLowest
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = fitBg,
                                border = BorderStroke(1.dp, fitColor.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = when (pf.fitLevel) {
                                            FitCheckLevel.FITS_DIRECT -> "FIT CHECK: FITS DIRECTLY"
                                            FitCheckLevel.NEEDS_RESIZE -> "FIT CHECK: NEEDS LOGICAL RESIZE"
                                            FitCheckLevel.BLOCKED -> "FIT CHECK: BLOCKED"
                                            FitCheckLevel.UNKNOWN -> "FIT CHECK: PENDING"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fitColor
                                    )
                                    Text(
                                        text = pf.fitMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            if (pf.checkedAtText.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    MetaRow("product", pf.product)
                                    MetaRow("unlocked / mode", "${pf.unlocked} • ${if (pf.isUserspace) "fastbootd" else deviceMode.label}")
                                    MetaRow("max-download-size", if (pf.maxDownloadSizeBytes > 0L) formatByteSize(pf.maxDownloadSizeBytes) else "—")
                                    MetaRow("system_${state.targetSlot}", if (pf.systemPartitionSizeBytes > 0L) formatByteSize(pf.systemPartitionSizeBytes) + if (pf.isSystemLogical) " (logical)" else "" else "—")
                                    if (pf.productPartitionSizeBytes > 0L) {
                                        MetaRow("product_${state.targetSlot}", formatByteSize(pf.productPartitionSizeBytes))
                                    }
                                    if (pf.vbmetaPartitionSizeBytes > 0L) {
                                        MetaRow("vbmeta_${state.targetSlot}", formatByteSize(pf.vbmetaPartitionSizeBytes))
                                    }
                                }
                            }
                        }
                    }

                    // STEP 3: Optional vbmeta & AVB Setup
                    item {
                        TelemetryCard(title = "3. Optional vbmeta & AVB Setup", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onPickVbmeta,
                                    enabled = !isRunning,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("pick_rom_vbmeta_button")
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(state.vbmetaFile?.name ?: "Select vbmeta.img (optional)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (state.vbmetaFile != null) {
                                    IconButton(onClick = onClearVbmeta) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear vbmeta")
                                    }
                                }
                            }

                            state.vbmetaAvbInfo?.let { info ->
                                Text(
                                    text = info.note,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (info.isValidAvb0) sem.ok else sem.danger
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clickable { onToggleDisableVerity(!state.disableVerity) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = state.disableVerity,
                                    onCheckedChange = onToggleDisableVerity,
                                    colors = mtkCheckboxColors()
                                )
                                Text("--disable-verity (0x01 • HASHTREE)", style = MaterialTheme.typography.bodySmall, color = sem.textPrimary)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clickable { onToggleDisableVerification(!state.disableVerification) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = state.disableVerification,
                                    onCheckedChange = onToggleDisableVerification,
                                    colors = mtkCheckboxColors()
                                )
                                Text("--disable-verification (0x02 • VERIF)", style = MaterialTheme.typography.bodySmall, color = sem.textPrimary)
                            }
                            WarningNoteBanner(
                                "Patches a temp copy in cacheDir/mtkrescue_tmp only (original untouched). If bootloops persist, also inspect vbmeta_system / vbmeta_vendor.",
                                sem.warning
                            )
                        }
                    }

                    // STEP 4: Dynamic Partition Plan (auto-expanded when resize needed)
                    item {
                        val showBody = state.preflight.needsLogicalResize || state.logicalActions.isNotEmpty() || expandLogicalStep
                        TelemetryCard(title = "4. Dynamic Partition Plan (fastbootd)", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clickable { expandLogicalStep = !expandLogicalStep },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (state.preflight.needsLogicalResize) {
                                        "Resize recommended (+${formatByteSize(state.preflight.shortfallBytes)})"
                                    } else {
                                        "${state.logicalActions.size} custom action(s) configured"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.preflight.needsLogicalResize) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    imageVector = if (showBody) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle dynamic partition controls"
                                )
                            }

                            AnimatedVisibility(visible = showBody) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!state.preflight.isUserspace && deviceMode != DeviceMode.FASTBOOTD) {
                                        OutlinedButton(
                                            onClick = onRebootFastbootd,
                                            enabled = !isRunning && deviceMode == DeviceMode.FASTBOOT,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("reboot_fastbootd_button")
                                        ) {
                                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Reboot to fastbootd (Required for Resize)")
                                        }
                                    }

                                    state.logicalActions.forEach { act ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            border = BorderStroke(1.dp, if (act.deleteInsteadOfResize) sem.warning.copy(alpha = 0.6f) else sem.cardBorder),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (act.deleteInsteadOfResize) {
                                                            "delete-logical-partition ${act.name}"
                                                        } else {
                                                            "resize-logical-partition ${act.name} ${act.newSizeBytes}"
                                                        },
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontSize = 11.sp,
                                                        color = if (act.deleteInsteadOfResize) sem.warning else sem.blue
                                                    )
                                                    if (act.deleteInsteadOfResize) {
                                                        Text(
                                                            text = "⚠ Deletes OEM overlay partition",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = sem.warning
                                                        )
                                                    }
                                                }
                                                IconButton(onClick = { onRemoveLogicalAction(act.name) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove action", tint = sem.mutedText, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { onAddOrUpdateLogicalAction("product_${state.targetSlot}", 0L, false) },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Shrink product_${state.targetSlot} -> 0", maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { showLogicalDialog = true },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Text("Custom")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // STEP 5: Review Install Plan & Execute
                    item {
                        val gsiReviewGate = OpGate.evaluate(
                            action = OpAction.REVIEW_GSI_PLAN,
                            deviceMode = deviceMode,
                            isBusy = isRunning || state.gsiDecompressing,
                            hasRequiredFile = state.gsiFile != null &&
                                state.gsiVariant?.compressedFormat?.supportedInApp != false
                        )
                        TelemetryCard(title = "5. Review Install Plan & Execute", borderColor = sem.blue.copy(alpha = 0.5f), spacing = 10.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.cleanFlashWipe) "Clean Flash (Will Wipe Data)" else "Dirty Flash (Keep Data)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (state.cleanFlashWipe) sem.danger else sem.ok
                                    )
                                    Text(
                                        text = "Final confirmation & exact commands shown in Review sheet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = state.cleanFlashWipe,
                                    onCheckedChange = onSetReviewCleanFlash,
                                    colors = mtkSwitchColors(if (state.cleanFlashWipe) sem.danger else MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.testTag("gsi_clean_flash_toggle")
                                )
                            }
                            Button(
                                onClick = onOpenReviewGsiPlan,
                                enabled = gsiReviewGate.isAllowed,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("review_gsi_plan_button")
                            ) {
                                Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Review Install Plan", fontWeight = FontWeight.Bold)
                            }
                            OpGateReasonLine(gate = gsiReviewGate)
                        }
                    }

                    // Slot Safety & Backup Checklist
                    item {
                        SlotSafetyBackupCard(
                            targetSlot = state.targetSlot,
                            hasVars = hasFastbootVars,
                            onExportDeviceVars = onExportDeviceVars
                        )
                    }
                }

                1 -> {
                    // ROM FOLDER SUB-TAB
                    item {
                        TelemetryCard(title = "Extracted Fastboot ROM Folder", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Button(
                                onClick = onPickRomFolder,
                                enabled = !isRunning && !state.romFolderLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("pick_rom_folder_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (state.romFolderLoading) "Scanning folder…" else "Select ROM Folder (SAF)")
                            }

                            state.romFolderInspection?.let { insp ->
                                Text(
                                    text = "${insp.folderName} • ${insp.images.size} matched image(s)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (insp.scatterFileName != null || insp.flashScriptsFound.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        insp.scatterFileName?.let { BadgeChip("Scatter: $it", sem.blue, sem.blueContainer) }
                                        insp.flashScriptsFound.forEach { sc ->
                                            BadgeChip("Script: $sc", sem.ok, sem.okContainer)
                                        }
                                    }
                                }
                                insp.warnings.forEach { WarningNoteBanner(it, sem.warning) }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (state.unlockRedFolderImages) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = if (state.unlockRedFolderImages) sem.danger else sem.ok,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Unlock RED critical images",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (state.unlockRedFolderImages) sem.danger else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = state.unlockRedFolderImages,
                                        onCheckedChange = onToggleUnlockRedFolder,
                                        colors = mtkSwitchColors(sem.danger),
                                        modifier = Modifier.testTag("unlock_red_folder_switch")
                                    )
                                }

                                HorizontalDivider(color = sem.cardBorder)

                                insp.images.forEach { img ->
                                    val lockedRed = img.safetyTier == SafetyTier.RED && !state.unlockRedFolderImages
                                    val checked = img.name in state.romFolderSelectedNames
                                    val (tierColor, tierBg) = when (img.safetyTier) {
                                        SafetyTier.GREEN -> sem.ok to sem.okContainer
                                        SafetyTier.YELLOW -> sem.warning to sem.warningContainer
                                        SafetyTier.RED -> sem.danger to sem.dangerContainer
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(54.dp)
                                            .clickable(enabled = !lockedRed) { onToggleRomFolderImage(img.name) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = !lockedRed,
                                            onCheckedChange = { onToggleRomFolderImage(img.name) },
                                            colors = mtkCheckboxColors()
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = img.name,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = if (lockedRed) sem.mutedText else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "-> ${img.partitionName} • ${formatByteSize(img.sizeBytes)} • [${img.headerBadge}]",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        BadgeChip(img.safetyTier.name, tierColor, tierBg)
                                    }
                                }

                                val romReviewGate = OpGate.evaluate(
                                    action = OpAction.REVIEW_ROM_FOLDER_PLAN,
                                    deviceMode = deviceMode,
                                    isBusy = isRunning,
                                    hasRequiredFile = state.romFolderSelectedNames.isNotEmpty()
                                )
                                Button(
                                    onClick = onOpenReviewRomFolderPlan,
                                    enabled = romReviewGate.isAllowed,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("review_rom_folder_plan_button")
                                ) {
                                    Text("Review ROM Install Plan (${state.romFolderSelectedNames.size})", fontWeight = FontWeight.Bold)
                                }
                                OpGateReasonLine(gate = romReviewGate)
                            }
                        }
                    }

                    item {
                        SlotSafetyBackupCard(
                            targetSlot = state.targetSlot,
                            hasVars = hasFastbootVars,
                            onExportDeviceVars = onExportDeviceVars
                        )
                    }
                }

                2 -> {
                    // ZIP INSPECTOR SUB-TAB
                    item {
                        TelemetryCard(title = "Streaming ROM ZIP Inspector", borderColor = sem.cardBorder, spacing = 10.dp) {
                            Text(
                                text = "Streams headers only (never unpacks GBs into RAM). Detects payload.bin CrAU version, metadata codename mismatches, and provides an honest Recovery checklist.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onPickRomZip,
                                enabled = !state.romZipLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("pick_rom_zip_button")
                            ) {
                                Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (state.romZipLoading) "Inspecting ZIP…" else "Select ROM .zip")
                            }

                            state.romZipInspection?.let { zip ->
                                val typeColor = when (zip.zipType) {
                                    RomZipType.AB_PAYLOAD_OTA -> sem.blue
                                    RomZipType.LEGACY_BLOCK_OTA -> sem.warning
                                    RomZipType.FASTBOOT_IMAGES_ZIP -> sem.ok
                                    RomZipType.UNKNOWN -> sem.danger
                                }
                                Text(
                                    text = zip.fileName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                BadgeChip(zip.zipType.label, typeColor, typeColor.copy(alpha = 0.14f))

                                zip.codenameMismatchWarning?.let { mismatch ->
                                    WarningNoteBanner(mismatch, sem.danger)
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, sem.cardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        MetaRow("Archive Size", formatByteSize(zip.fileSizeBytes))
                                        MetaRow("Entries Scanned", zip.entryCount.toString())
                                        zip.payloadVersion?.let { MetaRow("payload.bin CrAU", "v$it") }
                                        zip.deviceCodename?.let { MetaRow("Codename", it) }
                                        zip.androidVersion?.let { MetaRow("Android Target", it) }
                                        zip.buildFingerprint?.let { MetaRow("Fingerprint", it) }
                                    }
                                }

                                Text(
                                    text = "RECOVERY FLASH CHECKLIST",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = sem.blue
                                )
                                zip.recoveryChecklist.forEach { line ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = sem.ok, modifier = Modifier.size(14.dp).padding(top = 2.dp))
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                if (zip.executionNote.isNotBlank()) {
                                    WarningNoteBanner(zip.executionNote, sem.warning)
                                }

                                if (state.romZipUri != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { showZipBrowser = true },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("rom_zip_browse_button")
                                        ) {
                                            Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Browse ZIP", maxLines = 1, fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val zUri = state.romZipUri
                                                scope.launch {
                                                    val res = ZipTools.readEntryTextPreview(
                                                        resolver = context.contentResolver,
                                                        localFile = null,
                                                        uri = zUri,
                                                        entryName = "META-INF/com/android/metadata"
                                                    )
                                                    val txt = when (res) {
                                                        is TextPreviewResult.TextChunk -> res.text
                                                        is TextPreviewResult.Binary -> res.reason
                                                        is TextPreviewResult.Error -> "metadata not found (${res.message})."
                                                    }
                                                    metadataPreviewSource = TextPreviewSource.InMemoryText(
                                                        text = txt,
                                                        displayName = "META-INF/com/android/metadata"
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("rom_zip_preview_metadata_button")
                                        ) {
                                            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Metadata", maxLines = 1, fontSize = 12.sp)
                                        }
                                    }
                                    if (state.romZipUri.scheme == "file" && !state.romZipUri.path.isNullOrBlank()) {
                                        OutlinedButton(
                                            onClick = { showPayloadInspector = true },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("rom_zip_inspect_payload_button")
                                        ) {
                                            Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Inspect payload.bin (CrAU)", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    item {
                        RootPatchCard(
                            deviceMode = deviceMode,
                            isBusy = isRunning,
                            targetSlot = state.targetSlot,
                            stockImage = rootStockImage,
                            patchedImage = rootPatchedImage,
                            onPickStockImage = onPickRootStockImage,
                            onPickPatchedImage = onPickRootPatchedImage,
                            onPushStockToAdb = onPushRootStockToAdb,
                            onBootPatchedTemp = onBootRootPatchedTemp,
                            onFlashPatchedToActiveSlot = onFlashRootPatchedToActiveSlot
                        )
                    }
                }
            }
        }
    }

    if (showZipBrowser && state.romZipInspection != null && state.romZipUri != null) {
        ZipBrowserSheet(
            visible = true,
            displayName = state.romZipInspection.fileName,
            localFile = null,
            uri = state.romZipUri,
            hasAllFilesAccess = false,
            onDismiss = { showZipBrowser = false }
        )
    }

    if (showPayloadInspector && state.romZipUri?.scheme == "file" && !state.romZipUri.path.isNullOrBlank()) {
        PayloadInspectorSheet(
            visible = true,
            sourceFile = File(state.romZipUri.path!!),
            deviceMode = deviceMode,
            onOpenSideloadShortcut = onOpenSideloadShortcut,
            onDismiss = { showPayloadInspector = false }
        )
    }

    TextPreviewSheet(
        title = metadataPreviewSource?.displayName.orEmpty(),
        source = metadataPreviewSource,
        onDismiss = { metadataPreviewSource = null }
    )

    state.reviewPlan?.let { plan ->
        ReviewInstallPlanSheet(
            plan = plan,
            onCleanFlashToggle = onSetReviewCleanFlash,
            onExecute = onExecuteReviewPlan,
            onDismiss = onDismissReviewPlan
        )
    }

    if (showLogicalDialog) {
        AddLogicalActionDialog(
            defaultSlot = state.targetSlot,
            onAdd = onAddOrUpdateLogicalAction,
            onDismiss = { showLogicalDialog = false }
        )
    }
}

@Composable
private fun SlotSafetyBackupCard(
    targetSlot: String,
    hasVars: Boolean,
    onExportDeviceVars: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    TelemetryCard(title = "Slot Safety & Backup Checklist", borderColor = sem.cardBorder, spacing = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Security, contentDescription = null, tint = sem.ok, modifier = Modifier.size(18.dp))
            Text(
                text = "Active target slot is _$targetSlot. Keep your stock boot/vbmeta/super backup accessible before modifying logical partitions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedButton(
            onClick = onExportDeviceVars,
            enabled = hasVars,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("export_device_vars_button")
        ) {
            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (hasVars) "Save Device Vars (.txt)" else "Read Fastboot Vars First")
        }
    }
}

@Composable
private fun BadgeChip(text: String, fg: Color, bg: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun WarningNoteBanner(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = color, modifier = Modifier.size(14.dp).padding(top = 2.dp))
            Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.62f)
        )
    }
}
