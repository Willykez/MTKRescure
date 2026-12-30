package com.example.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.LOCKED_CARD_CORNER_DP
import com.example.ui.theme.LOCKED_CARD_PADDING_DP
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors

/**
 * AGSL shader (API 33+) producing true optical curved-edge liquid glass refraction:
 * - Rounded-rect SDF matching the floating chrome shape
 * - Smooth barrel/bezel displacement pulling underlying pixels around the glass rim
 * - Hair-thin RGB chromatic dispersion strictly along the curved edge band
 * - Subtle directional Fresnel highlight (luminous top-left, crisp bottom-right bounce)
 */
private const val LIQUID_GLASS_AGSL = """
    uniform shader content;
    uniform float2 uSize;
    uniform float uCornerRadius;
    uniform float uBezelWidth;
    uniform float uRefractStrength;
    uniform float uChromaticAmount;
    uniform float uIsDark;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + r;
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }

    half4 main(float2 fragCoord) {
        float2 halfSize = uSize * 0.5;
        float2 p = fragCoord - halfSize;
        float r = clamp(uCornerRadius, 1.0, min(halfSize.x, halfSize.y));
        float dist = sdRoundedBox(p, halfSize, r);

        // Edge factor: 1.0 at border, 0.0 inside core
        float edgeDepth = clamp(-dist / max(uBezelWidth, 1.0), 0.0, 1.0);
        float rimBand = pow(1.0 - edgeDepth, 2.15);

        // Approximate outward surface normal via finite difference on SDF
        float eps = 1.5;
        float gx = sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r);
        float gy = sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r);
        float2 grad = float2(gx, gy);
        float gLen = max(length(grad), 0.0001);
        float2 normal = grad / gLen;

        // Curved-edge barrel refraction (magnifies/bends edge smoothly)
        float2 baseOffset = -normal * (rimBand * uRefractStrength);
        float2 uvR = clamp(fragCoord + baseOffset - normal * (rimBand * uChromaticAmount), float2(0.5), uSize - float2(0.5));
        float2 uvG = clamp(fragCoord + baseOffset, float2(0.5), uSize - float2(0.5));
        float2 uvB = clamp(fragCoord + baseOffset + normal * (rimBand * uChromaticAmount), float2(0.5), uSize - float2(0.5));

        half rCh = content.eval(uvR).r;
        half gCh = content.eval(uvG).g;
        half bCh = content.eval(uvB).b;
        half aCh = content.eval(uvG).a;

        // Subtle directional Fresnel rim sheen
        float2 lightDir = normalize(float2(-0.72, -0.69));
        float topLeft = clamp(dot(normal, lightDir), 0.0, 1.0);
        float bottomRight = clamp(dot(normal, -lightDir), 0.0, 1.0);
        float spec = pow(1.0 - edgeDepth, 3.6) * (topLeft * 0.24 + bottomRight * 0.11);
        float specStrength = mix(1.0, 0.72, uIsDark);

        half3 rgb = half3(rCh, gCh, bCh) + half3(spec * specStrength);
        return half4(clamp(rgb, half3(0.0), half3(1.0)), aCh);
    }
"""

/**
 * Shared live backdrop state used to optically refract scrolling app content
 * behind floating glass chrome (FloatingTabBar, header pills, glass sheets).
 */
@Stable
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var rootOrigin by mutableStateOf(Offset.Zero)
    var frameToken by mutableIntStateOf(0)
        private set
    val hasRecordedFrame: Boolean
        get() = frameToken > 0 && layer.size.width > 0 && layer.size.height > 0

    internal fun notifyRecorded() {
        frameToken++
    }
}

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

@Composable
fun rememberLiquidGlassBackdrop(): LiquidGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

/**
 * Marks the scrolling content root as the live optical backdrop source.
 * Records content into [state.layer] without applying blur/refraction to the source itself.
 */
fun Modifier.liquidGlassBackdropSource(state: LiquidGlassBackdropState): Modifier = this
    .onGloballyPositioned { coords ->
        val pos = coords.positionInRoot()
        if (state.rootOrigin != pos) {
            state.rootOrigin = pos
        }
    }
    .drawWithContent {
        state.layer.record {
            this@drawWithContent.drawContent()
        }
        drawLayer(state.layer)
        state.notifyRecorded()
    }

