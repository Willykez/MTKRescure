package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.PrismalGlass
import com.styropyr0.prismal.PrismalGlassPipeline
import com.styropyr0.prismal.depth.PrismalDepthInset
import com.styropyr0.prismal.depth.PrismalDepthShadow
import com.styropyr0.prismal.drawPrismalGlass
import com.styropyr0.prismal.effects.colorControls
import com.styropyr0.prismal.effects.prismalBlur
import com.styropyr0.prismal.effects.prismalLens
import com.styropyr0.prismal.shapes.PrismalRoundedRectangle
import com.styropyr0.prismal.sources.PrismalGlassLayer
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import com.styropyr0.prismal.specular.PrismalSpecular
import com.styropyr0.prismal.specular.PrismalSpecularStyle

/**
 * Thin wrapper around `com.styropyr0.prismal` (PrismalAGSL v1.0.9, MIT License, Copyright (c) 2026
 * Saurav Sajeev) so individual screens depend on app-level surface tokens rather than raw library
 * internals.
 *
 * Pipeline tiers:
 * - API 33+ (`Liquid`) + `MotionLevel.FULL`: full AGSL refraction, chromatic dispersion, blur &
 *   directional specular highlights via PrismalAGSL.
 * - API 31–32 (`Standard`) + `MotionLevel.FULL`: RenderEffect low-radius backdrop blur + color
 *   controls + crisp directional specular rim.
 * - API 24–30 (`Legacy`) or `MotionLevel.REDUCED`: high-clarity layered translucent glass fill with
 *   Fresnel-style directional rim highlights (zero foreground `Modifier.blur()` on cards or text).
 */
class LiquidGlassBackdropState internal constructor(
    val layer: PrismalGlassLayer
)

/**
 * Pure background layer (aurora/gradient only, zero foreground UI) sampled by in-screen controls
 * (`PrismalSegmentedControl`, `PrismalGlassToggle`, `PrismalGlassSlider`) to prevent recursive
 * self-capture.
 */
val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Full-page layer (aurora + scrolling `Scaffold` content) sampled strictly by sibling floating
 * chrome (such as `FloatingTabBar`) outside `.liquidGlassBackdropSource(...)`.
 */
val LocalLiquidChromeBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

