package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.core.terminal.QuickSnippet
import com.example.core.terminal.QuickSnippets
import com.example.core.terminal.SnippetMode
import com.example.ui.components.GlassAlertDialog as AlertDialog
import com.example.ui.components.GlassSurface as Surface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkTextFieldColors

/**
 * Horizontally scrollable Custom Quick Snippets (`+`) row sitting above Console's command bar.
 * - Matches active device mode + `ANY` at the front; dims other-mode chips subtly.
 * - Tap chip -> runs immediately (with destructive-verb confirm dialog when needed).
 * - Long-press chip -> Edit / Copy to input / Delete sheet.
 * - Tap `+` -> compact LiquidBottomSheet to add a snippet with optional immediate run.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QuickSnippetsRow(
    snippets: List<QuickSnippet>,
    deviceMode: DeviceMode,
    enabled: Boolean,
    onRunCommand: (String) -> Unit,
    onCopyToInput: (String) -> Unit,
    onSaveSnippet: (QuickSnippet) -> Unit,
    onDeleteSnippet: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val (matching, others) = remember(snippets, deviceMode) {
        QuickSnippets.partitionForMode(snippets, deviceMode)
    }

    var editingSnippet by remember { mutableStateOf<QuickSnippet?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var longPressedSnippet by remember { mutableStateOf<QuickSnippet?>(null) }
    var pendingDestructive by remember { mutableStateOf<QuickSnippet?>(null) }

    fun triggerRun(snippet: QuickSnippet) {
        if (QuickSnippets.isDestructiveCommand(snippet.command)) {
            pendingDestructive = snippet
        } else {
            onRunCommand(snippet.command)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // `+` Add Snippet chip
        Surface(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    onClick = {
                        editingSnippet = null
                        showEditorSheet = true
                    }
                )
                .testTag("quick_snippet_add_button"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add quick snippet",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Matching mode + ANY chips first (highlighted)
        matching.forEach { snippet ->
            val accent = when (snippet.mode) {
                SnippetMode.FASTBOOT -> sem.blue
                SnippetMode.ADB -> sem.okTeal
                SnippetMode.MTK -> sem.warning
                SnippetMode.ANY -> MaterialTheme.colorScheme.primary
            }
            SnippetChip(
                snippet = snippet,
                accent = accent,
                dimmed = false,
                enabled = enabled,
                onClick = { triggerRun(snippet) },
                onLongClick = { longPressedSnippet = snippet }
            )
        }

        // Other-mode chips dimmed so users don't fire wrong-protocol commands accidentally
        others.forEach { snippet ->
            SnippetChip(
                snippet = snippet,
                accent = sem.mutedText,
                dimmed = true,
                enabled = enabled,
                onClick = { triggerRun(snippet) },
                onLongClick = { longPressedSnippet = snippet }
            )
        }
    }

    // Add / Edit Snippet LiquidBottomSheet
    if (showEditorSheet) {
        val existing = editingSnippet
        var labelText by remember(existing?.id) { mutableStateOf(existing?.label.orEmpty()) }
        var commandText by remember(existing?.id) { mutableStateOf(existing?.command.orEmpty()) }
        val defaultModeIdx = existing?.mode?.ordinal ?: when {
            deviceMode.isFastbootFamily -> SnippetMode.FASTBOOT.ordinal
            deviceMode.isAdbFamily -> SnippetMode.ADB.ordinal
            deviceMode.isMtkMode -> SnippetMode.MTK.ordinal
            else -> SnippetMode.ANY.ordinal
        }
        var selectedModeIdx by remember(existing?.id) { mutableIntStateOf(defaultModeIdx) }
        var runImmediately by remember(existing?.id) { mutableStateOf(false) }

        LiquidBottomSheet(onDismissRequest = { showEditorSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (existing == null) "New Snippet" else "Edit Snippet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = sem.textPrimary
                )
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text("Label") },
                    singleLine = true,
                    colors = mtkTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("snippet_label_input")
                )
                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    label = { Text("Command") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    colors = mtkTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("snippet_command_input")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Mode", style = MaterialTheme.typography.labelMedium, color = sem.textSecondary)
                    LiquidSegmentedSwitch(
                        labels = SnippetMode.entries.map { it.label },
                        selectedIndex = selectedModeIdx,
                        onSelectIndex = { selectedModeIdx = it },
                        testTagPrefix = "snippet_mode"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Run immediately",
                        style = MaterialTheme.typography.bodyMedium,
                        color = sem.textPrimary
                    )
                    LiquidSwitch(
                        checked = runImmediately,
                        onCheckedChange = { runImmediately = it },
                        modifier = Modifier.testTag("snippet_run_immediately_switch")
                    )
                }
                val canSave = labelText.isNotBlank() && commandText.isNotBlank()
                Button(
                    onClick = {
                        val saved = if (existing != null) {
                            existing.copy(
                                label = labelText.trim(),
                                command = commandText.trim(),
                                mode = SnippetMode.entries[selectedModeIdx]
                            )
                        } else {
                            QuickSnippet(
                                label = labelText.trim(),
                                command = commandText.trim(),
                                mode = SnippetMode.entries[selectedModeIdx]
                            )
                        }
                        onSaveSnippet(saved)
                        showEditorSheet = false
                        if (runImmediately && enabled) {
                            triggerRun(saved)
                        }
                    },
                    enabled = canSave,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = contrastForeground(MaterialTheme.colorScheme.primary)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("snippet_save_button")
                ) {
                    Text(if (runImmediately) "Save & Run" else "Save Snippet", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Long-press actions sheet: Edit / Copy to input / Delete
    longPressedSnippet?.let { target ->
        LiquidBottomSheet(onDismissRequest = { longPressedSnippet = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = target.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = sem.textPrimary
                )
                Text(
                    text = "${target.mode.label} · ${target.command}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = sem.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(
                    onClick = {
                        longPressedSnippet = null
                        editingSnippet = target
                        showEditorSheet = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("snippet_action_edit")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Edit")
                }
                OutlinedButton(
                    onClick = {
                        longPressedSnippet = null
                        onCopyToInput(target.command)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("snippet_action_copy")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Copy to input")
                }
                OutlinedButton(
                    onClick = {
                        longPressedSnippet = null
                        onDeleteSnippet(target.id)
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("snippet_action_delete")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = sem.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Delete", color = sem.danger)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Confirm destructive snippet verbs before running
    pendingDestructive?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDestructive = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = sem.danger,
            textContentColor = sem.textPrimary,
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = sem.danger) },
            title = { Text("Confirm Command") },
            text = {
                Text(
                    text = "Run potentially destructive command?\n\n${target.command}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = sem.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDestructive = null
                        onRunCommand(target.command)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = sem.danger,
                        contentColor = contrastForeground(sem.danger)
                    )
                ) {
                    Text("Run", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDestructive = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SnippetChip(
    snippet: QuickSnippet,
    accent: androidx.compose.ui.graphics.Color,
    dimmed: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .alpha(if (dimmed) 0.45f else 1f)
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("quick_snippet_${snippet.id}"),
        shape = RoundedCornerShape(18.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled && !dimmed) 0.48f else 0.22f))
    ) {
        Text(
            text = snippet.label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            color = if (enabled && !dimmed) sem.textPrimary else sem.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}
