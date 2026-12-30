package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.mtk.DaProtocolType
import com.example.core.mtk.XFlashCommandMap
import com.example.core.mtk.XmlV6Schema
import com.example.ui.theme.LocalTelemetryColors

/**
 * Interactive Protocol Schema Inspector for both V5 XFlash opcode maps and V6 XML templates.
 * Shows exact configured vs UNSET slots so users always know what commands are safe to send.
 */
@Composable
fun ProtocolSchemaCard(
    xflashMap: XFlashCommandMap,
    xmlV6Schema: XmlV6Schema,
    activeProtocol: DaProtocolType,
    onImportXFlashJsonClick: () -> Unit,
    onExportXFlashTemplate: () -> Unit,
    onResetXFlashMap: () -> Unit,
    onImportXmlSchemaClick: () -> Unit,
    onExportXmlTemplate: () -> Unit,
    onResetXmlSchema: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    var selectedTab by remember(activeProtocol) {
        mutableIntStateOf(if (activeProtocol == DaProtocolType.V6_XML) 1 else 0)
    }
    var expanded by remember { mutableStateOf(false) }

    val (configured, total) = if (selectedTab == 0) xflashMap.configuredCount() else xmlV6Schema.configuredCount()
    val entries = if (selectedTab == 0) xflashMap.configuredEntries() else xmlV6Schema.configuredEntries()

    MtkSurfaceCard(
        modifier = modifier.fillMaxWidth(),
        borderColor = sem.cardBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = sem.brom
                    )
                    Column {
                        Text(
                            text = "Protocol Schema Inspector",
                            style = MaterialTheme.typography.titleSmall,
                            color = sem.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$configured / $total slots configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.textSecondary
                        )
                    }
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("schema_toggle_expand_btn")
                ) {
                    Text(if (expanded) "Hide" else "Inspect")
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("schema_tab_v5")
                ) {
                    Text("V5 XFlash")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("schema_tab_v6")
                ) {
                    Text("V6 XML")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = if (selectedTab == 0) onImportXFlashJsonClick else onImportXmlSchemaClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("schema_import_btn")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Import", maxLines = 1)
                }
                OutlinedButton(
                    onClick = if (selectedTab == 0) onExportXFlashTemplate else onExportXmlTemplate,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("schema_export_btn")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Template", maxLines = 1)
                }
                TextButton(
                    onClick = if (selectedTab == 0) onResetXFlashMap else onResetXmlSchema,
                    colors = ButtonDefaults.textButtonColors(contentColor = sem.warning),
                    modifier = Modifier.testTag("schema_reset_btn")
                ) {
                    Icon(Icons.Outlined.Clear, contentDescription = "Reset custom schema")
                }
            }

            AnimatedVisibility(visible = expanded) {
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
                        entries.forEach { (key, value) ->
                            val isUnset = value == "UNSET"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = sem.textPrimary
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (isUnset) sem.warning else sem.okTeal
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Unset entries are blocked locally and never transmitted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.textSecondary
                        )
                    }
                }
            }
        }
    }
}