@Composable
fun rememberLiquidGlassBackdrop(): LiquidGlassBackdropState {
    val layer = rememberPrismalGlassLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

/**
 * Records the composable subtree into [state] so floating chrome can sample and refract it live
 * through PrismalAGSL.
 */
fun Modifier.liquidGlassBackdropSource(state: LiquidGlassBackdropState): Modifier =
    this.prismalGlassLayer(state.layer)

/**
 * Optical floating chrome container powered directly by PrismalAGSL (`drawPrismalGlass`).
 *
 * - **`IOS_LIQUID_GLASS`**: clear lens refraction + subtle RGB chromatic rim dispersion +
 *   directional 45° AGSL specular highlight + caustic sheen.
 * - **`ONE_UI_LIQUID`**: calm sculptural squircle translucency + gentle low-radius blur + soft
 *   ambient rim + zero chromatic rainbowing.
 *
 * When [nestedGlassSource] is supplied (e.g., for the floating tab bar), the processed glass layer
 * is exported so a child [LiquidPillIndicator] can sample & magnify it without recursion.
 */
@Composable
fun LiquidGlassChromeBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(32.dp),
    cornerRadiusDp: Dp = 32.dp,
    backdropOverride: LiquidGlassBackdropState? = null,
    nestedGlassSource: PrismalGlassLayer? = null,
    refractionHeightDp: Dp = 14.dp,
    refractionAmountDp: Dp = 20.dp,
    chromaticAberration: Float = 0.45f,
    blurRadiusDp: Dp = 7.dp,
    shadowElevation: Dp = 14.dp,
    pressHighlightAlpha: Float = 0f,
    tintAlphaOverride: Float? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val density = LocalDensity.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val activeBackdrop: PrismalBackdrop? =
        (backdropOverride ?: LocalLiquidChromeBackdrop.current ?: LocalLiquidGlassBackdrop.current)?.layer
    val usePrismalPipeline = allowMotion && activeBackdrop != null && PrismalGlass.isSupported()
    val pipeline = PrismalGlass.pipeline
    val isLiquidTier = usePrismalPipeline && pipeline == PrismalGlassPipeline.Liquid
    val isStandardTier = usePrismalPipeline && pipeline == PrismalGlassPipeline.Standard

    val glassTint = when {
        tokens.isAmoled && isIosGlass -> Color(0xFF060A12).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.46f else if (isStandardTier) 0.60f else 0.86f
        )
        tokens.isAmoled -> Color(0xFF0A0F18).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.60f else if (usePrismalPipeline) 0.72f else 0.90f
        )
        sem.isDark && isIosGlass -> Color(0xFF0B1424).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.34f else if (isStandardTier) 0.50f else 0.80f
        )
        sem.isDark -> Color(0xFF121A2B).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.56f else if (usePrismalPipeline) 0.68f else 0.86f
        )
        isIosGlass -> Color(0xFFF6F9FF).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.40f else if (isStandardTier) 0.56f else 0.86f
        )
        else -> Color(0xFFF5F7FC).copy(
            alpha = tintAlphaOverride ?: if (isLiquidTier) 0.62f else if (usePrismalPipeline) 0.74f else 0.90f
        )
    }

    val specularBrush = if (isIosGlass) {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.48f + pressHighlightAlpha * 0.20f),
                    Color.White.copy(alpha = 0.10f),
                    Color(0xFF93C5FD).copy(alpha = 0.24f + pressHighlightAlpha * 0.10f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color.White.copy(alpha = 0.32f),
                    Color(0xFF94A3B8).copy(alpha = 0.30f)
                )
            }
        )
    } else {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.22f + pressHighlightAlpha * 0.10f),
                    Color.White.copy(alpha = 0.06f),
                    sem.cardBorder.copy(alpha = 0.42f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.88f),
                    Color(0xFFCBD5E1).copy(alpha = 0.38f)
                )
            }
        )
    }

    val prismalShape = remember(cornerRadiusDp) { PrismalRoundedRectangle(cornerRadiusDp) }
    val blurPx = with(density) { blurRadiusDp.toPx() }
    val refractHPx = with(density) { refractionHeightDp.toPx() }
    val refractAPx = with(density) { refractionAmountDp.toPx() }

    if (usePrismalPipeline) {
        val specularObj = remember(isIosGlass, isLiquidTier, sem.isDark, pressHighlightAlpha) {
            when {
                isIosGlass && isLiquidTier -> PrismalSpecular(
                    width = 0.9.dp,
                    blurRadius = 0.45.dp,
                    alpha = (if (sem.isDark) 0.78f else 0.92f + pressHighlightAlpha * 0.08f).coerceIn(0f, 1f),
                    style = PrismalSpecularStyle.Default
                )
                !isIosGlass && isLiquidTier -> PrismalSpecular(
                    width = 0.75.dp,
                    blurRadius = 0.6.dp,
                    alpha = if (sem.isDark) 0.42f else 0.58f,
                    style = PrismalSpecularStyle.Ambient
                )
                else -> PrismalSpecular(
                    width = 0.8.dp,
                    blurRadius = 0.dp,
                    alpha = if (isIosGlass) (if (sem.isDark) 0.36f else 0.75f) else 0.26f,
                    style = PrismalSpecularStyle.Plain
                )
            }
        }
        val depthShadowObj = remember(shadowElevation, sem.isDark) {
            PrismalDepthShadow(
                radius = shadowElevation,
                alpha = if (sem.isDark) 0.36f else 0.16f
            )
        }
        val depthInsetObj = remember(isIosGlass, sem.isDark) {
            if (isIosGlass) {
                PrismalDepthInset(
                    radius = 1.5.dp,
                    alpha = if (sem.isDark) 0.16f else 0.24f
                )
            } else null
        }

        Box(
            modifier = modifier
                .drawPrismalGlass(
                    backdrop = activeBackdrop,
                    shape = { prismalShape },
                    effects = {
                        if (isIosGlass) {
                            colorControls(
                                brightness = if (sem.isDark) 0.02f else 0.04f,
                                contrast = 1.04f,
                                saturation = if (sem.isDark) 1.24f else 1.16f
                            )
                            prismalBlur(blurPx)
                            prismalLens(
                                refractionHeight = refractHPx,
                                refractionAmount = refractAPx,
                                depthEffect = true,
                                chromaticAberration = chromaticAberration.coerceIn(0f, 1f)
                            )
                        } else {
                            colorControls(
                                brightness = if (sem.isDark) 0.01f else 0.02f,
                                contrast = 1.02f,
                                saturation = 1.22f
                            )
                            prismalBlur(blurPx)
                            prismalLens(
                                refractionHeight = (refractHPx * 0.80f).coerceAtLeast(1f),
                                refractionAmount = (refractAPx * 0.65f).coerceAtLeast(0f),
                                depthEffect = true,
                                chromaticAberration = 0f
                            )
                        }
                    },
                    specular = { specularObj },
                    depthShadow = { depthShadowObj },
                    depthInset = { depthInsetObj },
                    nestedGlassSource = nestedGlassSource,
                    onDrawSurface = {
                        drawRect(glassTint)
                        if (isIosGlass) {
                            // Subtle curved top caustic sheen sweeping across floating chrome
                            val sheenH = size.height * 0.42f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = (if (sem.isDark) 0.15f else 0.46f) + pressHighlightAlpha * 0.10f),
                                        Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = sheenH
                                ),
                                topLeft = Offset.Zero,
                                size = Size(size.width, sheenH),
                                cornerRadius = CornerRadius(cornerRadiusDp.toPx(), cornerRadiusDp.toPx())
                            )
                        }
                    },
                    onDrawFront = {
                        val strokePx = (if (isIosGlass) 0.85.dp else 0.65.dp).toPx()
                        val cr = cornerRadiusDp.toPx().coerceAtMost(size.minDimension / 2f)
                        drawRoundRect(
                            brush = specularBrush,
                            topLeft = Offset(strokePx / 2f, strokePx / 2f),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(cr, cr),
                            style = Stroke(width = strokePx)
                        )
                    }
                ),
            content = content
        )
    } else {
        // API 24–30 (Legacy) or MotionLevel.REDUCED: high-clarity layered translucent glass + Fresnel rim
        Box(
            modifier = modifier
                .shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (sem.isDark) 0.55f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (sem.isDark) 0.60f else 0.16f)
                )
                .clip(shape)
                .background(glassTint, shape)
                .drawBehind {
                    if (isIosGlass) {
                        val sheenH = size.height * 0.40f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = (if (sem.isDark) 0.14f else 0.42f) + pressHighlightAlpha * 0.10f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = sheenH
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenH),
                            cornerRadius = CornerRadius(cornerRadiusDp.toPx(), cornerRadiusDp.toPx())
                        )
                    }
                }
                .border(
                    width = if (isIosGlass) 0.9.dp else 0.75.dp,
                    brush = specularBrush,
                    shape = shape
                ),
            content = content
        )
    }
}

