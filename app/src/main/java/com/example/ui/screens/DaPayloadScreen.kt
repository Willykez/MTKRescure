package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.components.DaHeroBanner
import com.example.ui.components.OpGateReasonLine
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.ProtocolSchemaCard
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TelemetryKeyValue
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkPrimaryBlue
import com.example.ui.theme.MtkSendDaGradientBrush
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import com.example.ui.viewmodel.DaManualParams
import com.example.ui.viewmodel.PickedFile

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DaPayloadScreen(
    daInspection: DaInspectionResult?,
    daParams: DaManualParams,
    targetConfig: TargetConfig?,
    authFile: PickedFile?,
    certFile: PickedFile?,
    preloaderFile: PickedFile?,
    bromPayloadFile: PickedFile?,
    bromPayloadAddrHex: String,
    xflashMap: XFlashCommandMap,
    deviceMode: DeviceMode,
    operationState: OperationState,
    onPickDa: () -> Unit,
    onPickAuth: () -> Unit,
    onPickCert: () -> Unit,
    onPickPreloader: () -> Unit,
    onPickPayload: () -> Unit,
    onClearDa: () -> Unit,
    onClearAuth: () -> Unit,
    onClearPreloader: () -> Unit,
    onSelectDaEntry: (Int) -> Unit,
    onUpdateDaParams: ((DaManualParams) -> DaManualParams) -> Unit,
    onUpdatePayloadAddr: (String) -> Unit,
    onSendDa: () -> Unit,
    onJumpDa: () -> Unit,
    onSendAuth: () -> Unit,
    onSendCert: () -> Unit,
    onUploadPayload: () -> Unit,
    onImportXFlashJson: (String) -> Result<XFlashCommandMap>,
    onExportXFlashJson: () -> String,
    onResetXFlashMap: () -> Unit,
    onCancel: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
    xmlV6Schema: XmlV6Schema = XmlV6Schema(),
    activeDaProtocol: DaProtocolType = DaProtocolType.V5_XFLASH,
    daStorageInfo: DaDeviceStorageInfo? = null,
    authInspection: AuthFileInspection? = null,
    certInspection: AuthFileInspection? = null,
    authHistory: List<AuthHistoryEntry> = emptyList(),
    onQueryDaInfo: () -> Unit = {},
    onSendEmiViaDa: () -> Unit = {},
    onImportXmlV6Json: (String) -> Result<XmlV6Schema> = { Result.failure(IllegalStateException("Not wired")) },
    onExportXmlV6Json: () -> String = { xmlV6Schema.toJson() },
    onResetXmlV6Schema: () -> Unit = {},
    onClearAuthHistory: () -> Unit = {},
    slaKeyringCount: Int = 0,
    onImportSlaKeyring: () -> Unit = {},
    onClearSlaKeyring: () -> Unit = {}
) {
    val sem = LocalTelemetryColors.current
    val isRunning = operationState is OperationState.Running
    var selectedSegment by remember { mutableIntStateOf(0) } // 0 = DA & Protocol, 1 = Auth & SLA
    var showAdvanced by remember { mutableStateOf(false) }
    var showHexDump by remember { mutableStateOf(false) }
    var showXFlashDialog by remember { mutableStateOf(false) }
    var showXmlV6Dialog by remember { mutableStateOf(false) }
    var xflashJsonDraft by remember { mutableStateOf("") }
    var xmlV6JsonDraft by remember { mutableStateOf("") }
    var xflashError by remember { mutableStateOf<String?>(null) }
    var xmlV6Error by remember { mutableStateOf<String?>(null) }

    val textFieldColors = mtkTextFieldColors()

    val tokens = LocalAppearanceTokens.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = tokens.horizontalGutterDp,
            end = tokens.horizontalGutterDp,
            top = 10.dp,
            bottom = 10.dp + tokens.extraBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.sectionSpacingDp)
    ) {
        if (operationState !is OperationState.Idle) {
            item {
                OperationStatusBanner(
                    state = operationState,
                    onCancel = onCancel,
                    onDismiss = onDismissStatus
                )
            }
        }

        // Top Purple-Indigo Gradient Hero Banner
        item {
            DaHeroBanner()
        }

        // 2-Way Segmented Pill Control: [ DA & Protocol ] [ Auth & SLA ]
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
                    DaSegmentPill(
                        label = "DA & Protocol",
                        icon = Icons.Rounded.Memory,
                        selected = selectedSegment == 0,
                        onClick = { selectedSegment = 0 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("da_tab_protocol")
                    )
                    DaSegmentPill(
                        label = "Auth & SLA",
                        icon = Icons.Rounded.Key,
                        selected = selectedSegment == 1,
                        onClick = { selectedSegment = 1 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("da_tab_auth")
                    )
                }
            }
        }

        // Download Agent (DA) Card — Compact single-row selector + Clear
        item {
            TelemetryCard(
                title = "Download Agent (DA)",
                borderColor = if (selectedSegment == 0) sem.blue.copy(alpha = 0.75f) else sem.cardBorder
            ) {
                CompactSafFileRow(
                    title = daInspection?.fileName ?: "No DA file selected",
                    subtitle = daInspection?.let {
                        "${it.format.label} • ${formatByteSize(it.fileSize)}"
                    } ?: "Select a real .bin DA via SAF (detects V5/V6 magic)",
                    hasFile = daInspection != null,
                    pickLabel = if (daInspection != null) "Change" else "Select",
                    pickTag = "pick_da_button",
                    clearTag = "clear_da_button",
                    onPick = onPickDa,
                    onClear = onClearDa
                )

                daInspection?.warning?.let { warn ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = sem.warningContainer,
                        border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.warning, modifier = Modifier.size(16.dp))
                            Text(warn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }

                if (daInspection != null && daInspection.entries.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Detected DA Entries", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        daInspection.entries.take(6).forEach { entry ->
                            val selected = daParams.selectedEntryIndex == entry.index
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectDaEntry(entry.index) },
                                color = if (selected) sem.blueContainer else sem.consoleBg,
                                border = BorderStroke(1.dp, if (selected) sem.blue else sem.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Entry #${entry.index} • HW ${entry.hwCode.toHex16()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (entry.valid) sem.ok else sem.warning
                                        )
                                        Text(
                                            text = "off=${entry.regionOffset.toHex32()} len=${entry.regionLength}B addr=${entry.loadAddress.toHex32()}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (entry.valid) "VALID" else "MANUAL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.valid) sem.ok else sem.warning
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optional AUTH, Cert & Diagnostics Card (prominent on Auth & SLA tab)
        item {
            TelemetryCard(
                title = "Auth, Cert & SLA Diagnostics",
                borderColor = if (selectedSegment == 1) sem.blue.copy(alpha = 0.75f) else sem.cardBorder
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Active TARGET_CONFIG readiness summary
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = sem.surfaceElevated,
                        border = BorderStroke(1.dp, sem.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TelemetryKeyValue(
                                "Active Engine",
                                activeDaProtocol.label,
                                valueColor = sem.brom
                            )
                            TelemetryKeyValue(
                                "TARGET_CONFIG",
                                targetConfig?.let {
                                    "SBC=${if (it.sbcEnabled) "ON" else "OFF"} • DAA=${if (it.daaEnabled) "ON" else "OFF"} • SLA=${if (it.slaEnabled) "ON" else "OFF"}"
                                } ?: "Unread — connect in BROM/Preloader",
                                valueColor = if (targetConfig?.daaEnabled == true || targetConfig?.slaEnabled == true) sem.warning else sem.textSecondary
                            )
                            TelemetryKeyValue(
                                "SLA Signer",
                                "Interactive Manual Hex / .bin Prompt",
                                valueColor = sem.textSecondary
                            )
                            TelemetryKeyValue(
                                "SLA Keyring",
                                if (slaKeyringCount == 0) "0 keys (none bundled)" else "$slaKeyringCount imported key(s)",
                                valueColor = if (slaKeyringCount > 0) sem.okTeal else sem.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onImportSlaKeyring,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("da_import_sla_keyring")
                                ) {
                                    Text("Import sla_keys.json", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (slaKeyringCount > 0) {
                                    OutlinedButton(
                                        onClick = onClearSlaKeyring,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f)),
                                        modifier = Modifier.height(48.dp).testTag("da_clear_sla_keyring")
                                    ) {
                                        Text("Clear", color = sem.warning, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Optional AUTH File (.auth/.bin)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = authInspection?.let { "${it.formatHint} • SHA-256: ${it.sha256Hex.take(16)}…" }
                                ?: "For DAA/SLA; OEM Preloader challenges require authorized signing",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        CompactSafFileRow(
                            title = authFile?.name ?: "Not selected • Optional",
                            subtitle = authFile?.let { formatByteSize(it.size) } ?: "Tap to select .auth / .bin",
                            hasFile = authFile != null,
                            pickLabel = if (authFile != null) "Change" else "Select",
                            pickTag = "pick_auth_button",
                            clearTag = "clear_auth_button",
                            onPick = onPickAuth,
                            onClear = onClearAuth
                        )
                        if (authFile != null) {
                            val sendAuthGate = OpGate.evaluate(
                                action = OpAction.SEND_AUTH,
                                deviceMode = deviceMode,
                                isBusy = isRunning,
                                hasRequiredFile = true
                            )
                            OutlinedButton(
                                onClick = onSendAuth,
                                enabled = sendAuthGate.isAllowed,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("send_auth_button")
                            ) {
                                Text(stringResource(R.string.action_send_auth))
                            }
                            OpGateReasonLine(gate = sendAuthGate)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Certificate File (.cert/.bin)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        certInspection?.let { info ->
                            Text(
                                text = "${info.formatHint} • SHA-256: ${info.sha256Hex.take(16)}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPickCert,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_cert_button")
                            ) {
                                Text(certFile?.name ?: "Select Cert", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (certFile != null) {
                                val sendCertGate = OpGate.evaluate(
                                    action = OpAction.SEND_CERT,
                                    deviceMode = deviceMode,
                                    isBusy = isRunning,
                                    hasRequiredFile = true
                                )
                                OutlinedButton(
                                    onClick = onSendCert,
                                    enabled = sendCertGate.isAllowed,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("send_cert_button")
                                ) {
                                    Text("Send Cert")
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Optional Preloader / EMI File (.bin)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "DRAM/EMI init is only needed on BROM cold start; Preloader may already init DRAM.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        CompactSafFileRow(
                            title = preloaderFile?.name ?: "Not selected • Optional",
                            subtitle = preloaderFile?.let { formatByteSize(it.size) } ?: "Tap to select preloader/EMI .bin",
                            hasFile = preloaderFile != null,
                            pickLabel = if (preloaderFile != null) "Change" else "Select",
                            pickTag = "pick_preloader_button",
                            clearTag = "clear_preloader_button",
                            onPick = onPickPreloader,
                            onClear = onClearPreloader
                        )
                        if (preloaderFile != null) {
                            val emiGate = OpGate.evaluate(
                                action = OpAction.DA_QUERY_INFO,
                                deviceMode = deviceMode,
                                isBusy = isRunning
                            )
                            OutlinedButton(
                                onClick = onSendEmiViaDa,
                                enabled = emiGate.isAllowed,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("send_emi_button")
                            ) {
                                Text("Init EMI via ${activeDaProtocol.label}")
                            }
                        }
                    }

                    if (selectedSegment == 1 || authHistory.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Authorization History (${authHistory.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = sem.textPrimary
                                )
                                if (authHistory.isNotEmpty()) {
                                    TextButton(onClick = onClearAuthHistory) {
                                        Text("Clear")
                                    }
                                }
                            }
                            if (authHistory.isEmpty()) {
                                Text(
                                    text = "No auth/cert exchanges recorded yet. Raw signed tokens are never stored.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.textSecondary
                                )
                            } else {
                                authHistory.take(5).forEach { entry ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = sem.surfaceElevated,
                                        border = BorderStroke(1.dp, sem.cardBorder)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${entry.stage} • ${entry.fileName}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = sem.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${entry.timestampText} • ${entry.sha256Prefix}…",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = sem.textSecondary
                                                )
                                            }
                                            Text(
                                                text = entry.statusHex,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                color = if (entry.success) sem.okTeal else sem.danger
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Manual Overrides Card (side-by-side Load Address & Signature Len)
        item {
            TelemetryCard(
                title = "Manual Overrides",
                borderColor = sem.cardBorder
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Load Address:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        OutlinedTextField(
                            value = daParams.loadAddressHex,
                            onValueChange = { v -> onUpdateDaParams { it.copy(loadAddressHex = v) } },
                            singleLine = true,
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Signature Len:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        OutlinedTextField(
                            value = daParams.sigLenText,
                            onValueChange = { v -> onUpdateDaParams { it.copy(sigLenText = v) } },
                            singleLine = true,
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Expandable advanced DA1/DA2 offset, Cert, BROM payload, Header Hex, XFlash Map
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DA1/DA2 Offset, Cert, Payload & XFlash Map",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.blue
                    )
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle advanced DA overrides",
                        tint = sem.blue,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = daParams.offsetHex,
                                onValueChange = { v -> onUpdateDaParams { it.copy(offsetHex = v) } },
                                label = { Text("DA1 Offset (hex)") },
                                singleLine = true,
                                colors = textFieldColors,
                                textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = daParams.lengthText,
                                onValueChange = { v -> onUpdateDaParams { it.copy(lengthText = v) } },
                                label = { Text("Slice Len (B)") },
                                singleLine = true,
                                colors = textFieldColors,
                                textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Cert picker
                        val sendCertGate = OpGate.evaluate(
                            action = OpAction.SEND_CERT,
                            deviceMode = deviceMode,
                            isBusy = isRunning,
                            hasRequiredFile = certFile != null
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onPickCert,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_cert_button")
                            ) {
                                Text(certFile?.name ?: "Pick cert", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onSendCert,
                                enabled = sendCertGate.isAllowed,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("send_cert_button")
                            ) {
                                Text(stringResource(R.string.action_send_cert))
                            }
                        }
                        if (!sendCertGate.isAllowed) {
                            OpGateReasonLine(gate = sendCertGate, centered = false)
                        }

                        // BROM Payload (.bin)
                        OutlinedTextField(
                            value = bromPayloadAddrHex,
                            onValueChange = onUpdatePayloadAddr,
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
                            hasRequiredFile = bromPayloadFile != null
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onPickPayload,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_payload_button")
                            ) {
                                Text(bromPayloadFile?.name ?: "Payload .bin", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onUploadPayload,
                                enabled = uploadPayloadGate.isAllowed,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("upload_payload_button")
                            ) {
                                Text("Upload")
                            }
                        }
                        if (!uploadPayloadGate.isAllowed) {
                            OpGateReasonLine(gate = uploadPayloadGate, centered = false)
                        }

                        // Header Hex Preview toggle
                        if (daInspection != null) {
                            TextButton(
                                onClick = { showHexDump = !showHexDump },
                                modifier = Modifier.testTag("toggle_da_hexdump_button")
                            ) {
                                Text(if (showHexDump) "Hide 0x100 Header Hex" else "Show 0x100 Header Hex")
                            }
                            AnimatedVisibility(visible = showHexDump) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    shape = RoundedCornerShape(8.dp),
                                    color = sem.consoleBg,
                                    border = BorderStroke(1.dp, sem.cardBorder)
                                ) {
                                    Text(
                                        text = daInspection.headerHexPreview,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp,
                                        color = sem.brom,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }

                    }
                }
            }
        }

        // Always-visible Protocol Schema Card + DA Storage readout on DA & Protocol tab
        if (selectedSegment == 0) {
            item {
                ProtocolSchemaCard(
                    xflashMap = xflashMap,
                    xmlV6Schema = xmlV6Schema,
                    activeProtocol = activeDaProtocol,
                    onImportXFlashJsonClick = {
                        xflashJsonDraft = onExportXFlashJson()
                        xflashError = null
                        showXFlashDialog = true
                    },
                    onExportXFlashTemplate = {
                        xflashJsonDraft = onExportXFlashJson()
                        xflashError = null
                        showXFlashDialog = true
                    },
                    onResetXFlashMap = onResetXFlashMap,
                    onImportXmlSchemaClick = {
                        xmlV6JsonDraft = onExportXmlV6Json()
                        xmlV6Error = null
                        showXmlV6Dialog = true
                    },
                    onExportXmlTemplate = {
                        xmlV6JsonDraft = onExportXmlV6Json()
                        xmlV6Error = null
                        showXmlV6Dialog = true
                    },
                    onResetXmlSchema = onResetXmlV6Schema
                )
            }

            if (daStorageInfo != null) {
                item {
                    TelemetryCard(title = "Active DA Storage Info", borderColor = sem.okTeal.copy(alpha = 0.6f)) {
                        TelemetryKeyValue("Protocol", daStorageInfo.daVersion, valueColor = sem.brom)
                        TelemetryKeyValue("Storage", daStorageInfo.storageType)
                        if (daStorageInfo.packetLengthBytes > 0L) {
                            TelemetryKeyValue("Packet Len", formatByteSize(daStorageInfo.packetLengthBytes))
                        }
                        if (daStorageInfo.chipIdHex.isNotBlank()) {
                            TelemetryKeyValue("Chip ID", daStorageInfo.chipIdHex)
                        }
                    }
                }
            }
        }

        // Primary SEND DA TO DEVICE (Blue-to-Indigo gradient) + Secondary JUMP DA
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
                            .testTag("da_stop_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("STOP / CANCEL TRANSFER", fontWeight = FontWeight.Bold)
                    }
                } else {
                    val sendDaGate = OpGate.evaluate(
                        action = OpAction.SEND_DA,
                        deviceMode = deviceMode,
                        isBusy = isRunning,
                        hasRequiredFile = daInspection != null
                    )
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (sendDaGate.isAllowed) MtkSendDaGradientBrush
                                    else androidx.compose.ui.graphics.SolidColor(sem.slateButton)
                                )
                        ) {
                            Button(
                                onClick = onSendDa,
                                enabled = sendDaGate.isAllowed,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = contrastForeground(MtkPrimaryBlue),
                                    disabledContainerColor = Color.Transparent,
                                    disabledContentColor = sem.textMuted
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("send_da_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SEND DA TO DEVICE",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        OpGateReasonLine(gate = sendDaGate)
                    }
                }

                val jumpDaGate = OpGate.evaluate(
                    action = OpAction.JUMP_DA,
                    deviceMode = deviceMode,
                    isBusy = isRunning,
                    hasRequiredFile = daInspection != null
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onJumpDa,
                        enabled = jumpDaGate.isAllowed,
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
                            .testTag("jump_da_button")
                    ) {
                        Text(
                            text = "JUMP DA",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OpGateReasonLine(gate = jumpDaGate)
                }

                val queryGate = OpGate.evaluate(
                    action = OpAction.DA_QUERY_INFO,
                    deviceMode = deviceMode,
                    isBusy = isRunning
                )
                OutlinedButton(
                    onClick = onQueryDaInfo,
                    enabled = queryGate.isAllowed,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, sem.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("query_da_info_button")
                ) {
                    Text(
                        text = "QUERY STORAGE / DA INFO (${activeDaProtocol.label})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Dynamic bottom amber warning pill when DAA bit is set
                if (targetConfig?.daaEnabled == true) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = sem.warningContainer,
                        border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = sem.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "DAA active (0x04) — OEM-signed DA required for Preloader upload",
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.warning
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(6.dp)) }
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
                    Text(
                        "Paste verified opcodes from mtkclient xflash_lib.py. Leave unknown opcodes null to prevent blind commands.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = xflashJsonDraft,
                        onValueChange = {
                            xflashJsonDraft = it
                            xflashError = null
                        },
                        minLines = 8,
                        maxLines = 12,
                        colors = textFieldColors,
                        textStyle = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("xflash_json_input")
                    )
                    xflashError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = sem.danger)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportXFlashJson(xflashJsonDraft).fold(
                            onSuccess = { showXFlashDialog = false },
                            onFailure = { xflashError = it.message ?: "Invalid JSON" }
                        )
                    },
                    modifier = Modifier.testTag("save_xflash_json_button")
                ) {
                    Text("Save Map")
                }
            },
            dismissButton = {
                TextButton(onClick = { showXFlashDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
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
                    Text(
                        "Paste verified XML V6 data types & command templates. Leave unknown entries null (UNSET).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = xmlV6JsonDraft,
                        onValueChange = {
                            xmlV6JsonDraft = it
                            xmlV6Error = null
                        },
                        minLines = 8,
                        maxLines = 12,
                        colors = textFieldColors,
                        textStyle = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("xml_v6_json_input")
                    )
                    xmlV6Error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = sem.danger)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportXmlV6Json(xmlV6JsonDraft).fold(
                            onSuccess = { showXmlV6Dialog = false },
                            onFailure = { xmlV6Error = it.message ?: "Invalid XML V6 JSON" }
                        )
                    },
                    modifier = Modifier.testTag("save_xml_v6_json_button")
                ) {
                    Text("Save Schema")
                }
            },
            dismissButton = {
                TextButton(onClick = { showXmlV6Dialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun DaSegmentPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val bg = if (selected) sem.blue else Color.Transparent
    val fg = if (selected) contrastForeground(sem.blue) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 12.sp,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactSafFileRow(
    title: String,
    subtitle: String,
    hasFile: Boolean,
    pickLabel: String,
    pickTag: String,
    clearTag: String,
    onPick: () -> Unit,
    onClear: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, if (hasFile) sem.okTeal.copy(alpha = 0.55f) else sem.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = if (hasFile) sem.okTeal else sem.mutedText,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    fontFamily = if (hasFile) JetBrainsMonoFontFamily else MaterialTheme.typography.labelLarge.fontFamily,
                    color = if (hasFile) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onPick,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = sem.slateButton,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag(pickTag)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(pickLabel, fontSize = 11.sp, maxLines = 1)
            }
            TextButton(
                onClick = onClear,
                enabled = hasFile,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.testTag(clearTag)
            ) {
                Text(
                    text = "Clear",
                    fontSize = 11.sp,
                    color = if (hasFile) sem.warning else sem.mutedText.copy(alpha = 0.5f)
                )
            }
        }
    }
}

