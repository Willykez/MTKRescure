package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.model.formatByteSize
import com.example.core.rom.PayloadInspection
import com.example.core.rom.PayloadInspector
import com.example.core.rom.PayloadPartitionInfo
import com.example.core.storage.StorageManagerHelper
import com.example.core.transfer.TransferProgressSnapshot
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/**
 * Pure-Kotlin `CrAU` payload.bin inspector sheet with honest raw-op extraction
 * and one-tap ADB Sideload shortcut for compressed/delta partitions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayloadInspectorSheet(
    visible: Boolean,
    sourceFile: File?,
    deviceMode: DeviceMode = DeviceMode.DISCONNECTED,
    onOpenSideloadShortcut: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    if (!visible || sourceFile == null) return
    val sem = LocalTelemetryColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    var loading by remember(sourceFile) { mutableStateOf(true) }
    var inspection by remember(sourceFile) { mutableStateOf<PayloadInspection?>(null) }
    var errorMsg by remember(sourceFile) { mutableStateOf<String?>(null) }

    var extractingPart by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<TransferProgressSnapshot?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var activeToken by remember { mutableStateOf<CancellationToken?>(null) }

    LaunchedEffect(sourceFile) {
        loading = true
        errorMsg = null
        inspection = null
        statusText = null
        PayloadInspector.inspect(sourceFile).fold(
            onSuccess = { inspection = it },
            onFailure = { errorMsg = it.message ?: "Failed to parse payload.bin." }
        )
        loading = false
    }

    fun startExtract(insp: PayloadInspection, part: PayloadPartitionInfo) {
        if (extractingPart != null) return
        val outDir = File(StorageManagerHelper.downloadsDir(), "MtkRescue/payload_extracted").apply { mkdirs() }
        val outFile = File(outDir, "${part.name}.img")
        val token = CancellationToken()
        activeToken = token
        extractingPart = part.name
        progress = null
        statusText = null

        scope.launch {
            try {
                PayloadInspector.extractRawPartition(
                    inspection = insp,
                    partition = part,
                    outputFile = outFile,
                    token = token,
                    onProgress = { progress = it }
                ).fold(
                    onSuccess = { rep ->
                        val hashNote = when (rep.hashMatched) {
                            true -> "SHA-256 VERIFIED"
                            false -> "SHA-256 MISMATCH!"
                            null -> "SHA-256 computed"
                        }
                        statusText = "Saved ${rep.outputFile.name} (${formatByteSize(rep.bytesWritten)}) • $hashNote"
                    },
                    onFailure = { err -> statusText = "Extract failed: ${err.message}" }
                )
            } catch (_: CancellationException) {
                statusText = "Extraction cancelled (partial file removed)."
            } finally {
                extractingPart = null
                activeToken = null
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Memory, contentDescription = null, tint = sem.blue)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "payload.bin Inspector",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary
                    )
                    Text(
                        text = sourceFile.name,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = sem.okTeal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = {
                    activeToken?.cancel()
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close payload inspector", tint = sem.textSecondary)
                }
            }

            inspection?.let { insp ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.consoleBg,
                    border = BorderStroke(1.dp, if (insp.isIncrementalDelta) sem.warning else sem.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "CrAU v${insp.fileFormatVersion} • block=${insp.blockSize}B • ${insp.partitions.size} partitions • dataOffset=${insp.dataOffset}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.5.sp,
                            color = sem.textPrimary
                        )
                        Text(
                            text = if (insp.isIncrementalDelta) {
                                "Incremental/Delta OTA (minor_version=${insp.minorVersion}) — cannot extract standalone."
                            } else {
                                "Full OTA • ${formatByteSize(insp.payloadSizeBytes)}" +
                                    if (insp.isInsideZip) " (direct STORED ZIP offset)" else ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (insp.isIncrementalDelta) sem.warning else sem.okTeal
                        )
                    }
                }
            }

            progress?.let { prog ->
                if (extractingPart != null) {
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${prog.percentInt}% • ${prog.formatSummary(includeChunk = false)}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = sem.textSecondary
                                )
                                OutlinedButton(onClick = { activeToken?.cancel() }) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null, tint = sem.warning, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Cancel", color = sem.warning, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            statusText?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (note.contains("MISMATCH", true) || note.contains("fail", true)) sem.danger else sem.okTeal
                )
            }

            HorizontalDivider(color = sem.cardBorder)

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    loading -> {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = sem.blue)
                            Text("Reading CrAU manifest…", color = sem.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    errorMsg != null -> {
                        Text(
                            text = errorMsg.orEmpty(),
                            color = sem.danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.Center).padding(16.dp)
                        )
                    }
                    inspection != null -> {
                        val insp = inspection!!
                        LazyListFastScroll(
                            listState = listState,
                            itemCount = insp.partitions.size,
                            bubbleText = { idx -> insp.partitions[idx].name.take(3).uppercase() },
                            bubbleDotColor = { idx ->
                                if (insp.partitions[idx].canExtractNatively && !insp.isIncrementalDelta) sem.okTeal else sem.warning
                            }
                        ) {
                            LazyColumn(
                                state = listState,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(insp.partitions, key = { it.name }) { part ->
                                    val canExtract = part.canExtractNatively && !insp.isIncrementalDelta
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = sem.consoleBg,
                                        border = BorderStroke(1.dp, if (canExtract) sem.okTeal.copy(alpha = 0.45f) else sem.cardBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (canExtract) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                                    contentDescription = null,
                                                    tint = if (canExtract) sem.okTeal else sem.warning,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "${part.name}.img",
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    color = sem.textPrimary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = formatByteSize(part.newSizeBytes),
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontSize = 10.5.sp,
                                                    color = sem.textSecondary
                                                )
                                            }
                                            Text(
                                                text = part.opBreakdownLabel,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = 10.sp,
                                                color = sem.textSecondary
                                            )
                                            if (canExtract) {
                                                Button(
                                                    onClick = { startExtract(insp, part) },
                                                    enabled = extractingPart == null,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = sem.blue,
                                                        contentColor = contrastForeground(sem.blue)
                                                    ),
                                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("payload_extract_${part.name}")
                                                ) {
                                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Extract ${part.name}.img", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                            } else {
                                                Text(
                                                    text = if (insp.isIncrementalDelta) {
                                                        "Delta OTA — cannot extract standalone."
                                                    } else {
                                                        part.unsupportedReason.orEmpty()
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = sem.warning
                                                )
                                                if (onOpenSideloadShortcut != null &&
                                                    (deviceMode == DeviceMode.ADB_RECOVERY || deviceMode == DeviceMode.ADB_SIDELOAD)
                                                ) {
                                                    OutlinedButton(
                                                        onClick = onOpenSideloadShortcut,
                                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                                    ) {
                                                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Open ADB Sideload", fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