/**
 * Reusable liquid lens droplet / sliding pill indicator.
 *
 * When [nestedBackdrop] is provided (exported by [LiquidGlassChromeBox]) and running on
 * `IOS_LIQUID_GLASS` + `Liquid` tier (API 33+) + `MotionLevel.FULL`, the droplet optically samples
 * and magnifies the glass bar behind it through PrismalAGSL (`prismalLens` + `PrismalSpecular`).
 * Otherwise it renders a crisp, calm translucent pill with specular sheen and Fresnel rim.
 */
@Composable
fun LiquidPillIndicator(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(27.dp),
    cornerRadiusDp: Dp = 27.dp,
    nestedBackdrop: PrismalGlassLayer? = null,
    pressSheen: Float = 0f
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val density = LocalDensity.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val useNestedLens = isIosGlass && allowMotion && nestedBackdrop != null && PrismalGlass.supportsRefraction

    val activeFill = if (isIosGlass) {
        if (sem.isDark) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f + pressSheen * 0.08f)
        } else {
            Color.White.copy(alpha = 0.68f + pressSheen * 0.10f)
        }
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }

    val dropletBorder = if (isIosGlass) {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(
                    Color.White.copy(alpha = 0.48f + pressSheen * 0.22f),
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.36f),
                    Color(0xFF93C5FD).copy(alpha = 0.30f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                    Color(0xFF94A3B8).copy(alpha = 0.34f)
                )
            }
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = if (sem.isDark) 0.28f else 0.16f),
                MaterialTheme.colorScheme.primary.copy(alpha = if (sem.isDark) 0.14f else 0.08f)
            )
        )
    }

    if (useNestedLens) {
        val lensShape = remember(cornerRadiusDp) { PrismalRoundedRectangle(cornerRadiusDp) }
        val refractH = with(density) { (12.dp + 3.dp * pressSheen).toPx() }
        val refractA = with(density) { (10.dp + 5.dp * pressSheen).toPx() }
        val specularObj = remember(sem.isDark, pressSheen) {
            PrismalSpecular(
                width = 0.9.dp,
                blurRadius = 0.35.dp,
                alpha = (if (sem.isDark) 0.85f else 0.95f).coerceIn(0f, 1f),
                style = PrismalSpecularStyle.Default
            )
        }
        Box(
            modifier = modifier.drawPrismalGlass(
                backdrop = nestedBackdrop,
                shape = { lensShape },
                effects = {
                    prismalLens(
                        refractionHeight = refractH,
                        refractionAmount = refractA,
                        depthEffect = true,
                        chromaticAberration = 0.38f + pressSheen * 0.18f
                    )
                },
                specular = { specularObj },
                depthShadow = { null },
                onDrawSurface = {
                    drawRect(activeFill)
                    val sheenH = size.height * 0.46f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (sem.isDark) 0.20f + pressSheen * 0.12f else 0.65f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = sheenH
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, sheenH),
                        cornerRadius = CornerRadius(cornerRadiusDp.toPx(), cornerRadiusDp.toPx())
                    )
                },
                onDrawFront = {
                    val strokePx = 0.85.dp.toPx()
                    val cr = cornerRadiusDp.toPx().coerceAtMost(size.minDimension / 2f)
                    drawRoundRect(
                        brush = dropletBorder,
                        topLeft = Offset(strokePx / 2f, strokePx / 2f),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(cr, cr),
                        style = Stroke(width = strokePx)
                    )
                }
            )
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(activeFill, shape)
                .drawBehind {
                    if (isIosGlass) {
                        val sheenH = size.height * 0.46f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (sem.isDark) 0.18f + pressSheen * 0.12f else 0.65f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = sheenH
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenH),
                            cornerRadius = CornerRadius(cornerRadiusDp.toPx(), cornerRadiusDp.toPx())
                        )
                    }
                }
                .border(if (isIosGlass) 0.85.dp else 0.6.dp, dropletBorder, shape)
        )
    }
}

