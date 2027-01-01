package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.GlassSurface as Surface
import com.example.ui.theme.LocalTelemetryColors

private data class DataFileRow(
    val id: String,
    val title: String,
    val status: String,
    val statusColor: Color,
    val onImport: () -> Unit,
    val onExport: (() -> Unit)? = null,
    val onClear: (() -> Unit)? = null,
    val confirmClear: Boolean = true
)

/** Every user-supplied data file in one compact list: name, status, import, and an overflow menu. */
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
    chipBuiltInCount: Int,
    chipCustomCount: Int,
    onImportChipProfiles: () -> Unit,
    onExportChipProfiles: () -> Unit,
    onClearChipProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    var showInfo by remember { mutableStateOf(false) }
    var pendingClear by remember { mutableStateOf<DataFileRow?>(null) }

    fun tone(loaded: Boolean) = if (loaded) sem.okTeal else sem.textSecondary

    val rows = listOf(
        DataFileRow("chip_profiles", "chip_profiles.json", "$chipBuiltInCount built-in • $chipCustomCount imported",
            tone(chipCustomCount > 0), onImportChipProfiles, onExportChipProfiles,
            onClearChipProfiles.takeIf { chipCustomCount > 0 }, confirmClear = false),
        DataFileRow("legacy_da", "legacy_da_map.json", legacyDaStatus,
            if (legacyDaConfigured) sem.okTeal else sem.warning, onImportLegacyDaMap,
            onClear = onClearLegacyDaMap.takeIf { legacyDaConfigured }),
        DataFileRow("mtk_errors", "mtk_errors.json", "$errorCatalogBuiltIn built-in • $errorCatalogCount imported",
            tone(errorCatalogCount > 0), onImportErrorCatalog,
            onClear = onClearErrorCatalog.takeIf { errorCatalogCount > 0 }),
        DataFileRow("sla_keys", "sla_keys.json",
            if (slaKeyringCount == 0) "No keys imported" else "$slaKeyringCount key(s)",
            tone(slaKeyringCount > 0), onImportSlaKeyring,
            onClear = onClearSlaKeyring.takeIf { slaKeyringCount > 0 }),
        DataFileRow("emi_folder", "Preloader / EMI folder",
            if (preloaderIndexCount == 0) "Not indexed" else "$preloaderIndexCount file(s) indexed",
            tone(preloaderIndexCount > 0), onPickPreloaderFolder,
            onClear = onClearPreloaderIndex.takeIf { preloaderIndexCount > 0 })
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Data files", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    color = sem.textPrimary, modifier = Modifier.weight(1f))
                IconButton(onClick = { showInfo = !showInfo }) {
                    Icon(Icons.Rounded.Info, "About chip profiles", tint = sem.textSecondary)
                }
            }
            if (showInfo) {
                Text("Import chip_profiles.json entries (e.g. from mtkclient brom_config.py) for any MediaTek SoC. " +
                    "Unknown SoCs read DA addresses strictly from the DA header.",
                    style = MaterialTheme.typography.bodySmall, color = sem.textSecondary,
                    modifier = Modifier.padding(end = 10.dp, bottom = 8.dp))
            }
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(color = sem.cardBorder)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.title, style = MaterialTheme.typography.labelLarge, color = sem.textPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(row.status, style = MaterialTheme.typography.labelSmall, color = row.statusColor)
                    }
                    IconButton(onClick = row.onImport, modifier = Modifier.testTag("settings_import_${row.id}")) {
                        Icon(
                            if (row.id == "emi_folder") Icons.Rounded.FolderOpen else Icons.Rounded.UploadFile,
                            "Import ${row.title}", tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    // The slot stays even when empty so the import icons line up
                    Box(modifier = Modifier.size(48.dp)) {
                        if (row.onExport != null || row.onClear != null) {
                            var open by remember { mutableStateOf(false) }
                            IconButton(onClick = { open = true }, modifier = Modifier.testTag("settings_more_${row.id}")) {
                                Icon(Icons.Rounded.MoreVert, "More for ${row.title}", tint = sem.textSecondary)
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                row.onExport?.let { export ->
                                    DropdownMenuItem(
                                        text = { Text("Export") },
                                        onClick = { open = false; export() },
                                        modifier = Modifier.testTag("settings_export_${row.id}")
                                    )
                                }
                                row.onClear?.let { clear ->
                                    DropdownMenuItem(
                                        text = { Text("Clear", color = sem.warning) },
                                        onClick = { open = false; if (row.confirmClear) pendingClear = row else clear() },
                                        modifier = Modifier.testTag("settings_clear_${row.id}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingClear?.let { row ->
        GlassAlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("Clear ${row.title}?") },
            text = { Text("This removes the imported data from the app.") },
            confirmButton = {
                TextButton(onClick = { pendingClear = null; row.onClear?.invoke() }) {
                    Text("Clear", color = sem.warning)
                }
            },
            dismissButton = { TextButton(onClick = { pendingClear = null }) { Text("Cancel") } }
        )
    }
}
