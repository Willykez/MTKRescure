package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.model.formatByteSize
import com.example.core.root.BootImageInfo
import com.example.core.root.PatchedVerificationResult
import com.example.core.root.RootPatchHelper
import com.example.core.root.RootSolutions
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import com.example.ui.components.OpGateReasonLine
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import kotlinx.coroutines.launch
import java.io.File

/**
 * Offline 4-step Root Helper card (Magisk / KernelSU / KernelSU-Next / APatch).
 * Zero network calls, zero auto-downloads, validates ANDROID! header version & byte size
 * before enabling RAM test-boot or ReviewInstallPlan flash.
 */
@Composable
fun RootPatchCard(
    deviceMode: DeviceMode,
    isBusy: Boolean,
    targetSlot: String,
    stockImage: BootImageInfo?,
    patchedImage: BootImageInfo?,
    onPickStockImage: () -> Unit,
    onPickPatchedImage: () -> Unit,
    onPushStockToAdb: (File) -> Unit,
    onBootPatchedTemp: (File) -> Unit,
    onFlashPatchedToActiveSlot: (partition: String, file: File, stockSha256: String?) -> Unit
) {
    val sem = LocalTelemetryColors.current
    val context = LocalContext.current
    var selectedSolutionIdx by rememberSaveable { mutableIntStateOf(0) }
    val solution = RootSolutions.ALL[selectedSolutionIdx]
    val savedSnapshot = remember(stockImage) { RootPatchHelper.loadStockSnapshot(context) }

    val verification: PatchedVerificationResult? = remember(stockImage, patchedImage) {
        if (stockImage != null && patchedImage != null) {
            RootPatchHelper.compareStockAndPatched(stockImage, patchedImage)
        } else null
    }

    val partitionBase = stockImage?.guessedPartition ?: patchedImage?.guessedPartition ?: "boot"
    val targetPartition = "${partitionBase}_${targetSlot}"

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Offline Catalog selector
        TelemetryCard(title = "Offline Root Reference (No Downloads)", borderColor = sem.cardBorder, spacing = 10.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RootSolutions.ALL.forEachIndexed { idx, spec ->
                    FilterChip(
                        selected = selectedSolutionIdx == idx,
                        onClick = { selectedSolutionIdx = idx },
                        label = { Text(spec.displayName, fontSize = 11.5.sp) }
                    )
                }
            }
            Text(
                text = "Typical Image: ${solution.targetImageHint}",
                style = MaterialTheme.typography.labelSmall,
                color = sem.okTeal
            )
            Text(
                text = solution.patchingNote,
                style = MaterialTheme.typography.bodySmall,
                color = sem.textSecondary
            )
            Text(
                text = solution.cautionNote,
                style = MaterialTheme.typography.labelSmall,
                color = sem.warning
            )
        }

        // Step 1: Stock Source Image
        TelemetryCard(title = "1. Stock Source Image", borderColor = sem.cardBorder, spacing = 10.dp) {
            OutlinedButton(
                onClick = onPickStockImage,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("root_pick_stock_button")
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (stockImage == null) "Pick Stock boot / init_boot.img" else "Change Stock Image", color = sem.textPrimary)
            }
            stockImage?.let { st ->
                ImageMetaSurface(st)
            } ?: savedSnapshot?.let { snap ->
                Text(
                    text = "Saved backup snapshot: ${snap.fileName} (${formatByteSize(snap.sizeBytes)}, v${snap.headerVersion ?: "?"}) • ${snap.sha256Hex.take(12)}…",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = sem.textSecondary
                )
            }
        }

        // Step 2: Transfer / Patch Externally
        TelemetryCard(title = "2. Patch Externally", borderColor = sem.cardBorder, spacing = 10.dp) {
            Text(
                text = "Copy stock image to the phone running ${solution.displayName}, patch it using the official manager app, then select the *_patched*.img below.",
                style = MaterialTheme.typography.bodySmall,
                color = sem.textSecondary
            )
            val adbGate = OpGate.evaluate(OpAction.ADB_FILES, deviceMode, isBusy)
            if (stockImage != null && (deviceMode == DeviceMode.ADB || deviceMode == DeviceMode.ADB_RECOVERY)) {
                Button(
                    onClick = { onPushStockToAdb(stockImage.file) },
                    enabled = adbGate.isAllowed,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.blue,
                        contentColor = contrastForeground(sem.blue)
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("root_push_adb_button")
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Push to /sdcard/Download via ADB", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            } else {
                Text(
                    text = "Connect in ADB mode for one-tap Push, or patch locally on this device.",
                    style = MaterialTheme.typography.labelSmall,
                    color = sem.textMuted
                )
            }
        }

        // Step 3: Verify Patched Output
        TelemetryCard(title = "3. Verify Patched Output", borderColor = sem.cardBorder, spacing = 10.dp) {
            OutlinedButton(
                onClick = onPickPatchedImage,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("root_pick_patched_button")
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (patchedImage == null) "Pick *_patched*.img" else "Change Patched Image", color = sem.textPrimary)
            }
            patchedImage?.let { ImageMetaSurface(it) }

            verification?.let { ver ->
                val accent = if (ver.matches) sem.okTeal else sem.warning
                val bg = if (ver.matches) sem.okContainer else sem.warningContainer
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = bg,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (ver.matches) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (ver.matches) "Header & Size Match" else "Verification Mismatch",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                        Text(ver.summary, style = MaterialTheme.typography.labelSmall, color = sem.textPrimary)
                        ver.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.labelSmall, color = accent)
                        }
                    }
                }
            }
        }

        // Step 4: Test Boot or Flash Safely
        TelemetryCard(title = "4. Test Boot or Flash Safely", borderColor = sem.cardBorder, spacing = 10.dp) {
            val bootGate = OpGate.evaluate(OpAction.BOOT_IMAGE, deviceMode, isBusy, hasRequiredFile = patchedImage != null)
            val flashGate = OpGate.evaluate(
                OpAction.FLASH_SINGLE_PARTITION,
                deviceMode,
                isBusy,
                hasRequiredFile = patchedImage != null && verification?.matches == true
            )
            OutlinedButton(
                onClick = { patchedImage?.let { onBootPatchedTemp(it.file) } },
                enabled = bootGate.isAllowed,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("root_temp_boot_button")
            ) {
                Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("fastboot boot <patched> (Temp RAM)", fontSize = 12.sp)
            }
            OpGateReasonLine(bootGate)

            Button(
                onClick = {
                    patchedImage?.let { onFlashPatchedToActiveSlot(targetPartition, it.file, stockImage?.sha256Hex) }
                },
                enabled = flashGate.isAllowed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = sem.blue,
                    contentColor = contrastForeground(sem.blue),
                    disabledContainerColor = sem.slateButton,
                    disabledContentColor = sem.textMuted
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("root_flash_active_slot_button")
            ) {
                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Review Flash -> $targetPartition", fontWeight = FontWeight.Bold)
            }
            if (patchedImage != null && verification?.matches != true) {
                Text(
                    text = "Blocked until both stock and patched images pass ANDROID! header version & byte-size verification.",
                    style = MaterialTheme.typography.labelSmall,
                    color = sem.warning
                )
            } else {
                OpGateReasonLine(flashGate)
            }
        }
    }
}

@Composable
private fun ImageMetaSurface(info: BootImageInfo) {
    val sem = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, if (info.hasAndroidMagic) sem.cardBorder else sem.danger.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = info.fileName,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = sem.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${if (info.hasAndroidMagic) "ANDROID! v${info.headerVersion ?: "?"}" else "NO ANDROID! MAGIC"} • ${formatByteSize(info.sizeBytes)} (${info.sizeBytes} B)",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = if (info.hasAndroidMagic) sem.okTeal else sem.danger
            )
            Text(
                text = "SHA-256: ${info.sha256Hex.take(24)}…",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.5.sp,
                color = sem.textSecondary
            )
        }
    }
}
