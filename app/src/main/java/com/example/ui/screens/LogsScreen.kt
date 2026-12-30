package com.example.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SmallFloatingActionButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.AttemptSummary
import com.example.core.model.LogEntry
import com.example.core.model.LogLevel
import com.example.ui.components.FinalAttemptBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.core.diagnostics.CrashReportInfo
import com.example.ui.components.CrashReportBanner
import com.example.ui.components.LazyListFastScroll
import com.example.ui.components.LocalBottomBarClearance
import com.example.ui.components.liquidGlassSurface
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LogsScreen(
    entries: List<LogEntry>,
    attemptEntries: List<LogEntry>,
    attemptSummary: AttemptSummary?,
    attemptHistory: List<AttemptSummary>,
    frozenTransferNote: String?,
    autoScrollEnabled: Boolean,
    exportTextProvider: () -> String,
    exportAttemptReportProvider: (Long?) -> String,
    unreadCrashReport: CrashReportInfo? = null,
    onDismissCrashReport: () -> Unit = {},
    onExportLogs: () -> Unit,
    onClearLogs: () -> Unit,
    showInlineToolbar: Boolean = true,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    var selectedFilter by remember { mutableStateOf<LogLevel?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var wrapLines by rememberSaveable { mutableStateOf(true) }
    var fontSizeSp by rememberSaveable { mutableFloatStateOf(tokens.state.logFontScaleSp) }
    LaunchedEffect(tokens.state.logFontScaleSp) {
        fontSizeSp = tokens.state.logFontScaleSp
    }
    // null = All Session, >0 = specific attemptId
    var selectedAttemptId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAttemptMenu by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice != null) {
            delay(1800)
            copiedNotice = null
        }
    }

    val displayedSummary = remember(selectedAttemptId, attemptHistory, attemptSummary) {
        when (val id = selectedAttemptId) {
            null -> attemptSummary
            else -> attemptHistory.firstOrNull { it.attemptId == id } ?: attemptSummary
        }
    }

    val baseEntries = remember(selectedAttemptId, entries, attemptEntries) {
        val id = selectedAttemptId
        when {
            id == null -> entries
            attemptEntries.firstOrNull()?.attemptId == id -> attemptEntries
            else -> entries.filter { it.attemptId == id }
        }
    }

    val countsByLevel = remember(baseEntries) {
        val map = mutableMapOf<LogLevel, Int>()
        baseEntries.forEach { e -> map[e.level] = (map[e.level] ?: 0) + 1 }
        map
    }

    val filtered = remember(baseEntries, selectedFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        baseEntries.filter { entry ->
            val levelOk = selectedFilter == null || entry.level == selectedFilter
            val queryOk = q.isEmpty() ||
                entry.message.lowercase().contains(q) ||
                entry.source.lowercase().contains(q) ||
                entry.code.lowercase().contains(q)
            levelOk && queryOk
        }
    }

    val listState = rememberLazyListState()
    val isScrolledUp by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible < total - 2
        }
    }

    LaunchedEffect(filtered.size, autoScrollEnabled) {
        if (autoScrollEnabled && filtered.isNotEmpty() && !isScrolledUp) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    val attemptDropdownLabel = when (val id = selectedAttemptId) {
        null -> "All Session (${entries.size})"
        else -> {
            val latest = attemptHistory.firstOrNull()?.attemptId
            if (id == latest) "Attempt #$id (Latest)" else "Attempt #$id"
        }
    }

    val bottomClearance = maxOf(tokens.extraBottomPadding, LocalBottomBarClearance.current)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(
                start = tokens.horizontalGutterDp,
                end = tokens.horizontalGutterDp,
                top = 6.dp,
                bottom = 6.dp + bottomClearance
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {

        if (unreadCrashReport != null) {
            CrashReportBanner(
                report = unreadCrashReport,
                onDismiss = onDismissCrashReport
            )
        }

        // Row 1: Attempt History Switcher + Wrap toggle + A- / A+ Font Stepper
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.bottomBarBg,
                    border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showAttemptMenu = true }
                        .testTag("attempt_history_switcher")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Select attempt history",
                            tint = sem.blue,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = attemptDropdownLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                DropdownMenu(
                    expanded = showAttemptMenu,
                    onDismissRequest = { showAttemptMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("All Session (${entries.size} events)") },
                        onClick = {
                            selectedAttemptId = null
                            showAttemptMenu = false
                        }
                    )
                    attemptHistory.forEachIndexed { idx, item ->
                        val suffix = if (idx == 0) " (Latest)" else ""
                        DropdownMenuItem(
                            text = {
                                Text("Attempt #${item.attemptId}$suffix — ${item.status.label}")
                            },
                            onClick = {
                                selectedAttemptId = item.attemptId
                                showAttemptMenu = false
                            }
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (wrapLines) sem.blueContainer else sem.bottomBarBg,
                border = BorderStroke(1.dp, if (wrapLines) sem.blue else sem.cardBorder),
                modifier = Modifier
                    .height(40.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { wrapLines = !wrapLines }
                    .testTag("logs_wrap_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.WrapText,
                        contentDescription = "Toggle line wrapping",
                        tint = if (wrapLines) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = sem.bottomBarBg,
                border = BorderStroke(1.dp, sem.cardBorder),
                modifier = Modifier.height(40.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { fontSizeSp = (fontSizeSp - 1f).coerceAtLeast(9f) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("logs_font_dec"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("A-", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { fontSizeSp = (fontSizeSp + 1f).coerceAtMost(15f) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("logs_font_inc"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("A+", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        // Row 2: Compact Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search code, source, or message…", fontSize = 12.sp, maxLines = 1) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            colors = mtkTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("logs_search_input")
        )

        // Row 3: Scrollable filter chips with live counts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogFilterPill(
                label = "ALL (${baseEntries.size})",
                selected = selectedFilter == null,
                accent = sem.blue,
                onClick = { selectedFilter = null }
            )
            LogFilterPill(
                label = "TX (${countsByLevel[LogLevel.TX] ?: 0})",
                selected = selectedFilter == LogLevel.TX,
                accent = sem.blue,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.TX) null else LogLevel.TX }
            )
            LogFilterPill(
                label = "RX (${countsByLevel[LogLevel.RX] ?: 0})",
                selected = selectedFilter == LogLevel.RX,
                accent = sem.okTeal,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.RX) null else LogLevel.RX }
            )
            LogFilterPill(
                label = "INFO (${countsByLevel[LogLevel.INFO] ?: 0})",
                selected = selectedFilter == LogLevel.INFO,
                accent = sem.textSecondary,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.INFO) null else LogLevel.INFO }
            )
            LogFilterPill(
                label = "WARN (${countsByLevel[LogLevel.WARN] ?: 0})",
                selected = selectedFilter == LogLevel.WARN,
                accent = sem.warning,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.WARN) null else LogLevel.WARN }
            )
            LogFilterPill(
                label = "ERR (${countsByLevel[LogLevel.ERR] ?: 0})",
                selected = selectedFilter == LogLevel.ERR,
                accent = sem.danger,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.ERR) null else LogLevel.ERR }
            )
            LogFilterPill(
                label = "CANCEL (${countsByLevel[LogLevel.CANCEL] ?: 0})",
                selected = selectedFilter == LogLevel.CANCEL,
                accent = sem.warning,
                onClick = { selectedFilter = if (selectedFilter == LogLevel.CANCEL) null else LogLevel.CANCEL }
            )
        }

        // Console with Floating Jump-to-Bottom button (high-contrast dense data glass)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .liquidGlassSurface(
                    shape = RoundedCornerShape(com.example.ui.theme.LOCKED_CARD_CORNER_DP),
                    containerColor = sem.consoleBg,
                    denseData = true
                )
        ) {
            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (baseEntries.isEmpty()) "No events recorded yet." else "No matching log entries.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyListFastScroll(
                    listState = listState,
                    itemCount = filtered.size,
                    bottomInset = if (isScrolledUp) 62.dp else 8.dp,
                    bubbleText = { idx ->
                        filtered.getOrNull(idx)?.timeText?.substringBefore('.') ?: ""
                    }
                ) {
                    SelectionContainer {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 10.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.sequence }) { entry ->
                                val accent = when (entry.level) {
                                    LogLevel.TX -> sem.blue
                                    LogLevel.RX -> sem.okTeal
                                    LogLevel.INFO -> sem.mutedText
                                    LogLevel.WARN -> sem.warning
                                    LogLevel.ERR -> sem.danger
                                    LogLevel.CANCEL -> sem.warning
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(
                                            when (entry.level) {
                                                LogLevel.ERR -> sem.dangerContainer.copy(alpha = 0.28f)
                                                LogLevel.CANCEL, LogLevel.WARN -> sem.warningContainer.copy(alpha = 0.16f)
                                                else -> Color.Transparent
                                            }
                                        )
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(16.dp)
                                            .background(accent, RoundedCornerShape(2.dp))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    val content = "${entry.timeText}  ${entry.code}  ${entry.source}  ${entry.message}"
                                    val textModifier = if (wrapLines) {
                                        Modifier.weight(1f)
                                    } else {
                                        Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState())
                                    }
                                    Text(
                                        text = content,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = fontSizeSp.sp,
                                            lineHeight = (fontSizeSp + 4.5f).sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (entry.level == LogLevel.INFO) sem.textPrimary else accent,
                                        maxLines = if (wrapLines) Int.MAX_VALUE else 1,
                                        softWrap = wrapLines,
                                        modifier = textModifier
                                    )
                                }
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isScrolledUp,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        if (filtered.isNotEmpty()) {
                            scope.launch { listState.animateScrollToItem(filtered.lastIndex) }
                        }
                    },
                    shape = CircleShape,
                    containerColor = sem.blue,
                    contentColor = contrastForeground(sem.blue),
                    modifier = Modifier.testTag("logs_jump_bottom_fab")
                ) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Jump to bottom")
                }
            }
        }

        // SINGLE Pinned Final Attempt Status Card
        FinalAttemptBanner(
            summary = displayedSummary,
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

        // Action Bar: Copy Report, Export .txt, Share, Clear (omitted when hosted inside ConsoleScreen)
        if (showInlineToolbar) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val report = exportAttemptReportProvider(selectedAttemptId) + "\n\n" + exportTextProvider()
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("MtkRescue Report", report)))
                    }
                    copiedNotice = "Copied report to clipboard"
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1.15f)
                    .height(48.dp)
                    .testTag("copy_logs_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Copy", maxLines = 1, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = onExportLogs,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1.15f)
                    .height(48.dp)
                    .testTag("export_logs_button")
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Export", maxLines = 1, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = {
                    val report = exportAttemptReportProvider(selectedAttemptId)
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "MtkRescue Diagnostic Report")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share Attempt Report"))
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, sem.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("share_logs_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Share", maxLines = 1, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = onClearLogs,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = sem.danger
                ),
                modifier = Modifier
                    .weight(0.95f)
                    .height(48.dp)
                    .testTag("clear_logs_bottom_button")
            ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Clear", maxLines = 1, fontSize = 11.sp)
            }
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
    val sem = LocalTelemetryColors.current
    val bg = if (selected) accent.copy(alpha = 0.22f) else sem.bottomBarBg
    val border = if (selected) accent else sem.cardBorder
    val fg = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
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
