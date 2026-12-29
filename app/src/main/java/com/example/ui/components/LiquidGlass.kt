package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.VisualSkin
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors

/**
 * Ensures translucent glass backing retains >= 4.5:1 WCAG contrast for [fg] over [backdrop].
 * Steps alpha up gently if a dynamic or custom accent makes the tint too transparent.
 */
private fun resolveSafeGlassBacking(
    baseTint: Color,
    fg: Color,
    backdrop: Color,
    preferredAlpha: Float
): Color {
    var alpha = preferredAlpha.coerceIn(0.55f, 0.96f)
    repeat(6) {
        val candidate = baseTint.copy(alpha = alpha)
        val effectiveBg = candidate.compositeOver(backdrop)
        if (ContrastVerifier.contrastRatio(fg, effectiveBg) >= ContrastVerifier.MIN_NORMAL_TEXT_RATIO) {
            return candidate
        }
        alpha = (alpha + 0.07f).coerceAtMost(0.96f)
    }
    return baseTint.copy(alpha = alpha)
}

/**
 * Skin-aware surface modifier implementing crisp liquid glass styling without ever blurring
 * foreground text or icons.
 *
 * - `TRANSLUCENT_GLASS`: contrast-verified translucent backing + 1dp diagonal specular hairline
 *   border + subtle top inner sheen.
 * - `TELEMETRY_CRISP`, `ONE_UI_SPACIOUS`, `COMPACT_BENCH`: routes cleanly to established tokens.
 */
@Composable
fun Modifier.liquidGlassSurface(
    shape: Shape? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
    preferredGlassAlpha: Float? = null,
    borderWidth: Dp = 1.dp,
    forceGlass: Boolean = false
): Modifier {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val skin = tokens.state.visualSkin
    val resolvedShape = shape ?: RoundedCornerShape(
        when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> maxOf(tokens.cardCornerDp, 22.dp)
            VisualSkin.COMPACT_BENCH -> minOf(tokens.cardCornerDp, 9.dp)
            else -> tokens.cardCornerDp
        }
    )

    val useGlass = forceGlass || skin == VisualSkin.TRANSLUCENT_GLASS
    if (useGlass) {
        val baseTint = containerColor ?: if (sem.isDark) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            Color.White
        }
        val targetAlpha = preferredGlassAlpha ?: if (sem.isDark) 0.72f else 0.84f
        val safeBacking = resolveSafeGlassBacking(
            baseTint = baseTint,
            fg = sem.textPrimary,
            backdrop = sem.bgBottom,
            preferredAlpha = targetAlpha
        )
        val edge = borderColor ?: sem.cardBorder
        val topLeftHighlight = if (sem.isDark) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.92f)
        val bottomRightEdge = edge.copy(alpha = if (sem.isDark) 0.34f else 0.55f)
        val borderBrush = Brush.linearGradient(
            colors = listOf(
                topLeftHighlight,
                edge.copy(alpha = if (sem.isDark) 0.55f else 0.72f),
                bottomRightEdge
            )
        )
        val sheenColor = if (sem.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.45f)

        return this
            .clip(resolvedShape)
            .background(safeBacking, resolvedShape)
            .drawWithContent {
                val sheenHeight = (size.height * 0.36f).coerceAtMost(42.dp.toPx())
                if (sheenHeight > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(sheenColor, Color.Transparent),
                            startY = 0f,
                            endY = sheenHeight
                        ),
                        topLeft = Offset.Zero,
                        size = size.copy(height = sheenHeight)
                    )
                }
                drawContent()
            }
            .border(borderWidth, borderBrush, resolvedShape)
    }

    val resolvedBg = containerColor ?: when (skin) {
        VisualSkin.ONE_UI_SPACIOUS -> if (sem.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val resolvedBorder = borderColor ?: sem.cardBorder
    val showBorder = skin != VisualSkin.ONE_UI_SPACIOUS || (borderColor != null && borderColor != sem.cardBorder)
    return this
        .clip(resolvedShape)
        .background(resolvedBg, resolvedShape)
        .let { m -> if (showBorder) m.border(borderWidth, resolvedBorder, resolvedShape) else m }
}

/**
 * Reusable skin-aware card container that guarantees crisp foreground ink via
 * [LocalContentColor] across Dark, AMOLED, Light, Glass, and Dynamic Color themes.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    containerColor: Color? = null,
    overrideCornerDp: Dp? = null,
    overridePaddingDp: Dp? = null,
    forceGlass: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val skin = tokens.state.visualSkin
    val cornerDp = overrideCornerDp ?: when (skin) {
        VisualSkin.ONE_UI_SPACIOUS -> maxOf(tokens.cardCornerDp, 22.dp)
        VisualSkin.COMPACT_BENCH -> minOf(tokens.cardCornerDp, 9.dp)
        else -> tokens.cardCornerDp
    }
    val padDp = overridePaddingDp ?: when (skin) {
        VisualSkin.COMPACT_BENCH -> (tokens.cardPaddingDp - 3.dp).coerceAtLeast(8.dp)
        VisualSkin.ONE_UI_SPACIOUS -> (tokens.cardPaddingDp + 2.dp).coerceAtMost(20.dp)
        else -> tokens.cardPaddingDp
    }
    val shape = RoundedCornerShape(cornerDp)

    if (forceGlass || skin == VisualSkin.TRANSLUCENT_GLASS) {
        CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = shape,
                        borderColor = borderColor,
                        containerColor = containerColor,
                        forceGlass = forceGlass
                    )
                    .padding(padDp),
                content = content
            )
        }
    } else {
        val stroke = when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> borderColor?.takeIf { it != sem.cardBorder }?.let { BorderStroke(1.dp, it) }
            else -> BorderStroke(1.dp, borderColor ?: sem.cardBorder)
        }
        val bg = containerColor ?: when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> if (sem.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White
            else -> MaterialTheme.colorScheme.surfaceContainer
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = bg,
            contentColor = sem.textPrimary,
            border = stroke,
            tonalElevation = if (skin == VisualSkin.ONE_UI_SPACIOUS && sem.isDark) 1.dp else 0.dp,
            shadowElevation = if (skin == VisualSkin.ONE_UI_SPACIOUS && !sem.isDark) 2.dp else 0.dp
        ) {
            Column(
                modifier = Modifier.padding(padDp),
                content = content
            )
        }
    }
}
