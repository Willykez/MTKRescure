package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.AttemptStatus
import com.example.core.model.AttemptSummary
import com.example.core.model.DeviceMode
import com.example.core.model.MtkError
import com.example.core.model.OperationState
import com.example.core.model.formatByteSize
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.mtk.ParsedLogResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.AuthPromptState
import com.example.ui.viewmodel.PendingDaActionModal
import com.example.ui.viewmodel.PreFlashConfirmModalState
import com.example.ui.viewmodel.ProtectedPartitionModalState

@Composable
fun TelemetryCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (title != null || trailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (title != null) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (trailing != null) trailing()
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun ModeBadge(
    mode: DeviceMode,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val (bg, fg) = when (mode) {
        DeviceMode.BROM -> sem.bromContainer to sem.brom
        DeviceMode.PRELOADER -> sem.warningContainer to sem.warning
        DeviceMode.FASTBOOT -> sem.okContainer to sem.ok
        DeviceMode.FASTBOOTD -> sem.cancelContainer to sem.cancel
        DeviceMode.UNKNOWN_USB -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        DeviceMode.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val animBg by animateColorAsState(bg, label = "mode_bg")
    val animFg by animateColorAsState(fg, label = "mode_fg")

    val pulse = rememberInfiniteTransition(label = "pulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "dot_alpha"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(animBg)
            .border(1.dp, animFg.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .alpha(if (mode != DeviceMode.DISCONNECTED && isConnected) dotAlpha else 1f)
                .clip(CircleShape)
                .background(animFg)
        )
        Text(
            text = mode.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = animFg
        )
    }
}

@Composable
fun OfflineTestBanner(modifier: Modifier = Modifier) {
    val sem = LocalTelemetryColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("offline_test_banner"),
        shape = RoundedCornerShape(8.dp),
        color = sem.warningContainer,
        border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BugReport,
                contentDescription = "Offline log test mode active",
                tint = sem.warning,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "OFFLINE LOG TEST — NO USB DEVICE",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = sem.warning
            )
        }
    }
}