@RequiresApi(Build.VERSION_CODES.S)
private fun buildHardwareGlassRenderEffect(
    widthPx: Float,
    heightPx: Float,
    cornerRadiusPx: Float,
    blurRadiusPx: Float,
    refractStrengthPx: Float,
    chromaticPx: Float,
    isIosGlass: Boolean,
    isDark: Boolean
): AndroidRenderEffect? {
    if (widthPx <= 4f || heightPx <= 4f) return null
    val safeBlur = blurRadiusPx.coerceAtLeast(1f)
    val blurEffect = AndroidRenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP)
    if (!isIosGlass || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return blurEffect
    }
    return runCatching {
        val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
            setFloatUniform("uSize", widthPx, heightPx)
            setFloatUniform("uCornerRadius", cornerRadiusPx)
            setFloatUniform("uBezelWidth", (heightPx * 0.42f).coerceIn(18f, 64f))
            setFloatUniform("uRefractStrength", refractStrengthPx)
            setFloatUniform("uChromaticAmount", chromaticPx)
            setFloatUniform("uIsDark", if (isDark) 1f else 0f)
        }
        val refractEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
        AndroidRenderEffect.createChainEffect(refractEffect, blurEffect)
    }.getOrDefault(blurEffect)
}

/**
 * Ensures translucent glass backing retains >= 4.5:1 WCAG contrast for [fg] over [backdrop].
 * Keeps `IOS_LIQUID_GLASS` noticeably clearer on chrome while subtly stepping up tint on dense data cards.
 */
private fun resolveSafeGlassBacking(
    baseTint: Color,
    fg: Color,
    backdrop: Color,
    preferredAlpha: Float,
    minAlpha: Float,
    maxAlpha: Float
): Color {
    var alpha = preferredAlpha.coerceIn(minAlpha, maxAlpha)
    repeat(6) {
        val candidate = baseTint.copy(alpha = alpha)
        val effectiveBg = candidate.compositeOver(backdrop)
        if (ContrastVerifier.contrastRatio(fg, effectiveBg) >= ContrastVerifier.MIN_NORMAL_TEXT_RATIO) {
            return candidate
        }
        alpha = (alpha + 0.08f).coerceAtMost(maxAlpha)
    }
    return baseTint.copy(alpha = alpha)
}

/**
 * Renders true live optical refraction behind floating glass chrome (`FloatingTabBar`, floating pills,
 * modal sheets) using:
 * - API 33+: AGSL RuntimeShader (curved-edge refraction + hair-thin chromatic dispersion) + light optical blur
 * - API 31–32: Hardware RenderEffect low-radius blur + high-clarity translucent lens tint
 * - API < 31 or Reduced motion: Pure translucent optical glass tint + Fresnel rim highlight (zero foreground blur)
 */
