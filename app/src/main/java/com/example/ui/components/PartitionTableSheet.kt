package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.formatByteSize
import com.example.core.mtk.PartitionRiskTier
import com.example.core.mtk.PartitionTableReport
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartitionTableSheet(
    report: PartitionTableReport,
    onDismiss: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.testTag("partition_table_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = report.format.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary
                    )
                    Text(
                        text = "${report.sourceLabel} • sector ${report.sectorSizeBytes}B • ${report.partitions.size} partitions",
                        style = MaterialTheme.typography.labelSmall,
                        color = sem.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("partition_sheet_close")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close partition table", tint = sem.textSecondary)
                }
            }

            if (report.headerCrcValid != null || report.entriesCrcValid != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.headerCrcValid?.let { ok ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (ok) sem.okTeal.copy(alpha = 0.14f) else sem.danger.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, if (ok) sem.okTeal.copy(alpha = 0.45f) else sem.danger.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "Header CRC: ${if (ok) "OK" else "FAIL"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ok) sem.okTeal else sem.danger,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    report.entriesCrcValid?.let { ok ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (ok) sem.okTeal.copy(alpha = 0.14f) else sem.danger.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, if (ok) sem.okTeal.copy(alpha = 0.45f) else sem.danger.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "Array CRC: ${if (ok) "OK" else "FAIL"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ok) sem.okTeal else sem.danger,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            report.unsupportedReason?.let { reason ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.warning.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.textPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            report.warnings.forEach { warn ->
                Text(
                    text = "⚠ $warn",
                    style = MaterialTheme.typography.labelSmall,
                    color = sem.warning
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { copyToClipboard(context, "partition_table.csv", report.toCsv()) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("partition_export_csv")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("CSV")
                }
                OutlinedButton(
                    onClick = { copyToClipboard(context, "partition_table.json", report.toJson()) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("partition_export_json")
                ) {
                    Text("JSON")
                }
                OutlinedButton(
                    onClick = { copyToClipboard(context, "partition_table.txt", report.toReadableText()) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("partition_export_text")
                ) {
                    Text("Text")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(report.partitions, key = { "${it.index}_${it.name}_${it.startLba}" }) { part ->
                    val tierColor = when (part.riskTier) {
                        PartitionRiskTier.RED -> sem.danger
                        PartitionRiskTier.YELLOW -> sem.warning
                        PartitionRiskTier.GREEN -> sem.okTeal
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = sem.surfaceElevated,
                        border = BorderStroke(1.dp, if (part.riskTier == PartitionRiskTier.RED) sem.danger.copy(alpha = 0.45f) else sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "#${part.index} ${part.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "LBA ${part.startLba}..${part.endLba} • ${formatByteSize(part.byteLength)} (${part.sourceTable})",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = sem.textSecondary
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = tierColor.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = part.riskTier.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tierColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label to clipboard", Toast.LENGTH_SHORT).show()
}
