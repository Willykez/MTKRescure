package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.WarningAmber
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.mtk.AuthFileInspection
import com.example.core.mtk.AuthHistoryEntry
import com.example.core.mtk.DaDeviceStorageInfo
import com.example.core.mtk.DaInspectionResult
import com.example.core.mtk.DaProtocolType
import com.example.core.mtk.TargetConfig
import com.example.core.mtk.XFlashCommandMap
import com.example.core.mtk.XmlV6Schema
import com.example.core.settings.VisualSkin
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LOCKED_CARD_CORNER_DP
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.mtkTextFieldColors
import com.example.ui.viewmodel.DaManualParams
import com.example.ui.viewmodel.PickedFile

/**
 * Bundled state & callbacks for the unified DA & Auth modal bottom sheet.
 */
@Immutable
data class DaAuthSheetProps(
    val daInspection: DaInspectionResult? = null,
    val daParams: DaManualParams = DaManualParams(),
    val targetConfig: TargetConfig? = null,
    val authFile: PickedFile? = null,
    val certFile: PickedFile? = null,
    val preloaderFile: PickedFile? = null,
    val bromPayloadFile: PickedFile? = null,
    val bromPayloadAddrHex: String = "0x100000",
    val xflashMap: XFlashCommandMap = XFlashCommandMap(),
    val xmlV6Schema: XmlV6Schema = XmlV6Schema(),
    val activeDaProtocol: DaProtocolType = DaProtocolType.V5_XFLASH,
    val daStorageInfo: DaDeviceStorageInfo? = null,
    val authInspection: AuthFileInspection? = null,
    val certInspection: AuthFileInspection? = null,
    val authHistory: List<AuthHistoryEntry> = emptyList(),
    val slaKeyringCount: Int = 0,
    val onPickDa: () -> Unit = {},
    val onPickAuth: () -> Unit = {},
    val onPickCert: () -> Unit = {},
    val onPickPreloader: () -> Unit = {},
    val onPickPayload: () -> Unit = {},
    val onClearDa: () -> Unit = {},
    val onClearAuth: () -> Unit = {},
    val onClearCert: () -> Unit = {},
    val onClearPreloader: () -> Unit = {},
    val onSelectDaEntry: (Int) -> Unit = {},
    val onUpdateDaParams: ((DaManualParams) -> DaManualParams) -> Unit = {},
    val onUpdatePayloadAddr: (String) -> Unit = {},
    val onSendDa: () -> Unit = {},
    val onJumpDa: () -> Unit = {},
    val onQueryDaInfo: () -> Unit = {},
    val onSendAuth: () -> Unit = {},
    val onSendCert: () -> Unit = {},
    val onSendEmiViaDa: () -> Unit = {},
    val onUploadPayload: () -> Unit = {},
    val onImportXFlashJson: (String) -> Result<XFlashCommandMap> = { Result.failure(IllegalStateException("Not wired")) },
    val onExportXFlashJson: () -> String = { "" },
    val onResetXFlashMap: () -> Unit = {},
    val onImportXmlV6Json: (String) -> Result<XmlV6Schema> = { Result.failure(IllegalStateException("Not wired")) },
    val onExportXmlV6Json: () -> String = { "" },
    val onResetXmlV6Schema: () -> Unit = {},
    val onClearAuthHistory: () -> Unit = {},
    val onImportSlaKeyring: () -> Unit = {},
    val onClearSlaKeyring: () -> Unit = {}
)

/**
 * Compact one-line summary pill displayed at the top of the Flash hub that launches [DaAuthSheet].
 */