@Composable
fun TelemetryKeyValue(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StatusChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeContainer: Color,
    modifier: Modifier = Modifier
) {
    val bg = if (active) activeContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = if (active) 0.55f else 0.25f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(fg)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun FinalAttemptBanner(
    summary: AttemptSummary?,
    frozenTransferNote: String? = null,
    modifier: Modifier = Modifier
) {
    if (summary == null) return
    val sem = LocalTelemetryColors.current
    val (bg, fg, icon, heading) = when (summary.status) {
        AttemptStatus.OK -> Quad(sem.okContainer, sem.ok, Icons.Rounded.CheckCircle, "Operation Successful")
        AttemptStatus.CANCELLED -> Quad(sem.warningContainer, sem.warning, Icons.Rounded.WarningAmber, "CANCELLED • ${summary.stage}")
        AttemptStatus.BLOCKED_AUTH -> Quad(sem.authBlockedContainer, sem.authBlocked, Icons.Rounded.Security, "BLOCKED • ${summary.title}")
        AttemptStatus.ERROR -> Quad(sem.dangerContainer, sem.danger, Icons.Rounded.ErrorOutline, "ERROR • ${summary.title}")
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("final_attempt_banner"),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = summary.status.label,
                tint = fg,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = summary.timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = summary.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val metricsParts = buildList {
                    summary.durationMs?.let { d ->
                        add("Duration: %.2fs".format(d / 1000.0))
                    }
                    summary.firstTxLatencyMs?.let { l ->
                        add("1st TX: ${l}ms")
                    }
                }
                if (metricsParts.isNotEmpty()) {
                    Text(
                        text = metricsParts.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = fg
                    )
                }
                if (!frozenTransferNote.isNullOrBlank()) {
                    Text(
                        text = frozenTransferNote,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = sem.warning
                    )
                }
                Text(
                    text = "Code: ${summary.code} • Stage: ${summary.stage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun OperationStatusBanner(
    state: OperationState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    when (state) {
        OperationState.Idle -> Unit
        is OperationState.Running -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append("stage=${state.stage}")
                                    if (state.detail.isNotBlank()) append(" • ${state.detail}")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("banner_cancel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = stringResource(R.string.action_cancel),
                                tint = sem.warning,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Stop / Cancel",
                                color = sem.warning
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    if (state.progress != null) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }
        is OperationState.Success -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = sem.okContainer,
                border = BorderStroke(1.dp, sem.ok.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = sem.ok,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "OK • ${state.stage}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = sem.ok
                        )
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.ok
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss status",
                            tint = sem.ok,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        is OperationState.Failed -> {
            val (bg, fg, icon) = when (state.error.status) {
                AttemptStatus.CANCELLED -> Triple(sem.warningContainer, sem.warning, Icons.Rounded.Cancel)
                AttemptStatus.BLOCKED_AUTH -> Triple(sem.cancelContainer, sem.cancel, Icons.Rounded.Security)
                else -> Triple(sem.dangerContainer, sem.danger, Icons.Rounded.ErrorOutline)
            }
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = bg,
                border = BorderStroke(1.dp, fg.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = state.error.status.label,
                        tint = fg,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${state.error.status.label} • ${state.error.code} (${state.error.stage})",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                        Text(
                            text = state.error.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Next: ${state.error.nextStep}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss error",
                            tint = fg,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DaActionAuthDialog(
    modal: PendingDaActionModal?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    if (modal == null) return
    val sem = LocalTelemetryColors.current
    val cfg = modal.targetConfig
    val isPreloader = modal.modeBadge.startsWith("PRELOADER")

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = if (cfg?.slaEnabled == true || cfg?.daaEnabled == true) sem.warning else sem.brom
            )
        },
        title = {
            Text(
                text = "Authorize ${modal.action.label}",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isPreloader) sem.warningContainer else sem.bromContainer,
                        border = BorderStroke(
                            1.dp,
                            (if (isPreloader) sem.warning else sem.brom).copy(alpha = 0.6f)
                        )
                    ) {
                        Text(
                            text = modal.modeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (isPreloader) sem.warning else sem.brom,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = "HW_CODE: ${modal.hwCodeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusChip(
                        label = "SBC: ${when (cfg?.sbcEnabled) { true -> "ON"; false -> "OFF"; null -> "—" }}",
                        active = cfg?.sbcEnabled == true,
                        activeColor = sem.warning,
                        activeContainer = sem.warningContainer
                    )
                    StatusChip(
                        label = "SLA: ${when (cfg?.slaEnabled) { true -> "ON"; false -> "OFF"; null -> "—" }}",
                        active = cfg?.slaEnabled == true,
                        activeColor = sem.danger,
                        activeContainer = sem.dangerContainer
                    )
                    StatusChip(
                        label = "DAA: ${when (cfg?.daaEnabled) { true -> "ON"; false -> "OFF"; null -> "—" }}",
                        active = cfg?.daaEnabled == true,
                        activeColor = sem.warning,
                        activeContainer = sem.warningContainer
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TelemetryKeyValue("DA File", modal.daFileName ?: "None selected")
                TelemetryKeyValue("DA Size", modal.daFileSizeText)
                TelemetryKeyValue("DA Format", modal.daVersionText)
                TelemetryKeyValue(
                    label = "Auth Status",
                    value = modal.authStatusText,
                    valueColor = if (modal.authStatusText.startsWith("No ")) sem.warning else sem.ok
                )
                TelemetryKeyValue("Params", modal.lengthSummary)

                Text(
                    text = "Cancel immediately aborts and records USER_CANCELLED without invoking any signer or upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("da_auth_proceed_button")
            ) {
                Text("Proceed")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.testTag("da_auth_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel), color = sem.warning)
            }
        }
    )
}

@Composable
fun AuthRequiredDialog(
    state: AuthPromptState,
    onPickAuthFile: () -> Unit,
    onCancel: () -> Unit
) {
    if (!state.visible) return
    val sem = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = sem.cancel
            )
        },
        title = {
            Text(
                text = state.error?.title ?: stringResource(R.string.msg_auth_dialog_title),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${state.error?.code ?: "MISSING_AUTH_FILE"} • ${state.error?.stage ?: "AUTH_PROMPT"}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = sem.cancel
                )
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium
                )
                state.error?.nextStep?.let { next ->
                    Text(
                        text = "Next: $next",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.msg_no_auth_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onPickAuthFile,
                modifier = Modifier.testTag("auth_dialog_pick_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Select .auth")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.testTag("auth_dialog_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel), color = sem.warning)
            }
        }
    )
}

@Composable
fun ProtectedPartitionDialog(
    modal: ProtectedPartitionModalState?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (modal == null) return
    val sem = LocalTelemetryColors.current
    var typed by remember(modal.partition) { mutableStateOf("") }
    val matched = typed.trim().equals(modal.partition, ignoreCase = false)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = sem.danger
            )
        },
        title = {
            Text(
                text = "Protected Partition",
                color = sem.danger,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = sem.dangerContainer,
                    border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = sem.danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.msg_protected_partition_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text(
                    text = "Type exact partition name \"${modal.partition}\" to unlock ${modal.actionLabel}:",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = modal.partition,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                    },
                    textStyle = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("protected_partition_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = matched,
                colors = ButtonDefaults.buttonColors(
                    containerColor = sem.danger,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("protected_partition_confirm_button")
            ) {
                Text(modal.actionLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("protected_partition_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun PreFlashConfirmDialog(
    modal: PreFlashConfirmModalState?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (modal == null) return
    val sem = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = sem.ok
            )
        },
        title = {
            Text(
                text = "Confirm Fastboot Flash",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = sem.consoleBg,
                    border = BorderStroke(1.dp, sem.brom.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "EXACT COMMANDS TO SEND",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = modal.downloadCommand,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = sem.brom
                        )
                        Text(
                            text = modal.flashCommand,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = sem.ok
                        )
                    }
                }
                TelemetryKeyValue("Image", modal.fileName)
                TelemetryKeyValue("Size / Format", "${formatByteSize(modal.fileSize)} • ${modal.formatLabel}")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = sem.okContainer,
                    border = BorderStroke(1.dp, sem.ok.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = sem.ok,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "userdata / metadata / preloader untouched (also md_udc & persist remain locked).",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.ok
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_flash_execute_button")
            ) {
                Text("Run ${modal.flashCommand}")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("confirm_flash_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParsedLogPreviewCard(
    result: ParsedLogResult,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier,
        title = "Offline Parser Result",
        icon = Icons.Rounded.BugReport,
        accentColor = sem.warning,
        borderColor = sem.warning.copy(alpha = 0.55f),
        trailing = {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = sem.warningContainer,
                border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f))
            ) {
                Text(
                    text = result.sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = sem.warning,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    ) {
        TelemetryKeyValue("Matched Lines", result.matchedLines.toString())
        TelemetryKeyValue("VID:PID / Mode", "${result.vidPid ?: "—"} / ${result.detectedMode?.label ?: "—"}")
        TelemetryKeyValue(
            "HW_CODE",
            result.hwCode?.let { code ->
                val profileName = result.chipProfile?.name?.let { " ($it)" } ?: ""
                "${code.toHex16()}$profileName"
            } ?: "—",
            valueColor = if (result.hwCode != null) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
        )
        TelemetryKeyValue(
            "SUB / HW / SW",
            "${result.hwSubCode?.toHex16() ?: "—"} / ${result.hwVer?.toHex16() ?: "—"} / ${result.swVer?.toHex16() ?: "—"}"
        )
        TelemetryKeyValue(
            "TARGET_CONFIG",
            result.targetConfig?.raw?.toHex32() ?: "—"
        )
        result.targetConfig?.let { cfg ->
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusChip(
                    label = "SBC: ${if (cfg.sbcEnabled) "ON" else "OFF"}",
                    active = cfg.sbcEnabled,
                    activeColor = sem.warning,
                    activeContainer = sem.warningContainer
                )
                StatusChip(
                    label = "SLA: ${if (cfg.slaEnabled) "ON" else "OFF"}",
                    active = cfg.slaEnabled,
                    activeColor = sem.danger,
                    activeContainer = sem.dangerContainer
                )
                StatusChip(
                    label = "DAA: ${if (cfg.daaEnabled) "ON" else "OFF"}",
                    active = cfg.daaEnabled,
                    activeColor = sem.warning,
                    activeContainer = sem.warningContainer
                )
            }
        }
        if (result.detectedErrorHints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Hints: ${result.detectedErrorHints.joinToString(" • ")}",
                style = MaterialTheme.typography.bodySmall,
                color = sem.danger
            )
        }
        Text(
            text = "Decoded strictly from pasted text. Live USB state is unchanged.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    visible: Boolean,
    useDynamicColor: Boolean,
    testModeEnabled: Boolean,
    pastedLogInput: String,
    parsedLogResult: ParsedLogResult?,
    onToggleDynamicColor: () -> Unit,
    onToggleTestMode: (Boolean) -> Unit,
    onPastedLogChange: (String) -> Unit,
    onLoadSampleLog: () -> Unit,
    onParseLog: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val sem = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Settings & Diagnostics",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Appearance: Dynamic Color
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ColorLens,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.label_dynamic_color),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Use Material You wallpaper palette on Android 12+",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = useDynamicColor,
                        onCheckedChange = { onToggleDynamicColor() },
                        modifier = Modifier.testTag("settings_dynamic_color_switch")
                    )
                }
            }

            // Opt-in Offline Log Parser Test Mode
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (testModeEnabled) sem.warning.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BugReport,
                                contentDescription = null,
                                tint = if (testModeEnabled) sem.warning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column {
                                Text(
                                    text = "Test Mode: Parse Pasted Log",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "OFF by default • In-memory only • Never simulates USB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = testModeEnabled,
                            onCheckedChange = onToggleTestMode,
                            modifier = Modifier.testTag("settings_test_mode_switch")
                        )
                    }

                    if (testModeEnabled) {
                        OfflineTestBanner()
                        OutlinedTextField(
                            value = pastedLogInput,
                            onValueChange = onPastedLogChange,
                            label = { Text("Paste @PLOG / @LOG dump") },
                            minLines = 4,
                            maxLines = 8,
                            textStyle = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_log_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onLoadSampleLog,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("load_sample_log_button")
                            ) {
                                Text("Load Sample Format", maxLines = 1)
                            }
                            Button(
                                onClick = onParseLog,
                                enabled = pastedLogInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("parse_log_button")
                            ) {
                                Text("Parse Log", maxLines = 1)
                            }
                        }
                        parsedLogResult?.let { res ->
                            ParsedLogPreviewCard(result = res)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
