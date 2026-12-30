package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Key
import com.example.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.mtk.ManualHexSlaSigner
import com.example.core.mtk.SlaChallengeContext
import com.example.ui.theme.LocalTelemetryColors

/**
 * Offline manual hex/file SLA challenge-response dialog.
 * Cancelling invokes [onCancel] which must emit `MtkError.UserCancelled("SLA_CHALLENGE")`.
 */
@Composable
fun SlaChallengeDialog(
    context: SlaChallengeContext,
    onSubmitSignedBytes: (ByteArray) -> Unit,
    onExportChallengeBin: (SlaChallengeContext) -> Unit,
    onPickSignedBinFile: () -> Unit,
    onCancel: () -> Unit,
    externalError: String? = null
) {
    val sem = LocalTelemetryColors.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var hexInput by remember(context) { mutableStateOf("") }
    var localError by remember(context, externalError) { mutableStateOf(externalError) }
    var copiedNotice by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = sem.warning
            )
        },
        title = {
            Text(
                text = "SLA Challenge • ${context.stage.label}",
                color = sem.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = sem.surfaceElevated,
                    border = BorderStroke(1.dp, sem.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "HW_CODE: ${context.hwCodeHex.ifBlank { "Unknown" }} • Nonce: ${context.challengeBytes.size}B",
                            style = MaterialTheme.typography.labelMedium,
                            color = sem.textPrimary
                        )
                        if (context.meIdHex.isNotBlank()) {
                            Text(
                                text = "ME_ID: ${context.meIdHex}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = sem.textSecondary
                            )
                        }
                        if (context.socIdHex.isNotBlank()) {
                            Text(
                                text = "SOC_ID: ${context.socIdHex}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = sem.textSecondary
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = context.challengeHex.chunked(32).joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = sem.brom
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(android.content.ClipData.newPlainText("SLA challenge", context.challengeHex)))
                            }
                            copiedNotice = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sla_copy_nonce_btn")
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (copiedNotice) "Copied" else "Copy Hex")
                    }
                    OutlinedButton(
                        onClick = { onExportChallengeBin(context) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sla_export_bin_btn")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Export .bin")
                    }
                }

                OutlinedTextField(
                    value = hexInput,
                    onValueChange = {
                        hexInput = it
                        localError = null
                    },
                    label = {
                        val expectedLabel = context.expectedResponseLength?.let { " ($it bytes)" }.orEmpty()
                        Text("Paste signed SLA hex$expectedLabel")
                    },
                    minLines = 2,
                    maxLines = 4,
                    isError = localError != null,
                    supportingText = {
                        if (localError != null) {
                            Text(localError!!, color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("Spaces, colons, and 0x prefixes are ignored.", color = sem.textSecondary)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sla_hex_input")
                )

                OutlinedButton(
                    onClick = onPickSignedBinFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sla_pick_bin_btn")
                ) {
                    Icon(Icons.Outlined.FileOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Load Signed Response (.bin)")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = ManualHexSlaSigner.parseAndValidateHex(
                        rawInput = hexInput,
                        expectedLength = context.expectedResponseLength
                    )
                    parsed.fold(
                        onSuccess = { bytes -> onSubmitSignedBytes(bytes) },
                        onFailure = { err -> localError = err.message ?: "Invalid hex response." }
                    )
                },
                modifier = Modifier.testTag("sla_submit_btn")
            ) {
                Text("Submit Signature")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("sla_cancel_btn")
            ) {
                Text("Cancel")
            }
        }
    )
}
