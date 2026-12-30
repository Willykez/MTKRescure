package com.example.ui.components

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Warning
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.mtk.TargetConfig
import com.example.core.rescue.SafetyRescue
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import kotlinx.coroutines.launch

/**
 * Mode-aware Safety Rescue Playbook ModalBottomSheet tailored dynamically to [deviceMode].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafetyRescueSheet(
    visible: Boolean,
    deviceMode: DeviceMode,
    targetConfig: TargetConfig?,
    isBusy: Boolean,
    hwCode: Int? = null,
    chipName: String? = null,
    deviceProduct: String? = null,
    onOpenTargetFiles: () -> Unit,
    onPullRecoveryLog: () -> Unit,
    onMountVendorConfirmed: () -> Unit,
    onSaveFastbootVars: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val sem = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copiedBanner by remember { mutableStateOf(false) }
    var confirmMountVendor by remember { mutableStateOf(false) }

    val cards = remember(deviceMode, targetConfig, hwCode, chipName, deviceProduct) {
        SafetyRescue.buildCardsForMode(
            mode = deviceMode,
            targetConfig = targetConfig,
            hwCode = hwCode,
            chipName = chipName,
            deviceProduct = deviceProduct
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sem.surfaceElevated,
        contentColor = sem.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.MedicalServices, contentDescription = null, tint = sem.okTeal)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Safety Rescue Playbook",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary
                    )
                    Text(
                        text = "Active Mode: ${deviceMode.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = sem.okTeal
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close rescue guide", tint = sem.textSecondary)
                }
            }

            // Mode-specific quick actions
            if (deviceMode == DeviceMode.PRELOADER) {
                Button(
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(
                                ClipEntry(ClipData.newPlainText("Download-Only Checklist", SafetyRescue.repairShopChecklistText()))
                            )
                            copiedBanner = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.blue,
                        contentColor = contrastForeground(sem.blue)
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("rescue_copy_checklist_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (copiedBanner) "Checklist Copied!" else "Copy Download-Only Repair Checklist", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            if (deviceMode == DeviceMode.ADB_RECOVERY) {
                Button(
                    onClick = {
                        onDismiss()
                        onPullRecoveryLog()
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.blue,
                        contentColor = contrastForeground(sem.blue)
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("rescue_pull_recovery_log")
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pull /tmp/recovery.log", fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { confirmMountVendor = true },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("rescue_mount_vendor")
                    ) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mount /vendor", fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenTargetFiles()
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("rescue_open_sideload")
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ADB Sideload", fontSize = 12.sp, maxLines = 1)
                    }
                }
            }

            if (deviceMode == DeviceMode.ADB || deviceMode == DeviceMode.ADB_SIDELOAD) {
                Button(
                    onClick = {
                        onDismiss()
                        onOpenTargetFiles()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.blue,
                        contentColor = contrastForeground(sem.blue)
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (deviceMode == DeviceMode.ADB_SIDELOAD) "Open ADB Sideload" else "Open Target Files (ADB)",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (deviceMode.isFastbootFamily) {
                OutlinedButton(
                    onClick = onSaveFastbootVars,
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save getvar:all (.txt)")
                }
            }

            cards.forEach { item ->
                val accent = if (item.isWarning) sem.warning else sem.blue
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (item.isWarning) sem.warningContainer else sem.consoleBg,
                    border = BorderStroke(1.dp, if (item.isWarning) sem.warning.copy(alpha = 0.55f) else sem.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (item.isWarning) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (item.isWarning) accent else sem.textPrimary
                            )
                        }
                        Text(
                            text = item.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }

    if (confirmMountVendor) {
        AlertDialog(
            onDismissRequest = { confirmMountVendor = false },
            containerColor = sem.surfaceElevated,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textSecondary,
            title = { Text("Mount /vendor via ADB?") },
            text = { Text("Runs 'mount /vendor' on the recovery shell to help inspect missing libraries or black-screen logs.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmMountVendor = false
                    onDismiss()
                    onMountVendorConfirmed()
                }) {
                    Text("Mount", color = sem.blue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmMountVendor = false }) {
                    Text("Cancel", color = sem.textSecondary)
                }
            }
        )
    }
}
