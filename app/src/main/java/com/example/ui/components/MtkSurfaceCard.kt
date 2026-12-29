package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.VisualSkin
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors

/**
 * Unified skin-aware surface card used across MtkRescue.
 * Adapts border, alpha layering, squircle corner radius, and padding across:
 * TELEMETRY_CRISP, TRANSLUCENT_GLASS, ONE_UI_SPACIOUS, and COMPACT_BENCH.
 *
 * Text & controls inside remain 100% razor sharp (never blurred).
 */
@Composable
fun MtkSurfaceCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    borderColor: Color? = null,
    containerColor: Color? = null,
    overrideCornerDp: Dp? = null,
    overridePaddingDp: Dp? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val skin = tokens.state.visualSkin

    val effectiveCorner = overrideCornerDp ?: when (skin) {
        VisualSkin.ONE_UI_SPACIOUS -> maxOf(tokens.cardCornerDp, 22.dp)
        VisualSkin.COMPACT_BENCH -> minOf(tokens.cardCornerDp, 9.dp)
        else -> tokens.cardCornerDp
    }
    val shape: Shape = RoundedCornerShape(effectiveCorner)

    val effectivePadding = overridePaddingDp ?: when (skin) {
        VisualSkin.COMPACT_BENCH -> (tokens.cardPaddingDp - 3.dp).coerceAtLeast(8.dp)
        VisualSkin.ONE_UI_SPACIOUS -> (tokens.cardPaddingDp + 2.dp).coerceAtMost(20.dp)
        else -> tokens.cardPaddingDp
    }

    val resolvedBg = containerColor ?: when (skin) {
        VisualSkin.TRANSLUCENT_GLASS -> if (sem.isDark) {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.62f)
        } else {
            Color.White.copy(alpha = 0.78f)
        }
        VisualSkin.ONE_UI_SPACIOUS -> if (sem.isDark) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
        } else {
            Color.White
        }
        VisualSkin.COMPACT_BENCH -> MaterialTheme.colorScheme.surfaceContainer
        VisualSkin.TELEMETRY_CRISP -> MaterialTheme.colorScheme.surfaceContainer
    }

    val cardModifier = when (skin) {
        VisualSkin.TRANSLUCENT_GLASS -> {
            val edgeColor = borderColor ?: sem.cardBorder
            val glassBorderBrush = Brush.linearGradient(
                colors = listOf(
                    sem.glassHighlight,
                    edgeColor.copy(alpha = if (sem.isDark) 0.55f else 0.75f),
                    edgeColor.copy(alpha = if (sem.isDark) 0.28f else 0.45f)
                )
            )
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(resolvedBg, shape)
                .border(width = 1.dp, brush = glassBorderBrush, shape = shape)
        }
        else -> modifier.fillMaxWidth()
    }

    if (skin == VisualSkin.TRANSLUCENT_GLASS) {
        CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
            Column(modifier = cardModifier.padding(effectivePadding)) {
                CardHeaderIfNeeded(
                    title = title,
                    icon = icon,
                    accentColor = accentColor,
                    trailing = trailing,
                    spacingBottom = 10.dp
                )
                content()
            }
        }
    } else {
        val stroke = when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> borderColor?.takeIf { it != sem.cardBorder }?.let { BorderStroke(1.dp, it) }
            VisualSkin.COMPACT_BENCH -> BorderStroke(1.dp, borderColor ?: sem.cardBorder)
            else -> BorderStroke(1.dp, borderColor ?: sem.cardBorder)
        }
        val elevation = when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> if (sem.isDark) 1.dp else 2.dp
            VisualSkin.COMPACT_BENCH -> 0.dp
            else -> if (sem.isDark) 1.dp else 0.dp
        }
        Surface(
            modifier = cardModifier,
            shape = shape,
            color = resolvedBg,
            contentColor = sem.textPrimary,
            border = stroke,
            tonalElevation = elevation,
            shadowElevation = if (skin == VisualSkin.ONE_UI_SPACIOUS && !sem.isDark) 2.dp else 0.dp
        ) {
            Column(modifier = Modifier.padding(effectivePadding)) {
                CardHeaderIfNeeded(
                    title = title,
                    icon = icon,
                    accentColor = accentColor,
                    trailing = trailing,
                    spacingBottom = if (skin == VisualSkin.COMPACT_BENCH) 6.dp else 10.dp
                )
                content()
            }
        }
    }
}

@Composable
private fun CardHeaderIfNeeded(
    title: String?,
    icon: ImageVector?,
    accentColor: Color,
    trailing: (@Composable () -> Unit)?,
    spacingBottom: Dp
) {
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
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) trailing()
        }
        Spacer(modifier = Modifier.height(spacingBottom))
    }
}
