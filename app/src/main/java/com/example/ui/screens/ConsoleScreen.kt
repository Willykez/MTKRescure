package com.example.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.diagnostics.CrashReportInfo
import com.example.core.model.AttachedTerminalFile
import com.example.core.model.AttemptSummary
import com.example.core.model.LogEntry
import com.example.core.model.OperationState
import com.example.core.model.TerminalLine
import com.example.core.usb.UsbDeviceSnapshot
import com.example.ui.components.LiquidSegmentedSwitch
import com.example.core.terminal.QuickSnippet
import com.example.core.terminal.QuickSnippets
import com.example.ui.theme.LOCKED_HORIZONTAL_GUTTER_DP
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.launch

/**
 * Unified Console destination merging Terminal and Logs behind a single optical segmented switch
 * with shared Copy / Export / Share / Clear toolbar actions (plus Rescan / Auto-scroll toggle).
 */
@Composable
fun ConsoleScreen(
    snapshot: UsbDeviceSnapshot,
    fastbootVars: Map<String, String>,
    terminalLines: List<TerminalLine>,
    terminalHistory: List<String>,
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
    adbAwaitingAuthMessage: String?,
    logEntries: List<LogEntry>,
    attemptEntries: List<LogEntry>,
    attemptSummary: AttemptSummary?,
    attemptHistory: List<AttemptSummary>,
    frozenTransferNote: String?,
    autoScrollEnabled: Boolean,
    onToggleAutoScroll: () -> Unit,
    exportTextProvider: () -> String,
    exportAttemptReportProvider: (Long?) -> String,
    unreadCrashReport: CrashReportInfo?,
    onDismissCrashReport: () -> Unit,
    onExportLogs: () -> Unit,
    onClearLogs: () -> Unit,
    quickSnippets: List<QuickSnippet> = QuickSnippets.defaultStarters(),
    onSaveSnippet: (QuickSnippet) -> Unit = {},
    onDeleteSnippet: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Terminal, 1 = Logs

    Column(modifier = modifier.fillMaxSize()) {
        // Unified top switch + shared compact toolbar icons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = LOCKED_HORIZONTAL_GUTTER_DP,
                    end = 8.dp,
                    top = 6.dp,
                    bottom = 4.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LiquidSegmentedSwitch(
                labels = listOf("Terminal", "Logs"),
                selectedIndex = activeTab,
                onSelectIndex = { activeTab = it },
                testTagPrefix = "console_tab",
                solidActivePill = true,
                modifier = Modifier.weight(1f)
            )

            if (activeTab == 0) {
                IconButton(
                    onClick = onRescanUsb,
                    modifier = Modifier.testTag("terminal_header_rescan")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Rescan USB",
                        tint = sem.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onToggleAutoScroll,
                    modifier = Modifier.testTag("logs_autoscroll_toggle")
                ) {
                    Icon(
                        imageVector = if (autoScrollEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (autoScrollEnabled) "Pause auto-scroll" else "Resume auto-scroll",
                        tint = if (autoScrollEnabled) MaterialTheme.colorScheme.primary else sem.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            IconButton(
                onClick = {
                    val text = if (activeTab == 0) {
                        terminalLines.joinToString("\n") { it.text }
                    } else {
                        exportAttemptReportProvider(null) + "\n\n" + exportTextProvider()
                    }
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("MtkRescue Console", text)))
                    }
                },
                modifier = Modifier.testTag("console_copy_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy",
                    tint = sem.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }

            if (activeTab == 1) {
                IconButton(
                    onClick = onExportLogs,
                    modifier = Modifier.testTag("export_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = "Export logs",
                        tint = sem.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        val report = exportAttemptReportProvider(null)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "MtkRescue Report")
                            putExtra(Intent.EXTRA_TEXT, report)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Report"))
                    },
                    modifier = Modifier.testTag("share_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share report",
                        tint = sem.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            IconButton(
                onClick = { if (activeTab == 0) onClearTerminal() else onClearLogs() },
                modifier = Modifier.testTag("console_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = "Clear",
                    tint = sem.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (activeTab == 0) {
            TerminalScreen(
                snapshot = snapshot,
                fastbootVars = fastbootVars,
                lines = terminalLines,
                history = terminalHistory,
                attachedFiles = attachedFiles,
                cwd = cwd,
                operationState = operationState,
                insertedToken = insertedToken,
                onConsumeInsertedToken = onConsumeInsertedToken,
                onExecuteCommand = onExecuteCommand,
                onClearTerminal = onClearTerminal,
                onOpenFileBrowser = onOpenFileBrowser,
                onRemoveAttachedFile = onRemoveAttachedFile,
                onCancelRunning = onCancelRunning,
                onRescanUsb = onRescanUsb,
                onRebootCommand = onRebootCommand,
                adbAwaitingAuthMessage = adbAwaitingAuthMessage,
                quickSnippets = quickSnippets,
                onSaveSnippet = onSaveSnippet,
                onDeleteSnippet = onDeleteSnippet,
                modifier = Modifier.weight(1f)
            )
        } else {
            LogsScreen(
                entries = logEntries,
                attemptEntries = attemptEntries,
                attemptSummary = attemptSummary,
                attemptHistory = attemptHistory,
                frozenTransferNote = frozenTransferNote,
                autoScrollEnabled = autoScrollEnabled,
                exportTextProvider = exportTextProvider,
                exportAttemptReportProvider = exportAttemptReportProvider,
                unreadCrashReport = unreadCrashReport,
                onDismissCrashReport = onDismissCrashReport,
                onExportLogs = onExportLogs,
                onClearLogs = onClearLogs,
                showInlineToolbar = false,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
