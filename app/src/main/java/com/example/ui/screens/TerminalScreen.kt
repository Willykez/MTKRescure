package com.example.ui.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import android.content.ClipData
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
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
import com.example.core.model.OperationState
import com.example.core.model.TerminalLine
import com.example.core.model.TerminalLineKind
import com.example.core.model.formatByteSize
import com.example.core.terminal.ConsoleCommands
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.liquidGlassSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LOCKED_CARD_CORNER_DP
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import kotlinx.coroutines.launch

private val READ_INFO_CHIPS: List<String> get() = ConsoleCommands.READ_INFO_CHIPS
private val ACTION_CHIPS: List<String> get() = ConsoleCommands.ACTION_CHIPS

/**
 * Pure console terminal view hosted inside [ConsoleScreen].
 * Redundant DEVICE sub-tab & status pill removed (Device tab + top bar pill are the single source of truth).
 */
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
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val isRunning = operationState is OperationState.Running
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
        if (lines.isNotEmpty()) {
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

    val isAdbMode = snapshot.mode.isAdbFamily
    val showQuickAttachPrompt = remember(inputText, attachedFiles.size) {
        val lower = inputText.trimStart().lowercase()
        (lower.startsWith("boot") || lower.startsWith("flash")) && attachedFiles.isEmpty()
    }
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val bottomClearance = if (keyboardOpen) 0.dp else maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(
                start = tokens.horizontalGutterDp,
                end = tokens.horizontalGutterDp,
                top = 4.dp,
                bottom = 6.dp + bottomClearance
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!adbAwaitingAuthMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = sem.warningContainer,
                border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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

        // Horizontally scrollable quick command chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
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
                        if (cmd.endsWith(" ")) inputText = cmd else onExecuteCommand(cmd)
                    }
                )
            }
        }

        // High-contrast protected glass console surface (>= 4.5:1)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .liquidGlassSurface(
                    shape = RoundedCornerShape(LOCKED_CARD_CORNER_DP),
                    containerColor = sem.consoleBg,
                    denseData = true
                )
                .padding(12.dp)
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
                        text = if (isAdbMode) "ADB SHELL" else "FASTBOOT SHELL",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = sem.blue
                    )
                }
                Text(
                    text = cwd.substringAfterLast('/').ifBlank { "/" },
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = sem.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider(thickness = 1.dp, color = sem.cardBorder.copy(alpha = 0.55f))
            Spacer(modifier = Modifier.height(6.dp))

            if (lines.size <= 1) {
                Text(
                    text = "getvar all · boot 'boot.img' · flash vendor_boot 'file.img'\ninspect / hash <file> · ls / cd / pwd",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 18.sp,
                    color = sem.textSecondary,
                    modifier = Modifier.padding(4.dp)
                )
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
                                TerminalLineKind.COMMAND -> sem.textPrimary
                                TerminalLineKind.OKAY -> sem.okTeal
                                TerminalLineKind.FAIL -> sem.danger
                                TerminalLineKind.INFO -> sem.brom
                                TerminalLineKind.WARN -> sem.warning
                                TerminalLineKind.TX -> sem.blue
                                TerminalLineKind.CANCEL -> sem.warning
                                TerminalLineKind.LOCAL -> sem.textSecondary
                            }
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = tokens.state.logFontScaleSp.sp,
                                    lineHeight = (tokens.state.logFontScaleSp + 4.5f).sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = lineColor
                            )
                        }
                    }
                }
            }
        }

        // Attached-file chips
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
                                Icon(Icons.Rounded.WarningAmber, contentDescription = "Header warning", tint = sem.warning, modifier = Modifier.size(14.dp))
                            }
                            Column {
                                Text(
                                    text = "${af.name} · ${af.magicBadge}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatByteSize(af.sizeBytes),
                                    fontSize = 9.sp,
                                    color = sem.textSecondary,
                                    maxLines = 1
                                )
                            }
                            IconButton(onClick = { onRemoveAttachedFile(af.name) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Detach ${af.name}",
                                    tint = sem.textSecondary,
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
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenFileBrowser)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    Text("Tap to attach .img", fontSize = 11.sp, color = sem.textPrimary)
                }
            }
        }

        // Composer + FILE pill + Send/Stop
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = sem.okContainer,
                border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.55f)),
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
                    Icon(Icons.Rounded.AttachFile, contentDescription = "Attach file", tint = sem.okTeal, modifier = Modifier.size(16.dp))
                    Text("FILE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = sem.okTeal)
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
                        text = "Enter command…",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 3,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    color = sem.textPrimary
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
                            inputText.isNotBlank() -> MaterialTheme.colorScheme.primary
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
                        inputText.isNotBlank() -> contrastForeground(MaterialTheme.colorScheme.primary)
                        else -> sem.mutedText
                    },
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Keycap strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeycapChip(
                label = "↑ PREV",
                enabled = history.isNotEmpty(),
                accent = sem.textPrimary,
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
                accent = sem.textPrimary,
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
                accent = MaterialTheme.colorScheme.primary,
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
            color = if (enabled) sem.textPrimary else sem.mutedText,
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
            .minimumInteractiveComponentSize()
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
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