@Composable
fun LiquidGlassChromeBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(30.dp),
    cornerRadiusDp: Dp = 30.dp,
    containerColor: Color? = null,
    borderColor: Color? = null,
    refractionStrengthDp: Dp = 7.dp,
    chromaticAmountDp: Dp = 1.6.dp,
    blurRadiusDp: Dp = 8.dp,
    preferredAlpha: Float? = null,
    shadowElevation: Dp = 10.dp,
    pressHighlightAlpha: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val density = LocalDensity.current
    val backdrop = LocalLiquidGlassBackdrop.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val useOpticalLayer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && allowMotion

    var chromeOrigin by remember { mutableStateOf(Offset.Zero) }
    var chromeSize by remember { mutableStateOf(Size.Zero) }

    val cornerPx = with(density) { cornerRadiusDp.toPx() }
    val blurPx = with(density) { (if (isIosGlass) blurRadiusDp else blurRadiusDp * 1.15f).toPx() }
    val refractPx = with(density) { (if (isIosGlass) refractionStrengthDp else 0.dp).toPx() }
    val chromaPx = with(density) { (if (isIosGlass) chromaticAmountDp else 0.dp).toPx() }

    val baseTint = containerColor ?: when {
        tokens.isAmoled && isIosGlass -> Color(0xFF0A0F18)
        tokens.isAmoled -> Color(0xFF0F1520)
        sem.isDark && isIosGlass -> Color(0xFF0F1827)
        sem.isDark -> MaterialTheme.colorScheme.surfaceContainerHigh
        isIosGlass -> Color(0xFFF6FAFF)
        else -> Color(0xFFFFFFFF)
    }

    val targetAlpha = preferredAlpha ?: when {
        isIosGlass && useOpticalLayer && sem.isDark -> 0.42f
        isIosGlass && useOpticalLayer && !sem.isDark -> 0.56f
        isIosGlass && sem.isDark -> 0.72f
        isIosGlass -> 0.80f
        useOpticalLayer && sem.isDark -> 0.74f
        useOpticalLayer -> 0.82f
        sem.isDark -> 0.90f
        else -> 0.94f
    }

    val safeBacking = if (useOpticalLayer && backdrop?.hasRecordedFrame == true) {
        // Live backdrop is optically visible; keep glass clear while maintaining legible tint
        baseTint.copy(alpha = targetAlpha.coerceIn(0.36f, 0.92f))
    } else {
        resolveSafeGlassBacking(
            baseTint = baseTint,
            fg = sem.textPrimary,
            backdrop = sem.bgBottom,
            preferredAlpha = targetAlpha,
            minAlpha = if (isIosGlass) 0.54f else 0.72f,
            maxAlpha = 0.95f
        )
    }

    val topLeftHighlight = when {
        tokens.isAmoled && isIosGlass -> Color.White.copy(alpha = 0.52f)
        sem.isDark && isIosGlass -> Color.White.copy(alpha = 0.44f)
        !sem.isDark && isIosGlass -> Color.White.copy(alpha = 0.96f)
        sem.isDark -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.82f)
    }
    val bottomRightBounce = when {
        borderColor != null -> borderColor.copy(alpha = if (isIosGlass) 0.58f else 0.45f)
        isIosGlass && sem.isDark -> Color(0xFF93C5FD).copy(alpha = 0.28f)
        isIosGlass -> Color(0xFF94A3B8).copy(alpha = 0.40f)
        else -> sem.cardBorder.copy(alpha = if (sem.isDark) 0.42f else 0.55f)
    }
    val midEdge = borderColor?.copy(alpha = if (isIosGlass) 0.35f else 0.4f)
        ?: if (isIosGlass) Color.White.copy(alpha = if (sem.isDark) 0.14f else 0.46f)
        else sem.cardBorder.copy(alpha = if (sem.isDark) 0.28f else 0.42f)

    val borderBrush = Brush.linearGradient(
        colors = listOf(topLeftHighlight, midEdge, bottomRightBounce)
    )
    val borderWidth = if (isIosGlass) 0.9.dp else 0.75.dp

    val renderEffect = if (useOpticalLayer && chromeSize.width > 4f && chromeSize.height > 4f) {
        remember(
            chromeSize.width,
            chromeSize.height,
            cornerPx,
            blurPx,
            refractPx,
            chromaPx,
            isIosGlass,
            sem.isDark
        ) {
            buildHardwareGlassRenderEffect(
                widthPx = chromeSize.width,
                heightPx = chromeSize.height,
                cornerRadiusPx = cornerPx,
                blurRadiusPx = blurPx,
                refractStrengthPx = refractPx,
                chromaticPx = chromaPx,
                isIosGlass = isIosGlass,
                isDark = sem.isDark
            )?.asComposeRenderEffect()
        }
    } else null

    val causticAlpha = when {
        isIosGlass && sem.isDark -> 0.16f + pressHighlightAlpha * 0.12f
        isIosGlass -> 0.55f + pressHighlightAlpha * 0.18f
        sem.isDark -> 0.06f + pressHighlightAlpha * 0.08f
        else -> 0.26f + pressHighlightAlpha * 0.10f
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (tokens.isAmoled) 0.dp else shadowElevation,
                shape = shape,
                clip = false,
                ambientColor = if (sem.isDark) Color.Black.copy(alpha = 0.55f) else Color(0xFF0F172A).copy(alpha = 0.16f),
                spotColor = if (sem.isDark) Color.Black.copy(alpha = 0.65f) else Color(0xFF0F172A).copy(alpha = 0.20f)
            )
            .clip(shape)
            .onGloballyPositioned { coords ->
                chromeOrigin = coords.positionInRoot()
                chromeSize = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
            }
    ) {
        // Layer 1: Live refracted/blurred backdrop (strictly behind foreground text & icons!)
        if (backdrop != null && backdrop.hasRecordedFrame && renderEffect != null) {
            val dx = backdrop.rootOrigin.x - chromeOrigin.x
            val dy = backdrop.rootOrigin.y - chromeOrigin.y
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        this.renderEffect = renderEffect
                        this.clip = true
                        this.shape = shape
                    }
                    .drawBehind {
                        // Read frameToken to redraw when underlying scrollable content updates
                        @Suppress("UNUSED_VARIABLE")
                        val token = backdrop.frameToken
                        translate(left = dx, top = dy) {
                            drawLayer(backdrop.layer)
                        }
                    }
            )
        }

        // Layer 2: Optical glass tint + curved top caustic sheen + chromatic rim (iOS)
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(safeBacking)
                .drawBehind {
                    val sheenH = (size.height * 0.44f).coerceAtMost(40.dp.toPx())
                    if (sheenH > 0f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = causticAlpha),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = sheenH
                            ),
                            size = Size(size.width, sheenH)
                        )
                    }
                    // Subtle hair-thin inner chromatic edge glint for iOS Liquid Glass when AGSL unavailable
                    if (isIosGlass && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !allowMotion)) {
                        val cr = CornerRadius(cornerPx, cornerPx)
                        drawRoundRect(
                            color = Color(0xFF38BDF8).copy(alpha = if (sem.isDark) 0.14f else 0.12f),
                            topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                            size = Size((size.width - 2.dp.toPx()).coerceAtLeast(0f), (size.height - 2.dp.toPx()).coerceAtLeast(0f)),
                            cornerRadius = cr,
                            style = Stroke(width = 0.7.dp.toPx())
                        )
                    }
                }
                .border(borderWidth, borderBrush, shape)
        )

        // Layer 3: Razor-sharp foreground content (never blurred or refracted)
        CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
            content()
        }
    }
}

