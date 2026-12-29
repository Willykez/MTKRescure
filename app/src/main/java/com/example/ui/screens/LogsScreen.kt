package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.AttemptSummary
import com.example.core.model.LogEntry
import com.example.core.model.LogLevel
import com.example.ui.components.FinalAttemptBanner
import com.example.ui.components.OfflineTestBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.delay

@Composable
fun LogsScreen(
    entries: List<LogEntry>,
    attemptEntries: List<LogEntry>,
    attemptSummary: AttemptSummary?,
    frozenTransferNote: String?,
    testModeEnabled: Boolean,
    autoScrollEnabled: Boolean,
    exportTextProvider: () -> String,
    exportAttemptReportProvider: () -> String,
    onExportLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val clipboard = LocalClipboardManager.current
    var selectedFilter by remember { mutableStateOf<LogLevel?>(null) }
    var showRecentOnly by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice != null) {
            delay(1800)
            copiedNotice = null
        }
    }

    val baseEntries = if (showRecentOnly) attemptEntries else entries
    val filtered = remember(baseEntries, selectedFilter) {
        if (selectedFilter == null) baseEntries else baseEntries.filter { it.level == selectedFilter }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(filtered.size, autoScrollEnabled) {
        if (autoScrollEnabled && filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (testModeEnabled) {
            OfflineTestBanner()
        }

        // Scrollable horizontal filter pill row: ALL (<count>), TX, RX, INFO, ERR, CANCEL
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogFilterPill(
                label = "ALL (${baseEntries.size})",
                selected = selectedFilter == null,
                accent = sem.blue,
                onClick = { selectedFilter = null }
            )
            LogFilterPill(
                label = "TX",
                selected = selectedFilter == LogLevel.TX,
                accent = sem.okTeal,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.TX) null else LogLevel.TX }
            )
            LogFilterPill(
                label = "RX",
                selected = selectedFilter == LogLevel.RX,
                accent = sem.ok,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.RX) null else LogLevel.RX }
            )
            LogFilterPill(
                label = "INFO",
                selected = selectedFilter == LogLevel.INFO,
                accent = Color(0xFF94A3B8),
                onClick = { selectedFilter = if (selectedFilter == LogLevel.INFO) null else LogLevel.INFO }
            )
            LogFilterPill(
                label = "ERR",
                selected = selectedFilter == LogLevel.ERR,
                accent = sem.danger,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.ERR) null else LogLevel.ERR }
            )
            LogFilterPill(
                label = "CANCEL",
                selected = selectedFilter == LogLevel.CANCEL,
                accent = sem.warning,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.CANCEL) null else LogLevel.CANCEL }
            )
            LogFilterPill(
                label = "ATTEMPT (${attemptEntries.size})",
                selected = showRecentOnly,
                accent = sem.indigo,
                onClick = { showRecentOnly = !showRecentOnly },
                modifier = Modifier.testTag("filter_this_attempt_chip")
            )
        }

        // Monospace Log Console Card (dark terminal #0B111C, 1dp border, selectable text)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = sem.consoleBg,
            border = BorderStroke(1.dp, sem.cardBorder)
        ) {
            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (showRecentOnly) "No events in the current attempt yet."
                        else "No matching @LOG entries.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filtered, key = { it.sequence }) { entry ->
                            val tagColor = when (entry.level) {
                                LogLevel.TX -> sem.blue
                                LogLevel.RX -> sem.brom
                                LogLevel.INFO -> MaterialTheme.colorScheme.onSurface
                                LogLevel.WARN -> sem.warning
                                LogLevel.ERR -> sem.danger
                                LogLevel.CANCEL -> sem.warning
                            }
                            val line = buildAnnotatedString {
                                withStyle(SpanStyle(color = Color(0xFF94A3B8))) {
                                    append("${entry.timeText}  ")
                                }
                                withStyle(SpanStyle(color = sem.okTeal, fontWeight = FontWeight.SemiBold)) {
                                    append("@LOG  ")
                                }
                                withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold)) {
                                    append(
                                        when (entry.level) {
                                            LogLevel.CANCEL -> "[CANCEL] "
                                            LogLevel.ERR -> "[ERR] "
                                            else -> "${entry.code} "
                                        }
                                    )
                                }
                                withStyle(SpanStyle(color = Color(0xFFE2E8F0))) {
                                    append("${entry.source}  ${entry.message}")
                                }
                            }
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        when (entry.level) {
                                            LogLevel.ERR -> sem.dangerContainer.copy(alpha = 0.35f)
                                            LogLevel.CANCEL -> sem.warningContainer.copy(alpha = 0.25f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // SINGLE Final Attempt Status Card pinned below console (never shows two conflicting cards!)
        FinalAttemptBanner(
            summary = attemptSummary,
            frozenTransferNote = frozenTransferNote
        )

        copiedNotice?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = sem.okTeal,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }

        // Bottom row: two equal-width secondary buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val report = exportAttemptReportProvider() + "\n\n" + exportTextProvider()
                    clipboard.setText(AnnotatedString(report))
                    copiedNotice = "Copied final status & logs to clipboard"
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("copy_logs_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copy All Logs", maxLines = 1, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onExportLogs,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("export_logs_button")
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export Log (.txt)", maxLines = 1, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun LogFilterPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) accent.copy(alpha = 0.24f) else Color(0xFF141E2E)
    val border = if (selected) accent else Color(0xFF243247)
    val fg = if (selected) accent else Color(0xFF94A3B8)

    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}
