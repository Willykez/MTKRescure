package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.model.OperationState
import com.example.core.model.TerminalLine
import com.example.core.model.TerminalLineKind
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors

private val QUICK_COMMANDS = listOf(
    "fastboot devices",
    "getvar all",
    "getvar current-slot",
    "getvar product",
    "getvar unlocked",
    "reboot-bootloader",
    "reboot-fastboot"
)

private val AUTOCOMPLETE_COMMANDS = QUICK_COMMANDS + listOf(
    "help",
    "clear",
    "set_active a",
    "set_active b",
    "reboot-recovery"
)

@Composable
fun TerminalScreen(
    snapshot: UsbDeviceSnapshot,
    lines: List<TerminalLine>,
    history: List<String>,
    operationState: OperationState,
    onExecuteCommand: (String) -> Unit,
    onInsertFileNote: () -> Unit,
    onCancelRunning: () -> Unit,
    onRescanUsb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val isRunning = operationState is OperationState.Running
    var subView by rememberSaveable { mutableIntStateOf(1) } // 0=Device, 1=Terminal
    var inputText by rememberSaveable { mutableStateOf("") }
    var historyCursor by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Clean [ Device ] [ Terminal ] toggle (no redundant Back to Menu bar)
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
                listOf("DEVICE", "TERMINAL").forEachIndexed { idx, label ->
                    val active = subView == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { subView = idx }
                            .testTag("terminal_subview_$idx"),
                        color = if (active) sem.okContainer else Color.Transparent,
                        border = if (active) BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.65f)) else null,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) sem.okTeal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (subView == 0) {
            // Device Transport Summary View
            TelemetryCard(
                title = "USB Host Fastboot Transport",
                borderColor = sem.cardBorder
            ) {
                val attached = snapshot.mode != DeviceMode.DISCONNECTED
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Usb,
                        contentDescription = null,
                        tint = if (attached) sem.okTeal else sem.mutedText,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (attached) "${snapshot.mode.label} device detected" else "No Fastboot or USB device detected",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (attached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                TerminalDeviceRow("Transport", snapshot.mode.label)
                TerminalDeviceRow(
                    "USB VID:PID",
                    if (attached) "%04X:%04X".format(snapshot.vendorId, snapshot.productId) else "—"
                )
                TerminalDeviceRow("Product", snapshot.productName?.takeIf { it.isNotBlank() } ?: "—")
                TerminalDeviceRow("Permission", if (snapshot.hasPermission) "GRANTED" else "PENDING")
            }

            OutlinedButton(
                onClick = onRescanUsb,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = sem.slateButton,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("terminal_refresh_usb_button")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("REFRESH USB", fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.weight(1f))
        } else {
            // Quick-command horizontal pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QUICK_COMMANDS.forEach { cmd ->
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(enabled = !isRunning) {
                                onExecuteCommand(cmd)
                            }
                            .testTag("quick_cmd_${cmd.replace(' ', '_')}"),
                        shape = RoundedCornerShape(20.dp),
                        color = sem.consoleBg,
                        border = BorderStroke(1.dp, sem.cardBorder)
                    ) {
                        Text(
                            text = cmd,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Monospace color-coded console
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(sem.consoleBg)
                    .border(1.dp, sem.cardBorder, RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = sem.okTeal,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "FASTBOOT PLATFORM TERMINAL",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = sem.okTeal
                    )
                }
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(lines, key = { it.id }) { line ->
                            val lineColor = when (line.kind) {
                                TerminalLineKind.BANNER -> sem.okTeal
                                TerminalLineKind.COMMAND -> MaterialTheme.colorScheme.onSurface
                                TerminalLineKind.OKAY -> sem.ok
                                TerminalLineKind.FAIL -> sem.danger
                                TerminalLineKind.INFO -> sem.brom
                                TerminalLineKind.TX -> sem.blue
                                TerminalLineKind.CANCEL -> sem.warning
                                TerminalLineKind.LOCAL -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = line.text,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = lineColor
                            )
                        }
                    }
                }
            }

            // Bottom Command Bar + History/Autocomplete Bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            historyCursor = -1
                        },
                        placeholder = {
                            Text(
                                text = "Type a command…",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitCurrent() }),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = sem.consoleBg,
                            unfocusedContainerColor = sem.consoleBg,
                            focusedBorderColor = sem.blue,
                            unfocusedBorderColor = sem.cardBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("terminal_command_input")
                    )
                    Surface(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onInsertFileNote)
                            .testTag("terminal_file_pill"),
                        shape = RoundedCornerShape(10.dp),
                        color = sem.okContainer,
                        border = BorderStroke(1.dp, sem.okTeal.copy(alpha = 0.6f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = "FILE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = sem.okTeal
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (isRunning) onCancelRunning() else submitCurrent() },
                        enabled = isRunning || inputText.isNotBlank(),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    isRunning -> sem.warningContainer
                                    inputText.isNotBlank() -> sem.blueContainer
                                    else -> sem.slateButton.copy(alpha = 0.45f)
                                }
                            )
                            .testTag(if (isRunning) "terminal_stop_button" else "terminal_send_button")
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                            contentDescription = if (isRunning) "Stop command" else "Send command",
                            tint = when {
                                isRunning -> sem.warning
                                inputText.isNotBlank() -> sem.blue
                                else -> sem.mutedText
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // History / Autocomplete strip: ↑ PREV / ↓ NEXT / TAB
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(
                        onClick = {
                            if (history.isNotEmpty()) {
                                val next = if (historyCursor < 0) history.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                                historyCursor = next
                                inputText = history[next]
                            }
                        },
                        enabled = history.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("terminal_prev_button")
                    ) {
                        Text("↑ PREV", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                    }
                    TextButton(
                        onClick = {
                            if (history.isNotEmpty() && historyCursor >= 0) {
                                val next = historyCursor + 1
                                if (next > history.lastIndex) {
                                    historyCursor = -1
                                    inputText = ""
                                } else {
                                    historyCursor = next
                                    inputText = history[next]
                                }
                            }
                        },
                        enabled = historyCursor >= 0,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("terminal_next_button")
                    ) {
                        Text("↓ NEXT", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                    }
                    TextButton(
                        onClick = {
                            val prefix = inputText.trim().lowercase()
                            val match = if (prefix.isEmpty()) {
                                AUTOCOMPLETE_COMMANDS.first()
                            } else {
                                AUTOCOMPLETE_COMMANDS.firstOrNull { it.lowercase().startsWith(prefix) && it.lowercase() != prefix }
                                    ?: AUTOCOMPLETE_COMMANDS.firstOrNull { it.lowercase().contains(prefix) }
                            }
                            if (match != null) inputText = match
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("terminal_tab_button")
                    ) {
                        Text("TAB", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = sem.okTeal)
                    }
                }
            }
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
        Text(value, style = MaterialTheme.typography.labelMedium, fontFamily = JetBrainsMonoFontFamily, color = MaterialTheme.colorScheme.onSurface)
    }
}