/**
 * Lightweight optical surface modifier for scrolling content cards & sheets.
 * Avoids running dozens of simultaneous full-screen AGSL refraction shaders on long lists so
 * mid-range GPUs stay locked at smooth frame rates, while keeping genuine specular/Fresnel styling
 * and `>= 4.5:1` protective backing on dense data cards (console, logs, hex, partitions).
 */
@Composable
fun Modifier.liquidGlassSurface(
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color? = null,
    borderColor: Color? = null,
    preferredGlassAlpha: Float? = null,
    denseData: Boolean = false
): Modifier {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val isAmoled = tokens.isAmoled

    val fillAlpha = when {
        denseData -> if (sem.isDark) 0.90f else 0.95f
        preferredGlassAlpha != null -> preferredGlassAlpha
        isIosGlass -> when {
            isAmoled -> 0.56f
            sem.isDark -> 0.50f
            else -> 0.68f
        }
        else -> when {
            isAmoled -> 0.88f
            sem.isDark -> 0.86f
            else -> 0.94f
        }
    }

    val baseFill = (containerColor ?: when {
        denseData -> sem.consoleBg
        isAmoled && isIosGlass -> Color(0xFF0A0F1A)
        isAmoled -> sem.surfaceElevated
        sem.isDark && isIosGlass -> Color(0xFF0F1A2D)
        sem.isDark -> sem.surfaceElevated
        isIosGlass -> Color(0xFFF6F9FF)
        else -> sem.surfaceElevated
    }).copy(alpha = fillAlpha)

    val sheenTopAlpha = when {
        denseData -> if (sem.isDark) 0.04f else 0.22f
        isIosGlass -> if (sem.isDark) 0.14f else 0.56f
        else -> if (sem.isDark) 0.05f else 0.26f
    }

    val rimBrush = if (borderColor != null) {
        Brush.linearGradient(
            colors = listOf(
                borderColor.copy(alpha = (borderColor.alpha * 1.15f).coerceAtMost(1f)),
                borderColor.copy(alpha = (borderColor.alpha * 0.55f).coerceAtLeast(0.18f))
            )
        )
    } else if (isIosGlass) {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(
                    Color.White.copy(alpha = if (isAmoled) 0.26f else 0.30f),
                    Color.White.copy(alpha = 0.06f),
                    Color(0xFF93C5FD).copy(alpha = 0.16f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.94f),
                    Color.White.copy(alpha = 0.30f),
                    Color(0xFF94A3B8).copy(alpha = 0.26f)
                )
            }
        )
    } else {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(
                    sem.cardBorder.copy(alpha = 0.72f),
                    sem.cardBorder.copy(alpha = 0.38f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.85f),
                    sem.cardBorder.copy(alpha = 0.62f)
                )
            }
        )
    }

    return this
        .clip(shape)
        .background(baseFill, shape)
        .drawWithContent {
            if (isIosGlass && !denseData) {
                val sheenH = (size.height * 0.38f).coerceAtMost(56.dp.toPx())
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = sheenTopAlpha), Color.Transparent),
                        startY = 0f,
                        endY = sheenH
                    ),
                    size = Size(size.width, sheenH)
                )
            } else if (!sem.isDark) {
                val sheenH = (size.height * 0.22f).coerceAtMost(32.dp.toPx())
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = sheenTopAlpha), Color.Transparent),
                        startY = 0f,
                        endY = sheenH
                    ),
                    size = Size(size.width, sheenH)
                )
            }
            drawContent()
        }
        .border(width = if (isIosGlass) 0.85.dp else 0.75.dp, brush = rimBrush, shape = shape)
}

