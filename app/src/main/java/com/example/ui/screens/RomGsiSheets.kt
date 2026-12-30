package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.fastboot.SparseSplitter
import com.example.core.fastboot.TransferProgress
import com.example.core.model.formatByteSize
import com.example.core.rom.InstallPlan
import com.example.core.rom.InstallStepStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkSwitchColors
import com.example.ui.theme.mtkTextFieldColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReviewInstallPlanSheet(
    plan: InstallPlan,
    onCleanFlashToggle: (Boolean) -> Unit,
    onExecute: () -> Unit,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var wipeConfirmationText by remember(plan.cleanFlashWipe) { mutableStateOf("") }
    val wipeConfirmed = !plan.cleanFlashWipe || wipeConfirmationText.trim() == "WIPE USERDATA"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = sem.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = plan.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close review sheet")
                }
            }

            // Chunk summary strip
            val chunkBudget = SparseSplitter.computeEffectiveBudget(plan.maxDownloadSizeBytes)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = sem.blueContainer,
                border = BorderStroke(1.dp, sem.blue.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Slot _${plan.targetSlot} • ~${plan.totalEstimatedChunks} chunk(s)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.blue
                    )
                    Text(
                        text = if (plan.maxDownloadSizeBytes > 0L) {
                            "Budget ${formatByteSize(chunkBudget)}"
                        } else {
                            "Single-pass"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Untouched critical partitions
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = sem.ok, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Untouched Critical Partitions",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = sem.ok
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    plan.untouchedCritical.forEach { part ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = sem.okContainer,
                            border = BorderStroke(1.dp, sem.ok.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = part,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = sem.ok,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = sem.cardBorder)

            // Exact commands list
            Text(
                text = "EXACT EXECUTION STEPS (${plan.steps.size})",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            plan.steps.forEachIndexed { idx, step ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, sem.cardBorder.copy(alpha = 0.8f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "${idx + 1}. ${step.title}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = step.commandPreview,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = sem.blue
                        )
                        if (!step.warningNote.isNullOrBlank()) {
                            Text(
                                text = "⚠ ${step.warningNote}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.id == "clean_wipe") sem.danger else sem.warning
                            )
                        }
                    }
                }
            }

            // Clean vs Dirty Flash toggle
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (plan.cleanFlashWipe) sem.dangerContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, if (plan.cleanFlashWipe) sem.danger.copy(alpha = 0.7f) else sem.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (plan.cleanFlashWipe) "Clean Flash (WIPE userdata + metadata)" else "Dirty Flash (Keep userdata & metadata)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (plan.cleanFlashWipe) sem.danger else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (plan.cleanFlashWipe) {
                                    "Runs erase:userdata and erase:metadata after flashing."
                                } else {
                                    "Data-safe default. First-time stock->GSI switches may need Recovery factory reset."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = plan.cleanFlashWipe,
                            onCheckedChange = onCleanFlashToggle,
                            colors = mtkSwitchColors(if (plan.cleanFlashWipe) sem.danger else MaterialTheme.colorScheme.primary),
                            modifier = Modifier.testTag("review_clean_flash_switch")
                        )
                    }

                    if (plan.cleanFlashWipe) {
                        OutlinedTextField(
                            value = wipeConfirmationText,
                            onValueChange = { wipeConfirmationText = it },
                            label = { Text("Type WIPE USERDATA to unlock") },
                            placeholder = { Text("WIPE USERDATA") },
                            singleLine = true,
                            isError = wipeConfirmationText.isNotEmpty() && !wipeConfirmed,
                            colors = mtkTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wipe_userdata_confirm_input")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text("Cancel")
                }
                val btnBg = if (plan.cleanFlashWipe) sem.danger else sem.blue
                Button(
                    onClick = onExecute,
                    enabled = wipeConfirmed,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnBg,
                        contentColor = contrastForeground(btnBg)
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("execute_install_plan_button")
                ) {
                    Icon(
                        imageVector = if (plan.cleanFlashWipe) Icons.Rounded.DeleteForever else Icons.Rounded.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (plan.cleanFlashWipe) "Wipe & Execute" else "Execute Plan",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun PlanExecutionCard(
    plan: InstallPlan,
    progress: TransferProgress?,
    isRunning: Boolean,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (isRunning) sem.blue.copy(alpha = 0.7f) else sem.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isRunning) "Executing: ${plan.title}" else "Last Run: ${plan.title}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    progress?.let { p ->
                        val pct = if (p.totalBytes > 0L) ((p.sentBytes * 100L) / p.totalBytes).toInt() else 0
                        Text(
                            text = "${p.phase} • $pct% (${formatByteSize(p.sentBytes)} / ${formatByteSize(p.totalBytes)})" +
                                if (p.speedMBps > 0.0) " • %.2f MB/s".format(p.speedMBps) else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = sem.blue
                        )
                    }
                }
                if (isRunning) {
                    TextButton(onClick = onCancel, modifier = Modifier.testTag("cancel_plan_button")) {
                        Icon(Icons.Rounded.Cancel, contentDescription = "Cancel", tint = sem.warning, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", color = sem.warning, fontWeight = FontWeight.Bold)
                    }
                } else {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss plan report")
                    }
                }
            }

            if (isRunning && progress != null && progress.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { (progress.sentBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = sem.blue,
                    trackColor = sem.blueContainer
                )
            }

            plan.steps.forEach { step ->
                val (icon, tint) = when (step.status) {
                    InstallStepStatus.DONE -> Icons.Rounded.CheckCircle to sem.ok
                    InstallStepStatus.RUNNING -> Icons.Rounded.HourglassTop to sem.blue
                    InstallStepStatus.FAILED -> Icons.Rounded.ErrorOutline to sem.danger
                    InstallStepStatus.CANCELLED -> Icons.Rounded.Cancel to sem.warning
                    InstallStepStatus.SKIPPED -> Icons.Rounded.Warning to sem.mutedText
                    InstallStepStatus.PENDING -> Icons.Rounded.HourglassTop to sem.mutedText
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (step.status == InstallStepStatus.PENDING) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!step.statusDetail.isNullOrBlank()) {
                            Text(
                                text = step.statusDetail,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = tint,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddLogicalActionDialog(
    defaultSlot: String,
    onAdd: (name: String, sizeBytes: Long, deleteInstead: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("product_$defaultSlot") }
    var sizeText by remember { mutableStateOf("0") }
    var deleteInstead by remember { mutableStateOf(false) }

    val sem = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = sem.textPrimary,
        textContentColor = sem.textPrimary,
        title = {
            Text("Logical Partition Action", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Partition name") },
                    singleLine = true,
                    colors = mtkTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Delete instead of resize", style = MaterialTheme.typography.bodySmall, color = sem.textPrimary)
                    Switch(
                        checked = deleteInstead,
                        onCheckedChange = { deleteInstead = it },
                        colors = mtkSwitchColors()
                    )
                }
                if (!deleteInstead) {
                    OutlinedTextField(
                        value = sizeText,
                        onValueChange = { sizeText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("New size in bytes (0 to shrink)") },
                        singleLine = true,
                        colors = mtkTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onAdd(trimmed, sizeText.toLongOrNull() ?: 0L, deleteInstead)
                    }
                    onDismiss()
                }
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
