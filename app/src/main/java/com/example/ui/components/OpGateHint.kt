package com.example.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.state.GateResult
import com.example.ui.theme.LocalTelemetryColors

/**
 * Renders a crisp, high-contrast 1-line explanation directly beneath a disabled button
 * whenever [gate] evaluates to [GateResult.Blocked].
 */
@Composable
fun OpGateReasonLine(
    gate: GateResult,
    modifier: Modifier = Modifier,
    centered: Boolean = true
) {
    val reason = (gate as? GateResult.Blocked)?.reasonShort ?: return
    val sem = LocalTelemetryColors.current
    Text(
        text = reason,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
        color = sem.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
    )
}
