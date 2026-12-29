package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalTelemetryColors

enum class EmptySchematicKind {
    USB_DISCONNECTED,
    NO_FILES,
    EMPTY_PARTITIONS
}

/**
 * Refined technical line-art Canvas schematics for empty states.
 * Adapts stroke and accent hues dynamically to the active Light / Dark / AMOLED theme.
 */
@Composable
fun MtkEmptySchematic(
    kind: EmptySchematicKind,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val sem = LocalTelemetryColors.current
    val strokeColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (sem.isDark) 0.45f else 0.55f)
    val faintAccent = accentColor.copy(alpha = if (sem.isDark) 0.22f else 0.16f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .width(96.dp)
                .height(64.dp)
        ) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            when (kind) {
                EmptySchematicKind.USB_DISCONNECTED -> {
                    // Subtle chip die background
                    drawRoundRect(
                        color = faintAccent,
                        topLeft = Offset(w * 0.26f, h * 0.14f),
                        size = Size(w * 0.48f, h * 0.72f),
                        cornerRadius = CornerRadius(8.dp.toPx())
                    )
                    drawRoundRect(
                        color = strokeColor,
                        topLeft = Offset(w * 0.26f, h * 0.14f),
                        size = Size(w * 0.48f, h * 0.72f),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                        style = stroke
                    )
                    // Left & right pins
                    for (i in 0..2) {
                        val py = h * (0.30f + i * 0.20f)
                        drawLine(strokeColor, Offset(w * 0.16f, py), Offset(w * 0.26f, py), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(strokeColor, Offset(w * 0.74f, py), Offset(w * 0.84f, py), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                    // Center node accent
                    drawCircle(color = accentColor.copy(alpha = 0.7f), radius = 5.dp.toPx(), center = Offset(w * 0.5f, h * 0.5f))
                }
                EmptySchematicKind.NO_FILES -> {
                    drawRoundRect(
                        color = faintAccent,
                        topLeft = Offset(w * 0.18f, h * 0.22f),
                        size = Size(w * 0.64f, h * 0.62f),
                        cornerRadius = CornerRadius(8.dp.toPx())
                    )
                    drawRoundRect(
                        color = strokeColor,
                        topLeft = Offset(w * 0.18f, h * 0.22f),
                        size = Size(w * 0.64f, h * 0.62f),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                        style = stroke
                    )
                    // Folder tab
                    drawLine(strokeColor, Offset(w * 0.24f, h * 0.22f), Offset(w * 0.44f, h * 0.22f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(accentColor.copy(alpha = 0.75f), Offset(w * 0.34f, h * 0.46f), Offset(w * 0.66f, h * 0.46f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(strokeColor, Offset(w * 0.34f, h * 0.62f), Offset(w * 0.58f, h * 0.62f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
                EmptySchematicKind.EMPTY_PARTITIONS -> {
                    for (i in 0..2) {
                        val top = h * (0.12f + i * 0.28f)
                        drawRoundRect(
                            color = if (i == 1) faintAccent else Color.Transparent,
                            topLeft = Offset(w * 0.12f, top),
                            size = Size(w * 0.76f, h * 0.20f),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                        drawRoundRect(
                            color = if (i == 1) accentColor.copy(alpha = 0.75f) else strokeColor,
                            topLeft = Offset(w * 0.12f, top),
                            size = Size(w * 0.76f, h * 0.20f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = stroke
                        )
                    }
                }
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
