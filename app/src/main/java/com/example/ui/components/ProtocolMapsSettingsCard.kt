package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalTelemetryColors

data class ReferenceMapStatusItem(
    val id: String,
    val title: String,
    val statusText: String,
    val hasCustomData: Boolean,
    val onImport: () -> Unit,
    val onClear: (() -> Unit)? = null
)

/**
 * Compact "Protocol & Reference Maps (JSON)" card for SettingsScreen.
 * Shows live counts/status and Import/Clear actions for user-supplied schemas and keyrings.
 */
@Composable
fun ProtocolMapsSettingsCard(
    legacyDaStatus: String,
    legacyDaConfigured: Boolean,
    errorCatalogCount: Int,
    errorCatalogBuiltIn: Int,
    slaKeyringCount: Int,
    preloaderIndexCount: Int,
    onImportLegacyDaMap: () -> Unit,
    onClearLegacyDaMap: () -> Unit,
    onImportErrorCatalog: () -> Unit,
    onClearErrorCatalog: () -> Unit,
    onImportSlaKeyring: () -> Unit,
    onClearSlaKeyring: () -> Unit,
    onPickPreloaderFolder: () -> Unit,
    onClearPreloaderIndex: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val rows = listOf(
        ReferenceMapStatusItem(
            id = "legacy_da",
            title = "legacy_da_map.json",
            statusText = legacyDaStatus,
            hasCustomData = legacyDaConfigured,
            onImport = onImportLegacyDaMap,
            onClear = if (legacyDaConfigured) onClearLegacyDaMap else null
        ),
        ReferenceMapStatusItem(
            id = "mtk_errors",
            title = "mtk_errors.json",
            statusText = "$errorCatalogBuiltIn built-in • $errorCatalogCount imported",
            hasCustomData = errorCatalogCount > 0,
            onImport = onImportErrorCatalog,
            onClear = if (errorCatalogCount > 0) onClearErrorCatalog else null
        ),
        ReferenceMapStatusItem(
            id = "sla_keys",
            title = "sla_keys.json (App-Private)",
            statusText = if (slaKeyringCount == 0) "0 keys (none bundled)" else "$slaKeyringCount imported key(s)",
            hasCustomData = slaKeyringCount > 0,
            onImport = onImportSlaKeyring,
            onClear = if (slaKeyringCount > 0) onClearSlaKeyring else null
        ),
        ReferenceMapStatusItem(
            id = "emi_folder",
            title = "Preloader / EMI Folder",
            statusText = if (preloaderIndexCount == 0) "Not indexed" else "$preloaderIndexCount file(s) indexed",
            hasCustomData = preloaderIndexCount > 0,
            onImport = onPickPreloaderFolder,
            onClear = if (preloaderIndexCount > 0) onClearPreloaderIndex else null
        )
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Protocol & Reference Maps (JSON)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = sem.textPrimary
            )
            Text(
                text = "No vendor keys, unverified opcodes, or proprietary preloaders are bundled. Import verified JSON maps or index your own folder locally.",
                style = MaterialTheme.typography.labelSmall,
                color = sem.textSecondary
            )

            rows.forEach { item ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.surfaceElevated,
                    border = BorderStroke(1.dp, sem.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = sem.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = item.statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.hasCustomData) sem.okTeal else sem.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = item.onImport,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_import_${item.id}")
                            ) {
                                Text(if (item.id == "emi_folder") "Index Folder" else "Import JSON", maxLines = 1)
                            }
                            if (item.onClear != null) {
                                OutlinedButton(
                                    onClick = item.onClear,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("settings_clear_${item.id}")
                                ) {
                                    Text("Clear", color = sem.warning, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
