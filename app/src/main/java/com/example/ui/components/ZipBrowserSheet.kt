package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.CancellationToken
import com.example.core.model.formatByteSize
import com.example.core.storage.StorageManagerHelper
import com.example.core.storage.TextPreviewSource
import com.example.core.storage.ZipBrowseResult
import com.example.core.storage.ZipEntryInfo
import com.example.core.storage.ZipExtractProgress
import com.example.core.storage.ZipTools
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * Pure-Kotlin ZIP browser sheet supporting peek-without-extracting, direct streaming
 * text entry previews, FastScroll scrubbing, and Zip-Slip/StatFs-guarded selective extract.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipBrowserSheet(
    visible: Boolean,
    displayName: String,
    localFile: File?,
    uri: Uri?,
    hasAllFilesAccess: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val sem = LocalTelemetryColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    var loading by remember(localFile, uri) { mutableStateOf(true) }
    var browseResult by remember(localFile, uri) { mutableStateOf<ZipBrowseResult?>(null) }
    var errorMessage by remember(localFile, uri) { mutableStateOf<String?>(null) }
    var searchQuery by remember(localFile, uri) { mutableStateOf("") }
    var selectedEntries by remember(localFile, uri) { mutableStateOf<Set<String>>(emptySet()) }

    var previewTitle by remember { mutableStateOf("") }
    var previewSource by remember { mutableStateOf<TextPreviewSource?>(null) }
    var showPayloadInspector by remember { mutableStateOf(false) }

    var extracting by remember { mutableStateOf(false) }
    var extractProgress by remember { mutableStateOf<ZipExtractProgress?>(null) }
    var extractStatus by remember { mutableStateOf<String?>(null) }
    var activeToken by remember { mutableStateOf<CancellationToken?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(localFile, uri) {
        loading = true
        errorMessage = null
        browseResult = null
        selectedEntries = emptySet()
        extractStatus = null
        ZipTools.browseZip(
            resolver = context.contentResolver,
            localFile = localFile,
            uri = uri,
            displayName = displayName
        ).fold(
            onSuccess = { browseResult = it },
            onFailure = { errorMessage = it.message ?: "Unable to read ZIP archive." }
        )
        loading = false
    }

    val filteredEntries = remember(browseResult, searchQuery) {
        val list = browseResult?.entries.orEmpty()
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) list else list.filter { it.name.lowercase().contains(q) }
    }

    fun startExtract() {
        if (extracting || selectedEntries.isEmpty()) return
        val folderName = displayName.substringBeforeLast('.').ifBlank { "extracted" } + "_extracted"
        val destDir = if (hasAllFilesAccess && localFile?.parentFile != null) {
            File(localFile.parentFile, folderName)
        } else {
            File(StorageManagerHelper.downloadsDir(), "MtkRescue/$folderName")
        }
        val token = CancellationToken()
        activeToken = token
        extracting = true
        extractStatus = null
        extractProgress = null

        activeJob = scope.launch {
            try {
                ZipTools.extractSelectedToDir(
                    resolver = context.contentResolver,
                    localFile = localFile,
                    uri = uri,
                    selectedEntries = selectedEntries,
                    destDir = destDir,
                    token = token,
                    onProgress = { prog -> extractProgress = prog }
                ).fold(
                    onSuccess = { rep ->
                        extractStatus = "Extracted ${rep.filesExtracted} file(s) (${formatByteSize(rep.bytesExtracted)}) to ${rep.destinationPath}"
                    },
                    onFailure = { err ->
                        extractStatus = "Extract failed: ${err.message}"
                    }
                )
            } catch (_: CancellationException) {
                extractStatus = "Extraction cancelled (partial file removed)."
            } finally {
                extracting = false
                activeToken = null
                activeJob = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            activeToken?.cancel()
            onDismiss()
        },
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.FolderZip, contentDescription = null, tint = sem.blue)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    browseResult?.let { res ->
                        Text(
                            text = "${res.packageType.label} • ${res.entries.size} entries • ${formatByteSize(res.totalUncompressedBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.okTeal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = {
                    activeToken?.cancel()
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close ZIP browser", tint = sem.textSecondary)
                }
            }

            if (!loading && errorMessage == null && browseResult != null) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter archive entries…", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    colors = mtkTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("zip_browser_search")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedEntries.size} selected",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = sem.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            selectedEntries = filteredEntries.filterNot { it.isDirectory }.map { it.name }.toSet()
                        }) {
                            Text("Select All", fontSize = 12.sp)
                        }
                        TextButton(onClick = { selectedEntries = emptySet() }) {
                            Text("Clear", fontSize = 12.sp)
                        }
                    }
                }
            }

            if (localFile != null && browseResult?.entries?.any { it.name == "payload.bin" } == true) {
                OutlinedButton(
                    onClick = { showPayloadInspector = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("zip_inspect_payload_button")
                ) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Inspect payload.bin (Direct STORED Read)", fontSize = 12.sp)
                }
            }

            HorizontalDivider(color = sem.cardBorder)

            // Entry list
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    loading -> {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = sem.blue)
                            Text("Scanning ZIP directory…", color = sem.textSecondary, style = MaterialTheme.typography.bodySmall)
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
                    filteredEntries.isEmpty() -> {
                        Text(
                            text = "No matching entries in archive.",
                            color = sem.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    else -> {
                        LazyListFastScroll(
                            listState = listState,
                            itemCount = filteredEntries.size,
                            bubbleText = { idx ->
                                val e = filteredEntries[idx]
                                if (e.isDirectory) "DIR"
                                else e.name.substringAfterLast('/').firstOrNull()?.uppercaseChar()?.toString() ?: "#"
                            },
                            bubbleDotColor = { idx ->
                                if (filteredEntries[idx].isDirectory) sem.warning else sem.blue
                            }
                        ) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                contentPadding = PaddingValues(bottom = 12.dp)
                            ) {
                                items(filteredEntries, key = { it.name }) { entry ->
                                    ZipEntryRow(
                                        entry = entry,
                                        selected = entry.name in selectedEntries,
                                        onToggle = {
                                            if (!entry.isDirectory) {
                                                selectedEntries = if (entry.name in selectedEntries) {
                                                    selectedEntries - entry.name
                                                } else {
                                                    selectedEntries + entry.name
                                                }
                                            }
                                        },
                                        onTap = {
                                            if (!entry.isDirectory && entry.isTextPreviewable) {
                                                scope.launch {
                                                    val res = ZipTools.readEntryTextPreview(
                                                        resolver = context.contentResolver,
                                                        localFile = localFile,
                                                        uri = uri,
                                                        entryName = entry.name
                                                    )
                                                    val text = when (res) {
                                                        is com.example.core.storage.TextPreviewResult.TextChunk -> res.text
                                                        is com.example.core.storage.TextPreviewResult.Binary -> res.reason
                                                        is com.example.core.storage.TextPreviewResult.Error -> "Error: ${res.message}"
                                                    }
                                                    previewTitle = entry.name.substringAfterLast('/')
                                                    previewSource = TextPreviewSource.InMemoryText(text, entry.name)
                                                }
                                            } else if (!entry.isDirectory) {
                                                selectedEntries = if (entry.name in selectedEntries) {
                                                    selectedEntries - entry.name
                                                } else {
                                                    selectedEntries + entry.name
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Extract Progress or Status
            extractProgress?.let { prog ->
                if (extracting) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = sem.consoleBg,
                        border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = prog.currentEntry.substringAfterLast('/'),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = sem.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LinearProgressIndicator(
                                progress = { prog.fraction.coerceIn(0f, 1f) },
                                color = sem.blue,
                                trackColor = sem.cardBorder,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = prog.summary,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = sem.textSecondary
                            )
                        }
                    }
                }
            }
            extractStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (status.startsWith("Extracted")) sem.okTeal else sem.warning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Bottom Action Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (extracting) {
                    OutlinedButton(
                        onClick = { activeToken?.cancel() },
                        border = BorderStroke(1.dp, sem.warning),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("zip_extract_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = sem.warning, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop / Cancel Extract", color = sem.warning, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = ::startExtract,
                        enabled = selectedEntries.isNotEmpty() && !loading && errorMessage == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sem.blue,
                            contentColor = contrastForeground(sem.blue),
                            disabledContainerColor = sem.slateButton,
                            disabledContentColor = sem.textMuted
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("zip_extract_selected_button")
                    ) {
                        Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extract Selected (${selectedEntries.size})", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    TextPreviewSheet(
        title = previewTitle,
        source = previewSource,
        onDismiss = { previewSource = null }
    )

    if (showPayloadInspector && localFile != null) {
        PayloadInspectorSheet(
            visible = true,
            sourceFile = localFile,
            onDismiss = { showPayloadInspector = false }
        )
    }
}

@Composable
private fun ZipEntryRow(
    entry: ZipEntryInfo,
    selected: Boolean,
    onToggle: () -> Unit,
    onTap: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onTap),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) sem.blueContainer.copy(alpha = 0.45f) else sem.consoleBg,
        border = BorderStroke(1.dp, if (selected) sem.blue else sem.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!entry.isDirectory) {
                Icon(
                    imageVector = if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = if (selected) "Deselect entry" else "Select entry",
                    tint = if (selected) sem.blue else sem.textSecondary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(22.dp)
                        .clickable(onClick = onToggle)
                )
            } else {
                Icon(Icons.Rounded.Folder, contentDescription = null, tint = sem.warning, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = entry.name,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = sem.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!entry.isDirectory) {
                    val ratio = entry.compressionRatioPercent?.let { " • -${it}%" }.orEmpty()
                    val crc = entry.crc32Hex?.let { " • CRC $it" }.orEmpty()
                    val uncomp = if (entry.uncompressedSizeBytes >= 0L) formatByteSize(entry.uncompressedSizeBytes) else "?"
                    val comp = if (entry.compressedSizeBytes >= 0L) formatByteSize(entry.compressedSizeBytes) else "?"
                    Text(
                        text = "$comp -> $uncomp$ratio$crc",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        color = sem.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (entry.isTextPreviewable) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(sem.okContainer)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("VIEW", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = sem.okTeal)
                }
            }
        }
    }
}
