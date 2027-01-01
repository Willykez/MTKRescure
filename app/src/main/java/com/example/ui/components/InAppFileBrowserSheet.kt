package com.example.ui.components

import android.net.Uri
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.formatByteSize
import com.example.core.storage.BrowserFileEntry
import com.example.core.storage.FileFilterKind
import com.example.core.storage.FileInspectReport
import com.example.core.storage.FileMagicKind
import com.example.core.storage.FileSortMode
import com.example.core.storage.RecentFileRecord
import com.example.core.storage.StorageManagerHelper
import com.example.core.storage.StorageVolumeInfo
import com.example.core.storage.TextPreviewReader
import com.example.core.storage.TextPreviewSource
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppFileBrowserSheet(
    visible: Boolean,
    title: String = "Select Firmware / Image",
    hasAllFilesAccess: Boolean,
    initialFilter: FileFilterKind = FileFilterKind.ALL,
    maxDownloadSizeBytes: Long? = null,
    recentFiles: List<RecentFileRecord> = emptyList(),
    onRequestAllFilesAccess: () -> Unit,
    onFallbackSafPicker: () -> Unit,
    onFileSelected: (uri: Uri, name: String, path: String, sizeBytes: Long, magicBadge: String, mismatchWarning: String?) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val sem = LocalTelemetryColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val prefs = LocalContext.current.getSharedPreferences("file_browser", android.content.Context.MODE_PRIVATE)
    var currentDir by remember {
        val last = prefs.getString("last_dir", null)?.let { File(it) }?.takeIf { it.isDirectory && it.canRead() }
        mutableStateOf(last ?: android.os.Environment.getExternalStorageDirectory())
    }
    LaunchedEffect(currentDir) { prefs.edit().putString("last_dir", currentDir.absolutePath).apply() }
    var volumes by remember { mutableStateOf<List<StorageVolumeInfo>>(emptyList()) }
    var volumeRefreshTick by remember { mutableStateOf(0) }
    var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var sortMode by remember { mutableStateOf(FileSortMode.MODIFIED) }
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<BrowserFileEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var previewReport by remember { mutableStateOf<FileInspectReport?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var textPreviewSource by remember { mutableStateOf<TextPreviewSource?>(null) }
    var zipBrowseFile by remember { mutableStateOf<File?>(null) }
    var payloadInspectFile by remember { mutableStateOf<File?>(null) }
    val browserListState = rememberLazyListState()

    LaunchedEffect(visible, hasAllFilesAccess, volumeRefreshTick) {
        if (!visible) return@LaunchedEffect
        volumes = withContext(Dispatchers.IO) {
            StorageManagerHelper.listMountedVolumes(context)
        }
    }

    LaunchedEffect(visible, hasAllFilesAccess, currentDir, filter, sortMode, query) {
        if (!visible || !hasAllFilesAccess) return@LaunchedEffect
        isLoading = true
        loadError = null
        val res = withContext(Dispatchers.IO) {
            StorageManagerHelper.listDirectory(
                dir = currentDir,
                filter = filter,
                sort = sortMode,
                query = query,
                maxDownloadSizeBytes = maxDownloadSizeBytes
            )
        }
        res.fold(
            onSuccess = { entries = it },
            onFailure = { loadError = it.message ?: "Unable to read folder." }
        )
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("file_browser_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close file browser", modifier = Modifier.size(20.dp))
                }
            }

            if (!hasAllFilesAccess) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = sem.warningContainer,
                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = sem.warning, modifier = Modifier.size(20.dp))
                            Text(
                                text = "All Files Access Needed for Direct Browse",
                                style = MaterialTheme.typography.titleSmall,
                                color = sem.warning,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Grant All Files Access to browse Download/firmware folders directly with live header detection, or use Android's system document picker.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRequestAllFilesAccess,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = sem.blue,
                                    contentColor = contrastForeground(sem.blue)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("grant_all_files_button")
                            ) {
                                Text("Grant All Files", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onFallbackSafPicker()
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("fallback_saf_picker_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("System Picker", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Recent Files horizontal strip
            if (recentFiles.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = "Recent files",
                        tint = sem.blue,
                        modifier = Modifier.size(16.dp)
                    )
                    recentFiles.take(6).forEach { rec ->
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val uri = Uri.parse(rec.uriString)
                                    val f = File(rec.path)
                                    val magic = if (f.isFile) StorageManagerHelper.detectHeaderMagic(f) else null
                                    val mismatch = magic?.let { StorageManagerHelper.checkMagicMismatch(rec.name, it) }
                                    onFileSelected(
                                        uri,
                                        rec.name,
                                        rec.path,
                                        if (f.isFile) f.length() else rec.sizeBytes,
                                        magic?.badge ?: rec.magicBadge,
                                        mismatch
                                    )
                                    onDismiss()
                                }
                                .testTag("recent_file_chip"),
                            shape = RoundedCornerShape(8.dp),
                            color = sem.consoleBg,
                            border = BorderStroke(1.dp, sem.cardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = rec.name,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = rec.magicBadge,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 9.sp,
                                    color = sem.okTeal
                                )
                            }
                        }
                    }
                }
            }

            if (hasAllFilesAccess) {
                // Drive selector strip: .., Download, Internal, microSD / USB external drives + Refresh + SAF
                val activeVolumeRoot = remember(volumes, currentDir) {
                    StorageManagerHelper.findVolumeRootForPath(volumes, currentDir)
                        ?: StorageManagerHelper.storageRootDir()
                }
                val canGoUp = currentDir.parentFile != null &&
                    currentDir.absolutePath != activeVolumeRoot.absolutePath &&
                    currentDir.absolutePath != "/"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = { currentDir.parentFile?.let { currentDir = it } },
                        enabled = canGoUp,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("file_browser_parent_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Parent folder", modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("..", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dlDir = remember { StorageManagerHelper.downloadsDir() }
                        val inDownload = currentDir.absolutePath == dlDir.absolutePath
                        Surface(
                            modifier = Modifier
                                .height(40.dp)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { currentDir = dlDir }
                                .testTag("drive_chip_download"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (inDownload) sem.blueContainer else sem.slateButton,
                            border = BorderStroke(1.dp, if (inDownload) sem.blue else sem.cardBorder)
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    "Download",
                                    fontSize = 11.sp,
                                    fontWeight = if (inDownload) FontWeight.Bold else FontWeight.Normal,
                                    color = if (inDownload) sem.blue else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }

                        volumes.forEach { vol ->
                            val isActiveVol = activeVolumeRoot.absolutePath == vol.rootDir.absolutePath && !inDownload
                            val accent = if (vol.isRemovable) sem.okTeal else sem.blue
                            val icon = when {
                                vol.isUsbDrive -> Icons.Rounded.Usb
                                vol.isRemovable -> Icons.Rounded.SdStorage
                                else -> Icons.Rounded.Smartphone
                            }
                            Surface(
                                modifier = Modifier
                                    .height(40.dp)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { currentDir = vol.rootDir }
                                    .testTag("drive_chip_${vol.id}"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (isActiveVol) accent.copy(alpha = 0.16f) else sem.slateButton,
                                border = BorderStroke(1.dp, if (isActiveVol) accent else sem.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = vol.label,
                                        tint = if (isActiveVol) accent else if (vol.isRemovable) sem.okTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Column {
                                        Text(
                                            text = vol.label,
                                            fontSize = 10.5.sp,
                                            fontWeight = if (isActiveVol) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isActiveVol) accent else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        if (vol.totalSpaceBytes > 0L) {
                                            Text(
                                                text = "${formatByteSize(vol.freeSpaceBytes)} free",
                                                fontSize = 8.5.sp,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = { volumeRefreshTick++ },
                        modifier = Modifier.testTag("file_browser_refresh_drives")
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Refresh mounted drives",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onDismiss()
                            onFallbackSafPicker()
                        },
                        modifier = Modifier.testTag("file_browser_saf_icon")
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = "Open system document picker",
                            tint = sem.blue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Breadcrumb path
                Text(
                    text = currentDir.absolutePath,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                // Search bar + Sort toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search filename…", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = mtkTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("file_browser_search_input")
                    )
                    Surface(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                sortMode = when (sortMode) {
                                    FileSortMode.NAME -> FileSortMode.MODIFIED
                                    FileSortMode.MODIFIED -> FileSortMode.SIZE
                                    FileSortMode.SIZE -> FileSortMode.NAME
                                }
                            }
                            .testTag("file_browser_sort_button"),
                        shape = RoundedCornerShape(10.dp),
                        color = sem.slateButton,
                        border = BorderStroke(1.dp, sem.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort files", modifier = Modifier.size(16.dp), tint = sem.blue)
                            Text(sortMode.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        }
                    }
                }

                // Filter chips row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FileFilterKind.entries.forEach { kind ->
                        val selected = filter == kind
                        Surface(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { filter = kind }
                                .testTag("file_filter_${kind.name.lowercase()}"),
                            shape = RoundedCornerShape(50),
                            color = if (selected) sem.blueContainer else sem.consoleBg,
                            border = BorderStroke(1.dp, if (selected) sem.blue else sem.cardBorder)
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = kind.label,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) sem.blue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = sem.cardBorder)

                // File list
                when {
                    isLoading -> {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = sem.blue)
                        }
                    }
                    loadError != null -> {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(loadError.orEmpty(), color = sem.danger, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    entries.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No matching files in this folder.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyListFastScroll(
                            listState = browserListState,
                            itemCount = entries.size,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            bubbleText = { idx ->
                                val e = entries.getOrNull(idx)
                                if (e == null) ""
                                else if (e.isDirectory) "DIR"
                                else e.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#"
                            },
                            bubbleDotColor = { idx ->
                                if (entries.getOrNull(idx)?.isDirectory == true) sem.warning else sem.blue
                            }
                        ) {
                        LazyColumn(
                            state = browserListState,
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 18.dp)
                        ) {
                            items(entries, key = { it.path }) { entry ->
                                val isZip = !entry.isDirectory && entry.name.endsWith(".zip", ignoreCase = true)
                                val isPayloadBin = !entry.isDirectory && entry.name.equals("payload.bin", ignoreCase = true)
                                val isText = !entry.isDirectory && TextPreviewReader.isLikelyTextFile(entry.name)
                                FileBrowserRow(
                                    entry = entry,
                                    isZip = isZip,
                                    isPayloadBin = isPayloadBin,
                                    isText = isText,
                                    onTap = {
                                        if (entry.isDirectory) {
                                            currentDir = File(entry.path)
                                        } else {
                                            val uri = Uri.fromFile(File(entry.path))
                                            val badge = entry.magic?.badge ?: "FILE"
                                            StorageManagerHelper.saveRecentFile(
                                                context,
                                                RecentFileRecord(
                                                    name = entry.name,
                                                    path = entry.path,
                                                    uriString = uri.toString(),
                                                    sizeBytes = entry.sizeBytes,
                                                    magicBadge = badge,
                                                    lastUsedMs = System.currentTimeMillis()
                                                )
                                            )
                                            onFileSelected(
                                                uri,
                                                entry.name,
                                                entry.path,
                                                entry.sizeBytes,
                                                badge,
                                                entry.mismatchWarning
                                            )
                                            onDismiss()
                                        }
                                    },
                                    onPreviewText = {
                                        textPreviewSource = TextPreviewSource.LocalFile(File(entry.path), entry.name)
                                    },
                                    onBrowseZip = {
                                        zipBrowseFile = File(entry.path)
                                    },
                                    onInspectPayload = {
                                        payloadInspectFile = File(entry.path)
                                    },
                                    onPreviewHash = {
                                        if (!entry.isDirectory) {
                                            previewLoading = true
                                            previewReport = null
                                            scope.launch {
                                                val file = File(entry.path)
                                                val report = withContext(Dispatchers.IO) {
                                                    val magic = entry.magic ?: StorageManagerHelper.detectHeaderMagic(file)
                                                    val sha = StorageManagerHelper.computeSha256(file)
                                                        .getOrElse { "Error: ${it.message}" }
                                                    FileInspectReport(
                                                        name = entry.name,
                                                        path = entry.path,
                                                        sizeBytes = entry.sizeBytes,
                                                        magic = magic,
                                                        sha256Hex = sha,
                                                        mismatchWarning = entry.mismatchWarning
                                                    )
                                                }
                                                previewReport = report
                                                previewLoading = false
                                            }
                                        }
                                    }
                                )
                            }
                        }
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    if (previewLoading || previewReport != null) {
        AlertDialog(
            onDismissRequest = {
                previewLoading = false
                previewReport = null
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textPrimary,
            iconContentColor = sem.blue,
            title = {
                Text(
                    text = previewReport?.name ?: "Inspecting File…",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                if (previewLoading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = sem.blue)
                        Text("Computing SHA-256 (64 KB stream)…", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    previewReport?.let { r ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TelemetryKeyValue("Size", "${formatByteSize(r.sizeBytes)} (${r.sizeBytes} B)")
                            TelemetryKeyValue("Magic Header", r.magic.badge, valueColor = sem.okTeal)
                            Text(
                                text = r.magic.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "SHA-256:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = r.sha256Hex,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            r.mismatchWarning?.let { warn ->
                                Text(
                                    text = "Warning: $warn",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.warning
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        previewLoading = false
                        previewReport = null
                    }
                ) {
                    Text("Close")
                }
            }
        )
    }
    TextPreviewSheet(
        title = textPreviewSource?.displayName.orEmpty(),
        source = textPreviewSource,
        onDismiss = { textPreviewSource = null }
    )

    zipBrowseFile?.let { zf ->
        ZipBrowserSheet(
            visible = true,
            displayName = zf.name,
            localFile = zf,
            uri = Uri.fromFile(zf),
            hasAllFilesAccess = hasAllFilesAccess,
            onDismiss = { zipBrowseFile = null }
        )
    }

    payloadInspectFile?.let { pf ->
        PayloadInspectorSheet(
            visible = true,
            sourceFile = pf,
            onDismiss = { payloadInspectFile = null }
        )
    }
}

@Composable
private fun FileBrowserRow(
    entry: BrowserFileEntry,
    isZip: Boolean = false,
    isPayloadBin: Boolean = false,
    isText: Boolean = false,
    onTap: () -> Unit,
    onPreviewText: () -> Unit = {},
    onBrowseZip: () -> Unit = {},
    onInspectPayload: () -> Unit = {},
    onPreviewHash: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val badgeColor = when (entry.magic?.kind) {
        FileMagicKind.BOOT_IMG -> sem.okTeal
        FileMagicKind.VENDOR_BOOT -> sem.blue
        FileMagicKind.SPARSE -> sem.brom
        FileMagicKind.VBMETA -> sem.warning
        FileMagicKind.DA_V5, FileMagicKind.DA_V6 -> sem.indigo
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onTap),
        shape = RoundedCornerShape(10.dp),
        color = sem.consoleBg,
        border = BorderStroke(
            1.dp,
            if (entry.mismatchWarning != null) sem.warning.copy(alpha = 0.6f) else sem.cardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                contentDescription = null,
                tint = if (entry.isDirectory) sem.warning else badgeColor,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (entry.isDirectory) {
                            "${entry.parentFolder} • Folder"
                        } else {
                            "${formatByteSize(entry.sizeBytes)} • ${StorageManagerHelper.formatModified(entry.lastModifiedMs)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!entry.isDirectory && entry.magic != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .border(1.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = entry.magic.badge,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor,
                                maxLines = 1
                            )
                        }
                    }
                }
                entry.mismatchWarning?.let { warn ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = sem.warning,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = warn,
                            fontSize = 10.sp,
                            color = sem.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (!entry.isDirectory) {
                if (isPayloadBin) {
                    IconButton(
                        onClick = onInspectPayload,
                        modifier = Modifier.testTag("file_inspect_payload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = "Inspect payload.bin",
                            tint = sem.blue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (isZip) {
                    IconButton(
                        onClick = onBrowseZip,
                        modifier = Modifier.testTag("file_browse_zip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = "Browse ZIP contents",
                            tint = sem.okTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (isText) {
                    IconButton(
                        onClick = onPreviewText,
                        modifier = Modifier.testTag("file_preview_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = "Preview text file",
                            tint = sem.okTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onPreviewHash,
                    modifier = Modifier.testTag("file_preview_hash_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "Preview file info and SHA-256 hash",
                        tint = sem.blue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
