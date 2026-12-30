package com.example.ui.components

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.formatByteSize
import com.example.core.storage.TextPreviewReader
import com.example.core.storage.TextPreviewResult
import com.example.core.storage.TextPreviewSource
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.mtkTextFieldColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Reusable bottom sheet for previewing text files, crash reports, scatter files,
 * and streaming ZIP entries without loading whole large files into memory.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextPreviewSheet(
    title: String,
    source: TextPreviewSource?,
    onDismiss: () -> Unit
) {
    if (source == null) return
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    var loading by remember(source) { mutableStateOf(true) }
    var loadingMore by remember(source) { mutableStateOf(false) }
    var accumulatedText by remember(source) { mutableStateOf("") }
    var bytesLoaded by remember(source) { mutableStateOf(0L) }
    var totalBytes by remember(source) { mutableStateOf(-1L) }
    var isTruncated by remember(source) { mutableStateOf(false) }
    var binaryReason by remember(source) { mutableStateOf<String?>(null) }
    var errorMessage by remember(source) { mutableStateOf<String?>(null) }

    var showLineNumbers by remember { mutableStateOf(true) }
    var wrapLines by remember { mutableStateOf(true) }
    var searchQuery by remember(source) { mutableStateOf("") }
    var currentMatchPos by remember(source) { mutableIntStateOf(0) }
    var copiedBanner by remember { mutableStateOf(false) }

    LaunchedEffect(copiedBanner) {
        if (copiedBanner) {
            delay(1600)
            copiedBanner = false
        }
    }

    LaunchedEffect(source) {
        loading = true
        binaryReason = null
        errorMessage = null
        accumulatedText = ""
        bytesLoaded = 0L
        totalBytes = -1L
        isTruncated = false

        val result = when (source) {
            is TextPreviewSource.InMemoryText -> {
                val rawBytes = source.text.toByteArray()
                TextPreviewResult.TextChunk(
                    displayName = source.displayName,
                    text = source.text,
                    bytesLoaded = rawBytes.size.toLong(),
                    totalBytes = rawBytes.size.toLong(),
                    isTruncated = false
                )
            }
            is TextPreviewSource.LocalFile -> TextPreviewReader.readFile(source.file, displayName = source.displayName)
            is TextPreviewSource.ContentUri -> TextPreviewReader.readUri(
                resolver = context.contentResolver,
                uri = source.uri,
                displayName = source.displayName,
                knownSizeBytes = source.knownSizeBytes
            )
        }
        when (result) {
            is TextPreviewResult.TextChunk -> {
                accumulatedText = result.text
                bytesLoaded = result.bytesLoaded
                totalBytes = result.totalBytes
                isTruncated = result.isTruncated
            }
            is TextPreviewResult.Binary -> {
                totalBytes = result.totalBytes
                binaryReason = result.reason
            }
            is TextPreviewResult.Error -> {
                errorMessage = result.message
            }
        }
        loading = false
    }

    val lines = remember(accumulatedText) {
        if (accumulatedText.isEmpty()) emptyList() else accumulatedText.split('\n')
    }
    val matchingLineIndices = remember(lines, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else lines.mapIndexedNotNull { idx, line ->
            if (line.contains(q, ignoreCase = true)) idx else null
        }
    }

    LaunchedEffect(matchingLineIndices) {
        if (matchingLineIndices.isNotEmpty()) {
            currentMatchPos = 0
            listState.scrollToItem(matchingLineIndices.first())
        }
    }

    fun loadNextChunk() {
        if (loadingMore || !isTruncated) return
        scope.launch {
            loadingMore = true
            val next = when (source) {
                is TextPreviewSource.LocalFile -> TextPreviewReader.readNextFileChunk(
                    file = source.file,
                    offsetBytes = bytesLoaded,
                    displayName = source.displayName
                )
                is TextPreviewSource.ContentUri -> TextPreviewReader.readUri(
                    resolver = context.contentResolver,
                    uri = source.uri,
                    displayName = source.displayName,
                    knownSizeBytes = totalBytes,
                    offsetBytes = bytesLoaded
                )
                is TextPreviewSource.InMemoryText -> null
            }
            if (next is TextPreviewResult.TextChunk) {
                accumulatedText += next.text
                bytesLoaded = next.bytesLoaded
                totalBytes = next.totalBytes
                isTruncated = next.isTruncated
            } else if (next is TextPreviewResult.Error) {
                errorMessage = next.message
            }
            loadingMore = false
        }
    }

    val fontSizeSp = tokens.state.logFontScaleSp.coerceIn(10f, 16f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sem.surfaceElevated,
        contentColor = sem.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = when {
                        binaryReason != null && totalBytes >= 0L -> "${formatByteSize(totalBytes)} • Binary"
                        totalBytes >= 0L -> "Loaded ${formatByteSize(bytesLoaded)} / ${formatByteSize(totalBytes)}" +
                            if (isTruncated) " (truncated)" else ""
                        bytesLoaded > 0L -> "Loaded ${formatByteSize(bytesLoaded)}"
                        else -> source.displayName
                    }
                    Text(
                        text = meta,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = sem.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("text_preview_close")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = sem.textSecondary)
                }
            }

            // Toolbar: Search + Prev/Next + Line # + Wrap + Copy + Share
            if (!loading && binaryReason == null && errorMessage == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search text…", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                Text(
                                    text = if (matchingLineIndices.isEmpty()) "0"
                                    else "${currentMatchPos + 1}/${matchingLineIndices.size}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = if (matchingLineIndices.isEmpty()) sem.warning else sem.blue,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        colors = mtkTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("text_preview_search_input")
                    )
                    if (matchingLineIndices.isNotEmpty()) {
                        IconButton(onClick = {
                            val nextPos = if (currentMatchPos <= 0) matchingLineIndices.lastIndex else currentMatchPos - 1
                            currentMatchPos = nextPos
                            scope.launch { listState.scrollToItem(matchingLineIndices[nextPos]) }
                        }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match", tint = sem.textPrimary)
                        }
                        IconButton(onClick = {
                            val nextPos = (currentMatchPos + 1) % matchingLineIndices.size
                            currentMatchPos = nextPos
                            scope.launch { listState.scrollToItem(matchingLineIndices[nextPos]) }
                        }) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match", tint = sem.textPrimary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { showLineNumbers = !showLineNumbers }) {
                        Icon(
                            Icons.Rounded.FormatListNumbered,
                            contentDescription = "Toggle line numbers",
                            tint = if (showLineNumbers) sem.blue else sem.textSecondary
                        )
                    }
                    IconButton(onClick = { wrapLines = !wrapLines }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.WrapText,
                            contentDescription = "Toggle wrap",
                            tint = if (wrapLines) sem.blue else sem.textSecondary
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(
                                    ClipEntry(ClipData.newPlainText(title, accumulatedText))
                                )
                                copiedBanner = true
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (copiedBanner) "Copied" else "Copy", fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, title)
                                    putExtra(Intent.EXTRA_TEXT, accumulatedText)
                                }
                                context.startActivity(Intent.createChooser(send, "Share $title"))
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share", fontSize = 12.sp)
                    }
                }
            }

            HorizontalDivider(color = sem.cardBorder)

            // Body
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(sem.consoleBg, RoundedCornerShape(12.dp))
            ) {
                when {
                    loading -> {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = sem.blue)
                            Text("Streaming preview…", color = sem.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    binaryReason != null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.warning, modifier = Modifier.size(32.dp))
                            Text(
                                text = binaryReason.orEmpty(),
                                color = sem.textPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Preview stops early when NUL bytes or binary headers are detected so the UI stays responsive.",
                                color = sem.textSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    errorMessage != null -> {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = sem.danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.Center).padding(16.dp)
                        )
                    }
                    else -> {
                        val activeLineIdx = matchingLineIndices.getOrNull(currentMatchPos)
                        val matchSet = remember(matchingLineIndices) { matchingLineIndices.toSet() }
                        val horizontalScroll = rememberScrollState()
                        val contentModifier = if (wrapLines) Modifier.fillMaxWidth()
                        else Modifier.horizontalScroll(horizontalScroll)

                        LazyListFastScroll(
                            listState = listState,
                            itemCount = lines.size,
                            bottomInset = 8.dp,
                            bubbleText = { idx -> "L${idx + 1}" }
                        ) {
                            SelectionContainer {
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    itemsIndexed(lines) { idx, line ->
                                        val isActiveMatch = idx == activeLineIdx
                                        val isMatch = idx in matchSet
                                        val rowBg = when {
                                            isActiveMatch -> sem.warningContainer
                                            isMatch -> sem.blueContainer.copy(alpha = 0.65f)
                                            else -> Color.Transparent
                                        }
                                        Row(
                                            modifier = contentModifier
                                                .background(rowBg)
                                                .padding(vertical = 1.dp)
                                        ) {
                                            if (showLineNumbers) {
                                                Text(
                                                    text = "${idx + 1}".padStart(4, ' '),
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = fontSizeSp.sp,
                                                    lineHeight = (fontSizeSp + 4f).sp,
                                                    color = sem.textMuted,
                                                    modifier = Modifier.padding(end = 8.dp)
                                                )
                                            }
                                            Text(
                                                text = line,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = fontSizeSp.sp,
                                                lineHeight = (fontSizeSp + 4f).sp,
                                                color = sem.textPrimary,
                                                softWrap = wrapLines,
                                                maxLines = if (wrapLines) Int.MAX_VALUE else 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Optional truncation chunk loader
            if (!loading && isTruncated && binaryReason == null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.warningContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (totalBytes >= 0L) {
                                "Showing ${formatByteSize(bytesLoaded)} of ${formatByteSize(totalBytes)}"
                            } else {
                                "Showing first ${formatByteSize(bytesLoaded)} (more data available)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = ::loadNextChunk,
                            enabled = !loadingMore,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            if (loadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Load Next Chunk", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