/**
 * Grouped sculptural card matching the active skin (`iOS Liquid Glass` or `One UI 9.5 Liquid`)
 * with locked `22.dp` continuous corners and `16.dp` comfortable padding.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    borderColor: Color? = null,
    overridePaddingDp: Dp? = null,
    denseData: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalAppearanceTokens.current
    val sem = LocalTelemetryColors.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val corner = tokens.cardCornerDp
    val pad = overridePaddingDp ?: tokens.cardPaddingDp
    val shape = RoundedCornerShape(corner)
    val shadowElev = when {
        tokens.isAmoled || isIosGlass -> 0.dp
        else -> if (sem.isDark) 2.dp else 4.dp
    }

    Box(
        modifier = modifier
            .then(
                if (shadowElev > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElev,
                        shape = shape,
                        ambientColor = Color.Black.copy(alpha = if (sem.isDark) 0.45f else 0.10f),
                        spotColor = Color.Black.copy(alpha = if (sem.isDark) 0.50f else 0.12f)
                    )
                } else Modifier
            )
            .liquidGlassSurface(
                shape = shape,
                containerColor = containerColor,
                borderColor = borderColor,
                denseData = denseData
            )
    ) {
        Column(
            modifier = Modifier.padding(pad),
            content = content
        )
    }
}

/**
 * Skin-aware modal bottom sheet wrapper used by Device List, Reboot Menu, DA & Auth,
 * and Quick Snippet sheets.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LiquidBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: androidx.compose.material3.SheetState = androidx.compose.material3.rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    ),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalAppearanceTokens.current
    val baseColor = if (tokens.isAmoled) {
        Color(0xFF0A0F18)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    GlassBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = baseColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        content = content
    )
}