@Composable
fun DaAuthSummaryRow(
    props: DaAuthSheetProps,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val daLabel = props.daInspection?.fileName?.let { name ->
        if (name.length > 16) name.take(14) + "…" else name
    } ?: "None"
    val authLabel = when {
        props.authFile != null -> "Auth"
        props.slaKeyringCount > 0 -> "${props.slaKeyringCount} key(s)"
        else -> "Auto"
    }
    val hasConfigured = props.daInspection != null || props.authFile != null || props.certFile != null || props.preloaderFile != null
    val shape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .liquidGlassSurface(
                shape = shape,
                borderColor = if (hasConfigured) MaterialTheme.colorScheme.primary.copy(alpha = 0.48f) else sem.cardBorder,
                preferredGlassAlpha = if (isIosGlass) (if (sem.isDark) 0.56f else 0.72f) else null
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag("open_da_auth_sheet_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Key,
            contentDescription = null,
            tint = if (hasConfigured) MaterialTheme.colorScheme.primary else sem.textSecondary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "DA & Auth",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = sem.textPrimary
        )
        Text(
            text = "DA: $daLabel · Auth: $authLabel",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = sem.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = "Open DA and Auth settings",
            tint = sem.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Unified Liquid Glass modal sheet consolidating Download Agent, Auth, Cert, Preloader/EMI,
 * advanced overrides, and protocol schema inspection — zero hero banners, zero duplicate tabs,
 * zero dead Clear buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaAuthSheet(
    props: DaAuthSheetProps,
    deviceMode: DeviceMode,
    operationState: OperationState,
    onCancel: () -> Unit,
    onDismissStatus: () -> Unit,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isRunning = operationState is OperationState.Running
    val textFieldColors = mtkTextFieldColors()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showAdvanced by remember { mutableStateOf(false) }
    var showHexDump by remember { mutableStateOf(false) }
    var showKeyringMenu by remember { mutableStateOf(false) }
    var showXFlashDialog by remember { mutableStateOf(false) }
    var showXmlV6Dialog by remember { mutableStateOf(false) }
    var xflashJsonDraft by remember { mutableStateOf("") }
    var xmlV6JsonDraft by remember { mutableStateOf("") }
    var xflashError by remember { mutableStateOf<String?>(null) }
    var xmlV6Error by remember { mutableStateOf<String?>(null) }

    val sheetBg = when {
        tokens.isAmoled -> Color(0xFF0A0F18)
        sem.isDark -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f)
        else -> Color(0xFFF7FAFF)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = LOCKED_CARD_CORNER_DP, topEnd = LOCKED_CARD_CORNER_DP),
        containerColor = sheetBg,
        contentColor = sem.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row + subtle secondary menu for optional sla_keys.json import
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "DA & Auth",
                    style = MaterialTheme.typography.headlineSmall,
                    color = sem.textPrimary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(
                            onClick = { showKeyringMenu = true },
                            modifier = Modifier.testTag("da_auth_overflow_menu")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More auth options",
                                tint = sem.textSecondary
                            )
                        }
                        DropdownMenu(
                            expanded = showKeyringMenu,
                            onDismissRequest = { showKeyringMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import sla_keys.json") },
                                onClick = {
                                    showKeyringMenu = false
                                    props.onImportSlaKeyring()
                                }
                            )
                            if (props.slaKeyringCount > 0) {
                                DropdownMenuItem(
                                    text = { Text("Clear keyring (${props.slaKeyringCount})") },
                                    onClick = {
                                        showKeyringMenu = false
                                        props.onClearSlaKeyring()
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close DA & Auth",
                            tint = sem.textSecondary
                        )
                    }
                }
            }

            if (operationState !is OperationState.Idle) {
                OperationStatusBanner(
                    state = operationState,
                    onCancel = onCancel,
                    onDismiss = onDismissStatus
                )
            }

            // Compact status strip (Active Engine, TARGET_CONFIG, SLA Signer)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        denseData = true
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TelemetryKeyValue(
                    "Active Engine",
                    props.activeDaProtocol.label,
                    valueColor = sem.brom
                )
                TelemetryKeyValue(
                    "TARGET_CONFIG",
                    props.targetConfig?.let {
                        "SBC ${if (it.sbcEnabled) "ON" else "OFF"} · DAA ${if (it.daaEnabled) "ON" else "OFF"} · SLA ${if (it.slaEnabled) "ON" else "OFF"}"
                    } ?: "Unread",
                    valueColor = if (props.targetConfig?.daaEnabled == true || props.targetConfig?.slaEnabled == true) sem.warning else sem.textSecondary
                )
                TelemetryKeyValue(
                    "SLA Signer",
                    if (props.slaKeyringCount > 0) "${props.slaKeyringCount} key(s) loaded" else "Manual prompt",
                    valueColor = if (props.slaKeyringCount > 0) sem.okTeal else sem.textSecondary
                )
            }

            // Single unified file list (DA, Auth, Cert, Preloader/EMI)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(LOCKED_CARD_CORNER_DP),
                        denseData = true
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CompactFilePickerRow(
                    title = props.daInspection?.fileName ?: "Select DA (.bin)",
                    subtitle = props.daInspection?.let { "${it.format.label} · ${formatByteSize(it.fileSize)}" },
                    hasFile = props.daInspection != null,
                    pickTag = "pick_da_button",
                    clearTag = "clear_da_button",
                    onPick = props.onPickDa,
                    onClear = props.onClearDa
                )

                props.daInspection?.warning?.let { warn ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.warning, modifier = Modifier.size(15.dp))
                        Text(warn, style = MaterialTheme.typography.bodySmall, color = sem.warning)
                    }
                }

                if (props.daInspection != null && props.daInspection.entries.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        props.daInspection.entries.take(4).forEach { entry ->
                            val selected = props.daParams.selectedEntryIndex == entry.index
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { props.onSelectDaEntry(entry.index) },
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else sem.consoleBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else sem.cardBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Entry #${entry.index} · HW ${entry.hwCode.toHex16()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (entry.valid) sem.okTeal else sem.warning
                                        )
                                        Text(
                                            text = "${entry.regionOffset.toHex32()} · ${entry.regionLength}B · ${entry.loadAddress.toHex32()}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp,
                                            color = sem.textSecondary
                                        )
                                    }
                                    Text(
                                        text = if (entry.valid) "VALID" else "MANUAL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.valid) sem.okTeal else sem.warning
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.5f))

                CompactFilePickerRow(
                    title = props.authFile?.name ?: "Auth (.auth/.bin) · Optional",
                    subtitle = props.authFile?.let { f ->
                        props.authInspection?.let { "${formatByteSize(f.size)} · ${it.formatHint}" } ?: formatByteSize(f.size)
                    },
                    hasFile = props.authFile != null,
                    pickTag = "pick_auth_button",
                    clearTag = "clear_auth_button",
                    onPick = props.onPickAuth,
                    onClear = props.onClearAuth
                )
                if (props.authFile != null) {
                    val sendAuthGate = OpGate.evaluate(OpAction.SEND_AUTH, deviceMode, isRunning, hasRequiredFile = true)
                    OutlinedButton(
                        onClick = props.onSendAuth,
                        enabled = sendAuthGate.isAllowed,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("send_auth_button")
                    ) {
                        Text(stringResource(R.string.action_send_auth))
                    }
                }

                HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.5f))

                CompactFilePickerRow(
                    title = props.certFile?.name ?: "Cert (.cert/.bin) · Optional",
                    subtitle = props.certFile?.let { f ->
                        props.certInspection?.let { "${formatByteSize(f.size)} · ${it.formatHint}" } ?: formatByteSize(f.size)
                    },
                    hasFile = props.certFile != null,
                    pickTag = "pick_cert_button",
                    clearTag = "clear_cert_button",
                    onPick = props.onPickCert,
                    onClear = props.onClearCert
                )
                if (props.certFile != null) {
                    val sendCertGate = OpGate.evaluate(OpAction.SEND_CERT, deviceMode, isRunning, hasRequiredFile = true)
                    OutlinedButton(
                        onClick = props.onSendCert,
                        enabled = sendCertGate.isAllowed,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("send_cert_button")
                    ) {
                        Text(stringResource(R.string.action_send_cert))
                    }
                }

                HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.5f))

                CompactFilePickerRow(
                    title = props.preloaderFile?.name ?: "Preloader / EMI (.bin) · Optional",
                    subtitle = props.preloaderFile?.let { formatByteSize(it.size) },
                    hasFile = props.preloaderFile != null,
                    pickTag = "pick_preloader_button",
                    clearTag = "clear_preloader_button",
                    onPick = props.onPickPreloader,
                    onClear = props.onClearPreloader
                )
                if (props.preloaderFile != null) {
                    val emiGate = OpGate.evaluate(OpAction.DA_QUERY_INFO, deviceMode, isRunning)
                    OutlinedButton(
                        onClick = props.onSendEmiViaDa,
                        enabled = emiGate.isAllowed,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("send_emi_button")
                    ) {
                        Text("Init EMI")
                    }
                }
            }

            // Primary DA actions (concise, zero disabled micro-captions)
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
                        .height(50.dp)
                        .testTag("da_stop_cancel_button")
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Cancel Transfer", fontWeight = FontWeight.Bold)
                }
            } else {
                val sendDaGate = OpGate.evaluate(OpAction.SEND_DA, deviceMode, isRunning, hasRequiredFile = props.daInspection != null)
                val primaryColor = MaterialTheme.colorScheme.primary
                Button(
                    onClick = props.onSendDa,
                    enabled = sendDaGate.isAllowed,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = ContrastVerifier.bestForegroundFor(primaryColor),
                        disabledContainerColor = sem.slateButton,
                        disabledContentColor = sem.textMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("send_da_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send DA", fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val jumpGate = OpGate.evaluate(OpAction.JUMP_DA, deviceMode, isRunning, hasRequiredFile = props.daInspection != null)
                OutlinedButton(
                    onClick = props.onJumpDa,
                    enabled = jumpGate.isAllowed,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("jump_da_button")
                ) {
                    Text("Jump DA", maxLines = 1)
                }
                val queryGate = OpGate.evaluate(OpAction.DA_QUERY_INFO, deviceMode, isRunning)
                OutlinedButton(
                    onClick = props.onQueryDaInfo,
                    enabled = queryGate.isAllowed,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("query_da_info_button")
                ) {
                    Text("Query Info", maxLines = 1)
                }
            }

            if (props.targetConfig?.daaEnabled == true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(sem.warningContainer)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.warning, modifier = Modifier.size(18.dp))
                    Text(
                        text = "DAA active — OEM-signed DA required",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.warning
                    )
                }
            }

            props.daStorageInfo?.let { info ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(shape = RoundedCornerShape(16.dp), denseData = true)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("DA Storage", style = MaterialTheme.typography.titleSmall, color = sem.okTeal)
                    TelemetryKeyValue("Protocol", info.daVersion, valueColor = sem.brom)
                    TelemetryKeyValue("Storage", info.storageType)
                    if (info.packetLengthBytes > 0L) TelemetryKeyValue("Packet Len", formatByteSize(info.packetLengthBytes))
                    if (info.chipIdHex.isNotBlank()) TelemetryKeyValue("Chip ID", info.chipIdHex)
                }
            }

            if (props.authHistory.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassSurface(shape = RoundedCornerShape(16.dp), denseData = true)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auth History", style = MaterialTheme.typography.titleSmall, color = sem.textPrimary)
                        TextButton(onClick = props.onClearAuthHistory) {
                            Text("Clear")
                        }
                    }
                    props.authHistory.take(5).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${entry.stage} · ${entry.fileName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = entry.statusHex,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (entry.success) sem.okTeal else sem.danger
                            )
                        }
                    }
                }
            }

            // Default-collapsed "Advanced" disclosure row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(horizontal = 8.dp)
                    .testTag("da_advanced_disclosure"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Advanced",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle advanced DA options",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = props.daParams.loadAddressHex,
                            onValueChange = { v -> props.onUpdateDaParams { it.copy(loadAddressHex = v) } },
                            label = { Text("Load Address") },
                            singleLine = true,
                            colors = textFieldColors,
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = props.daParams.sigLenText,
                            onValueChange = { v -> props.onUpdateDaParams { it.copy(sigLenText = v) } },
                            label = { Text("Signature Len") },
                            singleLine = true,
                            colors = textFieldColors,
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = props.daParams.offsetHex,
                            onValueChange = { v -> props.onUpdateDaParams { it.copy(offsetHex = v) } },
                            label = { Text("DA1 Offset") },
                            singleLine = true,
                            colors = textFieldColors,
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = props.daParams.lengthText,
                            onValueChange = { v -> props.onUpdateDaParams { it.copy(lengthText = v) } },
                            label = { Text("Slice Len (B)") },
                            singleLine = true,
                            colors = textFieldColors,
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = props.bromPayloadAddrHex,
                        onValueChange = props.onUpdatePayloadAddr,
                        label = { Text("BROM Payload Address") },
                        singleLine = true,
                        colors = textFieldColors,
                        textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth()
                    )
                    val uploadPayloadGate = OpGate.evaluate(
                        action = OpAction.UPLOAD_PAYLOAD,
                        deviceMode = deviceMode,
                        isBusy = isRunning,
                        hasRequiredFile = props.bromPayloadFile != null
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = props.onPickPayload,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_payload_button")
                        ) {
                            Text(props.bromPayloadFile?.name ?: "Payload (.bin)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = props.onUploadPayload,
                            enabled = uploadPayloadGate.isAllowed,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("upload_payload_button")
                        ) {
                            Text("Upload")
                        }
                    }

                    if (props.daInspection != null) {
                        TextButton(
                            onClick = { showHexDump = !showHexDump },
                            modifier = Modifier.testTag("toggle_da_hexdump_button")
                        ) {
                            Text(if (showHexDump) "Hide Header Hex" else "Show Header Hex")
                        }
                        AnimatedVisibility(visible = showHexDump) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                shape = RoundedCornerShape(10.dp),
                                color = sem.consoleBg,
                                border = BorderStroke(1.dp, sem.cardBorder)
                            ) {
                                Text(
                                    text = props.daInspection.headerHexPreview,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    color = sem.brom,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    ProtocolSchemaCard(
                        xflashMap = props.xflashMap,
                        xmlV6Schema = props.xmlV6Schema,
                        activeProtocol = props.activeDaProtocol,
                        onImportXFlashJsonClick = {
                            xflashJsonDraft = props.onExportXFlashJson()
                            xflashError = null
                            showXFlashDialog = true
                        },
                        onExportXFlashTemplate = {
                            xflashJsonDraft = props.onExportXFlashJson()
                            xflashError = null
                            showXFlashDialog = true
                        },
                        onResetXFlashMap = props.onResetXFlashMap,
                        onImportXmlSchemaClick = {
                            xmlV6JsonDraft = props.onExportXmlV6Json()
                            xmlV6Error = null
                            showXmlV6Dialog = true
                        },
                        onExportXmlTemplate = {
                            xmlV6JsonDraft = props.onExportXmlV6Json()
                            xmlV6Error = null
                            showXmlV6Dialog = true
                        },
                        onResetXmlSchema = props.onResetXmlV6Schema
                    )
                }
            }
        }
    }

    if (showXFlashDialog) {
        AlertDialog(
            onDismissRequest = { showXFlashDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            title = { Text("XFlash Command Map JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xflashJsonDraft,
                        onValueChange = {
                            xflashJsonDraft = it
                            xflashError = null
                        },
                        minLines = 8,
                        maxLines = 12,
                        colors = textFieldColors,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("xflash_json_input")
                    )
                    xflashError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = sem.danger) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        props.onImportXFlashJson(xflashJsonDraft).fold(
                            onSuccess = { showXFlashDialog = false },
                            onFailure = { xflashError = it.message ?: "Invalid JSON" }
                        )
                    },
                    modifier = Modifier.testTag("save_xflash_json_button")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showXFlashDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showXmlV6Dialog) {
        AlertDialog(
            onDismissRequest = { showXmlV6Dialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            title = { Text("XML V6 Schema JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xmlV6JsonDraft,
                        onValueChange = {
                            xmlV6JsonDraft = it
                            xmlV6Error = null
                        },
                        minLines = 8,
                        maxLines = 12,
                        colors = textFieldColors,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("xml_v6_json_input")
                    )
                    xmlV6Error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = sem.danger) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        props.onImportXmlV6Json(xmlV6JsonDraft).fold(
                            onSuccess = { showXmlV6Dialog = false },
                            onFailure = { xmlV6Error = it.message ?: "Invalid JSON" }
                        )
                    },
                    modifier = Modifier.testTag("save_xml_v6_json_button")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showXmlV6Dialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

/**
 * Shared compact file picker row used identically by DA, Auth, Cert, and Preloader/EMI.
 * Renders the compact `×` clear IconButton strictly only after a file is selected.
 */
@Composable
fun CompactFilePickerRow(
    title: String,
    subtitle: String?,
    hasFile: Boolean,
    pickTag: String,
    clearTag: String,
    onPick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Description,
            contentDescription = null,
            tint = if (hasFile) sem.okTeal else sem.textSecondary,
            modifier = Modifier.size(19.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontFamily = if (hasFile) JetBrainsMonoFontFamily else MaterialTheme.typography.labelLarge.fontFamily,
                color = if (hasFile) sem.textPrimary else sem.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = sem.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        OutlinedButton(
            onClick = onPick,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .height(48.dp)
                .testTag(pickTag)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (hasFile) "Change" else "Select", fontSize = 12.sp, maxLines = 1)
        }
        if (hasFile) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.testTag(clearTag)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear selection",
                    tint = sem.warning,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
