package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.VisualSkin
import com.example.ui.theme.LOCKED_CARD_CORNER_DP
import com.example.ui.theme.LOCKED_CARD_PADDING_DP
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors

/**
 * Unified skin-aware surface card for `iOS Liquid Glass` and `One UI 9.5 Liquid`.
 * Always uses locked Soft (22dp) squircle corners and Comfortable (16dp) padding.
 * Text & controls inside remain 100% sharp (never blurred).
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
    denseData: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val effectiveCorner = overrideCornerDp ?: tokens.cardCornerDp
    val effectivePadding = overridePaddingDp ?: tokens.cardPaddingDp
    val shape: Shape = RoundedCornerShape(effectiveCorner)

    if (isIosGlass) {
        CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = shape,
                        borderColor = borderColor,
                        containerColor = containerColor,
                        denseData = denseData
                    )
                    .padding(effectivePadding)
            ) {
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
        val stroke = when {
            borderColor != null && borderColor != sem.cardBorder -> BorderStroke(1.dp, borderColor)
            tokens.isAmoled -> BorderStroke(0.75.dp, sem.cardBorder.copy(alpha = 0.72f))
            else -> null
        }
        val resolvedBg = containerColor ?: when {
            tokens.isAmoled -> Color(0xFF0E141F)
            sem.isDark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
            else -> Color.White
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = resolvedBg,
            contentColor = sem.textPrimary,
            border = stroke,
            tonalElevation = if (sem.isDark && !tokens.isAmoled) 1.dp else 0.dp,
            shadowElevation = if (!sem.isDark) 3.dp else 0.dp
        ) {
            Column(modifier = Modifier.padding(effectivePadding)) {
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
