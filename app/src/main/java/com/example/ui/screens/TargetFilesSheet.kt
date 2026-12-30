package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Visibility
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.adb.AdbRemoteEntry
import com.example.core.adb.AdbSessionState
import com.example.core.adb.TargetFilesManager
import com.example.core.model.DeviceMode
import com.example.core.model.formatByteSize
import com.example.core.transfer.TransferProgressSnapshot
import com.example.ui.components.LazyListFastScroll
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors

/**
 * Live ADB remote file browser + Sideload Package Card inside a clean Material 3 ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetFilesSheet(
    visible: Boolean,
    deviceMode: DeviceMode,
    adbState: AdbSessionState,
    currentPath: String,
    entries: List<AdbRemoteEntry>,
    isLoading: Boolean,
    statusNote: String?,
    transferProgress: TransferProgressSnapshot?,
    sideloadPackageName: String?,
    sideloadPackageSize: Long,
    onNavigate: (String) -> Unit,
    onRefresh: () -> Unit,
    onPullEntry: (AdbRemoteEntry) -> Unit,
    onPreviewEntry: (AdbRemoteEntry) -> Unit,
    onRequestPush: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteEntry: (AdbRemoteEntry) -> Unit,
    onPickSideloadZip: () -> Unit,
    onStartSideload: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val sem = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    var pendingDelete by remember { mutableStateOf<AdbRemoteEntry?>(null) }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    val showSideloadCard = deviceMode == DeviceMode.ADB_SIDELOAD || deviceMode == DeviceMode.ADB_RECOVERY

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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (currentPath != "/") {
                    IconButton(onClick = {
                        val parent = currentPath.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" }
                        onNavigate(parent)
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up directory", tint = sem.textPrimary)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Target Files (ADB)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary
                    )
                    Text(
                        text = currentPath,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = sem.okTeal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showMkdirDialog = true }, enabled = !isLoading && deviceMode != DeviceMode.ADB_SIDELOAD) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New folder", tint = sem.textSecondary)
                }
                IconButton(onClick = onRefresh, enabled = !isLoading) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh remote directory", tint = sem.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close target files", tint = sem.textSecondary)
                }
            }

            // Awaiting auth banner
            if (adbState is AdbSessionState.AwaitingAuth) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.warningContainer,
                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = adbState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.warning,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancel) {
                            Text("Cancel", color = sem.warning, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Sideload card for Recovery / Sideload mode
            if (showSideloadCard) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = sem.blueContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, tint = sem.blue, modifier = Modifier.size(18.dp))
                            Text(
                                text = "ADB Sideload Package",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = sem.textPrimary
                            )
                        }
                        Text(
                            text = if (sideloadPackageName != null) {
                                "$sideloadPackageName (${formatByteSize(sideloadPackageSize)})"
                            } else {
                                "Pick an OTA / ROM .zip to stream over sideload-host."
                            },
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = sem.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onPickSideloadZip,
                                enabled = !isLoading,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("adb_pick_sideload_zip")
                            ) {
                                Text("Pick .zip", maxLines = 1, color = sem.textPrimary)
                            }
                            Button(
                                onClick = onStartSideload,
                                enabled = !isLoading && sideloadPackageName != null,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = sem.blue,
                                    contentColor = contrastForeground(sem.blue),
                                    disabledContainerColor = sem.slateButton,
                                    disabledContentColor = sem.textMuted
                                ),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("adb_start_sideload")
                            ) {
                                Text("Sideload", fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Quick Root Chips
            if (deviceMode != DeviceMode.ADB_SIDELOAD) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TargetFilesManager.QUICK_ROOTS.forEach { root ->
                        FilterChip(
                            selected = currentPath == root,
                            onClick = { onNavigate(root) },
                            label = { Text(root, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp) }
                        )
                    }
                }
            }

            transferProgress?.let { prog ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.consoleBg,
                    border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { prog.fraction.coerceIn(0f, 1f) },
                            color = sem.blue,
                            trackColor = sem.cardBorder,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${prog.percentInt}% • ${prog.formatSummary(includeChunk = false)}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = sem.textSecondary
                        )
                    }
                }
            }

            statusNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (note.contains("fail", true) || note.contains("error", true)) sem.danger else sem.okTeal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = sem.cardBorder)

            // Remote Entry List
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    isLoading && entries.isEmpty() -> {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = sem.blue)
                            Text("Listing remote files…", color = sem.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    deviceMode == DeviceMode.ADB_SIDELOAD -> {
                        Text(
                            text = "Device is in sideload mode (file browsing is disabled by recovery). Use the Sideload Package card above.",
                            color = sem.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.Center).padding(16.dp)
                        )
                    }
                    entries.isEmpty() -> {
                        Text(
                            text = "No entries returned for $currentPath.",
                            color = sem.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    else -> {
                        LazyListFastScroll(
                            listState = listState,
                            itemCount = entries.size,
                            bubbleText = { idx ->
                                val e = entries[idx]
                                if (e.isDirectory) "DIR" else e.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#"
                            },
                            bubbleDotColor = { idx -> if (entries[idx].isDirectory) sem.warning else sem.blue }
                        ) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                contentPadding = PaddingValues(bottom = 12.dp)
                            ) {
                                items(entries, key = { it.path }) { entry ->
                                    RemoteEntryRow(
                                        entry = entry,
                                        enabled = !isLoading,
                                        onOpen = { if (entry.isDirectory) onNavigate(entry.path) else onPreviewEntry(entry) },
                                        onPull = { onPullEntry(entry) },
                                        onPreview = { onPreviewEntry(entry) },
                                        onDelete = { pendingDelete = entry }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isLoading) {
                    OutlinedButton(
                        onClick = onCancel,
                        border = BorderStroke(1.dp, sem.warning),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("adb_files_cancel")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = sem.warning, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop / Cancel", color = sem.warning, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onRequestPush,
                        enabled = deviceMode == DeviceMode.ADB || deviceMode == DeviceMode.ADB_RECOVERY,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = sem.blue,
                            contentColor = contrastForeground(sem.blue)
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("adb_push_button")
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Push from Phone", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = sem.surfaceElevated,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textSecondary,
            title = { Text("Delete Remote Entry?") },
            text = { Text("Remove '${target.path}' via ADB shell? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteEntry(target)
                }) {
                    Text("Delete", color = sem.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel", color = sem.textSecondary)
                }
            }
        )
    }

    if (showMkdirDialog) {
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            containerColor = sem.surfaceElevated,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textSecondary,
            title = { Text("Create Remote Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    colors = mtkTextFieldColors()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newFolderName.trim()
                    newFolderName = ""
                    showMkdirDialog = false
                    if (name.isNotEmpty()) onCreateFolder(name)
                }) {
                    Text("Create", color = sem.blue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMkdirDialog = false }) {
                    Text("Cancel", color = sem.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun RemoteEntryRow(
    entry: AdbRemoteEntry,
    enabled: Boolean,
    onOpen: () -> Unit,
    onPull: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val modeOctal = "0" + (entry.mode and 0x0FFF).toString(8)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onOpen),
        shape = RoundedCornerShape(10.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                contentDescription = null,
                tint = if (entry.isDirectory) sem.warning else sem.blue,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.5.sp,
                    color = sem.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (entry.isDirectory) "DIR • $modeOctal" else "${formatByteSize(entry.sizeBytes)} • $modeOctal",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.5.sp,
                    color = sem.textSecondary,
                    maxLines = 1
                )
            }
            if (!entry.isDirectory) {
                IconButton(onClick = onPreview, enabled = enabled) {
                    Icon(Icons.Rounded.Visibility, contentDescription = "Preview text", tint = sem.okTeal, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onPull, enabled = enabled) {
                    Icon(Icons.Rounded.Download, contentDescription = "Pull to phone", tint = sem.blue, modifier = Modifier.size(18.dp))
                }
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete remote entry", tint = sem.danger, modifier = Modifier.size(18.dp))
            }
        }
    }
}