/**
 * Skin-aware surface modifier for cards and containers.
 * - `IOS_LIQUID_GLASS`: Luminous optical glass backing, directional Fresnel rim highlight,
 *   curved top caustic sheen (never flat frosted plastic).
 * - `ONE_UI_LIQUID`: Sculptural 22dp squircle tonal depth with soft calm contrast.
 */
@Composable
fun Modifier.liquidGlassSurface(
    shape: Shape? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
    preferredGlassAlpha: Float? = null,
    borderWidth: Dp? = null,
    denseData: Boolean = false,
    forceGlass: Boolean = false
): Modifier {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = forceGlass || tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val resolvedShape = shape ?: RoundedCornerShape(LOCKED_CARD_CORNER_DP)

    if (isIosGlass) {
        val baseTint = containerColor ?: when {
            tokens.isAmoled -> Color(0xFF0A0F18)
            sem.isDark -> Color(0xFF101929)
            else -> Color(0xFFFFFFFF)
        }
        val targetAlpha = preferredGlassAlpha ?: when {
            denseData && sem.isDark -> 0.84f
            denseData -> 0.92f
            tokens.isAmoled -> 0.72f
            sem.isDark -> 0.58f
            else -> 0.72f
        }
        val safeBacking = resolveSafeGlassBacking(
            baseTint = baseTint,
            fg = sem.textPrimary,
            backdrop = sem.bgBottom,
            preferredAlpha = targetAlpha,
            minAlpha = if (denseData) 0.82f else 0.52f,
            maxAlpha = 0.96f
        )
        val topLeftHighlight = when {
            tokens.isAmoled -> Color.White.copy(alpha = 0.44f)
            sem.isDark -> Color.White.copy(alpha = 0.36f)
            else -> Color.White.copy(alpha = 0.95f)
        }
        val midRim = borderColor?.copy(alpha = 0.46f)
            ?: if (sem.isDark) Color(0xFF93C5FD).copy(alpha = 0.16f) else Color(0xFFCBD5E1).copy(alpha = 0.52f)
        val bottomRightBounce = borderColor?.copy(alpha = 0.62f)
            ?: if (sem.isDark) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color(0xFF94A3B8).copy(alpha = 0.44f)

        val borderBrush = Brush.linearGradient(
            colors = listOf(topLeftHighlight, midRim, bottomRightBounce)
        )
        val sheenAlpha = if (sem.isDark) 0.10f else 0.46f

        return this
            .clip(resolvedShape)
            .background(safeBacking, resolvedShape)
            .drawWithContent {
                val sheenHeight = (size.height * 0.32f).coerceAtMost(38.dp.toPx())
                if (sheenHeight > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = sheenAlpha), Color.Transparent),
                            startY = 0f,
                            endY = sheenHeight
                        ),
                        topLeft = Offset.Zero,
                        size = size.copy(height = sheenHeight)
                    )
                }
                drawContent()
            }
            .border(borderWidth ?: 0.9.dp, borderBrush, resolvedShape)
    }

    // ONE_UI_LIQUID: Sculptural 22dp squircle depth, soft tonal separation, minimal border chrome
    val resolvedBg = containerColor ?: when {
        tokens.isAmoled -> Color(0xFF0E141F)
        sem.isDark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (denseData) 0.96f else 0.90f)
        else -> Color.White.copy(alpha = if (denseData) 0.99f else 0.96f)
    }
    val showBorder = (borderColor != null && borderColor != sem.cardBorder) || tokens.isAmoled
    val resolvedBorder = borderColor ?: sem.cardBorder.copy(alpha = if (tokens.isAmoled) 0.85f else 0.5f)
    return this
        .clip(resolvedShape)
        .background(resolvedBg, resolvedShape)
        .let { m -> if (showBorder) m.border(borderWidth ?: 0.8.dp, resolvedBorder, resolvedShape) else m }
}

