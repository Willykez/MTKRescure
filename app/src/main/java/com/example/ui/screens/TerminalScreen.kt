package com.example.ui.screens

import android.content.ClipData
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.fastboot.FastbootCommandParser
import com.example.core.model.AttachedTerminalFile
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.TerminalLine
import com.example.core.model.TerminalLineKind
import com.example.core.model.formatByteSize
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import com.example.core.terminal.ConsoleCommands
import kotlinx.coroutines.launch

private val READ_INFO_CHIPS: List<String> get() = ConsoleCommands.READ_INFO_CHIPS
private val ACTION_CHIPS: List<String> get() = ConsoleCommands.ACTION_CHIPS

@Composable
fun TerminalScreen(
    snapshot: UsbDeviceSnapshot,
    fastbootVars: Map<String, String>,
    lines: List<TerminalLine>,
    history: List<String>,
    attachedFiles: List<AttachedTerminalFile>,
    cwd: String,
    operationState: OperationState,
    insertedToken: String?,
    onConsumeInsertedToken: () -> Unit,
    onExecuteCommand: (String) -> Unit,
    onClearTerminal: () -> Unit,
    onOpenFileBrowser: () -> Unit,
    onRemoveAttachedFile: (String) -> Unit,
    onCancelRunning: () -> Unit,
    onRescanUsb: () -> Unit,
    onRebootCommand: (String) -> Unit,
    adbAwaitingAuthMessage: String? = null,
    onOpenTargetFiles: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val isRunning = operationState is OperationState.Running
    var subView by rememberSaveable { mutableIntStateOf(1) } // 0=Device, 1=Terminal
    var inputText by rememberSaveable { mutableStateOf("") }
    var historyCursor by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    LaunchedEffect(insertedToken) {
        if (!insertedToken.isNullOrBlank()) {
            inputText = when {
                inputText.isBlank() -> "boot $insertedToken"
                inputText.endsWith(" ") -> inputText + insertedToken
                else -> "$inputText $insertedToken"
            }
            onConsumeInsertedToken()
        }
    }

    LaunchedEffect(lines.size, lines.lastOrNull()?.text) {
        if (lines.isNotEmpty() && subView == 1) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    fun submitCurrent() {
        val cmd = inputText.trim()
        if (cmd.isNotEmpty()) {
            onExecuteCommand(cmd)
            inputText = ""
            historyCursor = -1
        }
    }

    val isFbConnected = snapshot.mode == DeviceMode.FASTBOOT || snapshot.mode == DeviceMode.FASTBOOTD
    val isAdbMode = snapshot.mode.isAdbFamily
    val statusColor = when {
        isFbConnected || (isAdbMode && snapshot.isConnected) -> sem.okTeal
        snapshot.isConnected || isAdbMode -> sem.warning
        else -> sem.danger
    }
    val showQuickAttachPrompt = remember(inputText, attachedFiles.size) {
        val lower = inputText.trimStart().lowercase()
        (lower.startsWith("boot") || lower.startsWith("flash")) && attachedFiles.isEmpty()
    }

    val tokens = LocalAppearanceTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(
                start = tokens.horizontalGutterDp,
                end = tokens.horizontalGutterDp,
                top = 6.dp,
                bottom = 6.dp + tokens.extraBottomPadding
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header: segmented [DEVICE | TERMINAL] + clickable transport pill + rescan icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                color = sem.bottomBarBg,
                border = BorderStroke(1.dp, sem.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf("DEVICE", "TERMINAL").forEachIndexed { idx, label ->
                        val active = subView == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable { subView = idx }
                                .testTag("terminal_subview_$idx"),
                            color = if (active) sem.blueContainer else Color.Transparent,
                            border = if (active) BorderStroke(1.dp, sem.blue.copy(alpha = 0.7f)) else null,
                            shape = RoundedCornerShape(9.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = statusColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { subView = 0 }
                    .testTag("terminal_status_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = if (snapshot.mode == DeviceMode.DISCONNECTED) "OFFLINE" else snapshot.mode.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        maxLines = 1
                    )
                }
            }

            IconButton(
                onClick = onRescanUsb,
                modifier = Modifier.testTag("terminal_header_rescan")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Rescan USB devices",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        if (!adbAwaitingAuthMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = sem.warningContainer,
                border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = adbAwaitingAuthMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.warning,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onCancelRunning) {
                        Text("Cancel", color = sem.warning, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (subView == 0) {
            // Sleek DEVICE Sub-Tab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryCard(
                    title = "USB Interface & Transport",
                    borderColor = if (isFbConnected) sem.okTeal.copy(alpha = 0.5f) else sem.cardBorder
                ) {
                    val attached = snapshot.mode != DeviceMode.DISCONNECTED
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Usb,
                            contentDescription = null,
                            tint = if (isFbConnected) sem.okTeal else if (attached) sem.warning else sem.mutedText,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (attached) "${snapshot.mode.label} Connected" else "No USB OTG device attached",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (attached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (snapshot.hasPermission) "USB Host Permission Granted" else "Permission Pending / Not Required",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (snapshot.hasPermission) sem.okTeal else sem.mutedText
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    TerminalDeviceRow("VID : PID", if (attached) "%04X:%04X".format(snapshot.vendorId, snapshot.productId) else "—")
                    TerminalDeviceRow("Product", snapshot.productName?.takeIf { it.isNotBlank() } ?: "—")
                    TerminalDeviceRow("Serial", snapshot.serialNumber?.takeIf { it.isNotBlank() } ?: "—")
                    TerminalDeviceRow("Mode", snapshot.mode.label)
                    TerminalDeviceRow("Working Dir", cwd.substringAfterLast('/').ifBlank { cwd })
                    if (isAdbMode) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onOpenTargetFiles,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = sem.blue,
                                contentColor = contrastForeground(sem.blue)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("terminal_device_target_files")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (snapshot.mode == DeviceMode.ADB_SIDELOAD) "Open ADB Sideload" else "Browse Target Files (ADB)",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                TelemetryCard(
                    title = "Live Fastboot Variables",
                    borderColor = sem.cardBorder
                ) {
                    val gridItems = listOf(
                        "product" to (fastbootVars["product"] ?: "—"),
                        "unlocked" to (fastbootVars["unlocked"] ?: "—"),
                        "current-slot" to (fastbootVars["current-slot"] ?: "—"),
                        "is-userspace" to (fastbootVars["is-userspace"] ?: "—"),
                        "max-download-size" to (fastbootVars["max-download-size"] ?: "—"),
                        "secure" to (fastbootVars["secure"] ?: "—")
                    )
                    gridItems.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { (k, v) ->
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = sem.consoleBg,
                                    border = BorderStroke(1.dp, sem.cardBorder)
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                        Text(
                                            text = k,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = v,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = when {
                                                k == "unlocked" && v.equals("yes", true) -> sem.okTeal
                                                k == "unlocked" && v.equals("no", true) -> sem.warning
                                                else -> MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                subView = 1
                                onExecuteCommand("getvar all")
                            },
                            enabled = !isRunning,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = sem.blue),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Read getvar", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onRescanUsb,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = sem.slateButton,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("terminal_refresh_usb_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rescan", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }

                TelemetryCard(title = "One-Tap Power / Reboot", borderColor = sem.cardBorder) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "System" to "reboot",
                            "Bootloader" to "reboot-bootloader",
                            "FastbootD" to "reboot-fastboot"
                        ).forEach { (label, wire) ->
                            OutlinedButton(
                                onClick = { onRebootCommand(wire) },
                                enabled = isFbConnected && !isRunning,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRebootCommand("reboot-recovery") },
                            enabled = isFbConnected && !isRunning,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Recovery", fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onRebootCommand("powerdown") },
                            enabled = isFbConnected && !isRunning,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = sem.danger),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Power Off", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        } else {
            // Horizontally scrollable Quick Chips with right-edge gradient fade
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(end = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeReadChips = if (isAdbMode) ConsoleCommands.ADB_READ_CHIPS else READ_INFO_CHIPS
                    val activeActionChips = if (isAdbMode) ConsoleCommands.ADB_ACTION_CHIPS else ACTION_CHIPS
                    activeReadChips.forEach { cmd ->
                        QuickCmdChip(
                            label = cmd,
                            accent = sem.blue,
                            enabled = !isRunning,
                            onClick = { onExecuteCommand(cmd) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(sem.cardBorder)
                    )
                    activeActionChips.forEach { cmd ->
                        QuickCmdChip(
                            label = cmd.trim(),
                            accent = sem.okTeal,
                            enabled = !isRunning,
                            onClick = {
                                if (cmd.endsWith(" ")) {
                                    inputText = cmd
                                } else {
                                    onExecuteCommand(cmd)
                                }
                            }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(28.dp)
                        .height(34.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
                            )
                        )
                )
            }

            // Console Surface
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(sem.consoleBg)
                    .border(1.dp, sem.cardBorder, RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = sem.blue,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "FASTBOOT SHELL",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = sem.blue
                        )
                    }
                    Text(
                        text = cwd.substringAfterLast('/').ifBlank { "/" },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = sem.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = sem.cardBorder.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(6.dp))

                if (lines.size <= 1) {
                    // Smart Empty-State Cheat-Sheet Card (clears on first command)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = sem.bottomBarBg.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Quick Command Reference",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "• getvar all  — read device variables\n" +
                                    "• boot 'boot.img'  — temporary RAM boot\n" +
                                    "• flash vendor_boot 'file.img'  — flash partition\n" +
                                    "• inspect / hash <file>  — magic & SHA-256\n" +
                                    "• ls / cd / pwd  — browse local storage\n" +
                                    "• Tap FILE below to attach any .img safely.",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(lines, key = { it.id }) { line ->
                                val lineColor = when (line.kind) {
                                    TerminalLineKind.BANNER -> sem.blue
                                    TerminalLineKind.COMMAND -> MaterialTheme.colorScheme.onSurface
                                    TerminalLineKind.OKAY -> sem.okTeal
                                    TerminalLineKind.FAIL -> sem.danger
                                    TerminalLineKind.INFO -> sem.brom
                                    TerminalLineKind.WARN -> sem.warning
                                    TerminalLineKind.TX -> sem.blue
                                    TerminalLineKind.CANCEL -> sem.warning
                                    TerminalLineKind.LOCAL -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = line.text,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = tokens.state.logFontScaleSp.sp,
                                    lineHeight = (tokens.state.logFontScaleSp + 4.5f).sp,
                                    color = lineColor
                                )
                            }
                        }
                    }
                }
            }

            // Attached-File Chip Bar above input
            if (attachedFiles.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    attachedFiles.forEach { af ->
                        val chipColor = if (af.mismatchWarning != null) sem.warning else sem.okTeal
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = chipColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, chipColor.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val q = FastbootCommandParser.quoteIfNeeded(af.name)
                                    inputText = if (inputText.isBlank()) "boot $q" else "$inputText $q"
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)
                            ) {
                                if (af.mismatchWarning != null) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = "Header warning",
                                        tint = sem.warning,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = af.name,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = af.magicBadge,
                                            fontSize = 9.sp,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = chipColor
                                        )
                                    }
                                    Text(
                                        text = "${formatByteSize(af.sizeBytes)} • ${af.path.substringBeforeLast('/').substringAfterLast('/')}",
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveAttachedFile(af.name) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Detach ${af.name}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (showQuickAttachPrompt) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.blueContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenFileBrowser)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = null,
                            tint = sem.blue,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "No file attached yet — tap here or FILE to pick a .img",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Rounded Pill Composer + FILE button + circular Send/Stop button
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = sem.okContainer,
                        border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onOpenFileBrowser)
                            .testTag("terminal_file_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = "Attach file",
                                tint = sem.okTeal,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "FILE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = sem.okTeal
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            historyCursor = -1
                        },
                        placeholder = {
                            Text(
                                text = "boot 'file.img' or getvar all…",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitCurrent() }),
                        shape = RoundedCornerShape(24.dp),
                        colors = mtkTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_command_input")
                    )

                    IconButton(
                        onClick = { if (isRunning) onCancelRunning() else submitCurrent() },
                        enabled = isRunning || inputText.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isRunning -> sem.warningContainer
                                    inputText.isNotBlank() -> sem.blue
                                    else -> sem.slateButton.copy(alpha = 0.55f)
                                }
                            )
                            .testTag(if (isRunning) "terminal_stop_button" else "terminal_send_button")
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                            contentDescription = if (isRunning) "Stop command" else "Send command",
                            tint = when {
                                isRunning -> sem.warning
                                inputText.isNotBlank() -> contrastForeground(sem.blue)
                                else -> sem.mutedText
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                // Tactile Keycap Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeycapChip(
                        label = "↑ PREV",
                        enabled = history.isNotEmpty(),
                        accent = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_prev_button")
                    ) {
                        val next = if (historyCursor < 0) history.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                        historyCursor = next
                        inputText = history[next]
                    }
                    KeycapChip(
                        label = "↓ NEXT",
                        enabled = historyCursor >= 0,
                        accent = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_next_button")
                    ) {
                        val next = historyCursor + 1
                        if (next > history.lastIndex) {
                            historyCursor = -1
                            inputText = ""
                        } else {
                            historyCursor = next
                            inputText = history[next]
                        }
                    }
                    KeycapChip(
                        label = "TAB",
                        enabled = true,
                        accent = sem.blue,
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("terminal_tab_button")
                    ) {
                        val prefix = inputText.trim().lowercase()
                        val vocab = FastbootCommandParser.COMPLETION_VOCABULARY
                        val match = if (prefix.isEmpty()) {
                            vocab.first()
                        } else {
                            vocab.firstOrNull { it.lowercase().startsWith(prefix) && it.lowercase() != prefix }
                                ?: vocab.firstOrNull { it.lowercase().contains(prefix) }
                        }
                        if (match != null) inputText = match
                    }
                    KeycapChip(
                        label = "CLEAR",
                        enabled = lines.size > 1,
                        accent = sem.warning,
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("terminal_clear_button"),
                        onClick = onClearTerminal
                    )
                    KeycapChip(
                        label = "COPY",
                        enabled = lines.isNotEmpty(),
                        accent = sem.okTeal,
                        modifier = Modifier
                            .weight(0.95f)
                            .testTag("terminal_copy_button")
                    ) {
                        val text = lines.joinToString("\n") { it.text }
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("MtkRescue Terminal", text)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCmdChip(
    label: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("quick_cmd_${label.replace(' ', '_')}"),
        shape = RoundedCornerShape(18.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) 0.42f else 0.18f))
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else sem.mutedText,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun KeycapChip(
    label: String,
    enabled: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier
            .height(36.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = sem.slateButton.copy(alpha = if (enabled) 0.85f else 0.35f),
        border = BorderStroke(1.dp, if (enabled) sem.cardBorder else sem.cardBorder.copy(alpha = 0.4f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) accent else sem.mutedText,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TerminalDeviceRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