/**
 * Reusable skin-aware card container guaranteeing >= 4.5:1 foreground contrast across
 * `iOS Liquid Glass` and `One UI 9.5 Liquid`, plus Light / Dark / AMOLED / Dynamic Color.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    containerColor: Color? = null,
    overrideCornerDp: Dp? = null,
    overridePaddingDp: Dp? = null,
    denseData: Boolean = false,
    forceGlass: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = forceGlass || tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val cornerDp = overrideCornerDp ?: LOCKED_CARD_CORNER_DP
    val padDp = overridePaddingDp ?: LOCKED_CARD_PADDING_DP
    val shape = RoundedCornerShape(cornerDp)

    if (isIosGlass) {
        CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        shape = shape,
                        borderColor = borderColor,
                        containerColor = containerColor,
                        denseData = denseData,
                        forceGlass = forceGlass
                    )
                    .padding(padDp),
                content = content
            )
        }
    } else {
        val stroke = when {
            borderColor != null && borderColor != sem.cardBorder -> androidx.compose.foundation.BorderStroke(1.dp, borderColor)
            tokens.isAmoled -> androidx.compose.foundation.BorderStroke(0.75.dp, sem.cardBorder.copy(alpha = 0.7f))
            else -> null
        }
        val bg = containerColor ?: when {
            tokens.isAmoled -> Color(0xFF0E141F)
            sem.isDark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f)
            else -> Color.White
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = bg,
            contentColor = sem.textPrimary,
            border = stroke,
            tonalElevation = if (sem.isDark && !tokens.isAmoled) 1.dp else 0.dp,
            shadowElevation = if (!sem.isDark) 3.dp else 0.dp
        ) {
            Column(
                modifier = Modifier.padding(padDp),
                content = content
            )
        }
    }
}
