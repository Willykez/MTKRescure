package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.styropyr0.prismal.components.PrismalSegmentedControl
import com.styropyr0.prismal.specular.PrismalSpecular
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Optical segmented switch used across Flash modes, Console tabs, and Settings controls.
 *
 * - **`IOS_LIQUID_GLASS` + `MotionLevel.FULL`**: renders the authentic **`PrismalSegmentedControl`**
 *   from `styropyr0/PrismalAGSL v1.0.9`, expanding into a magnifying liquid-glass droplet with
 *   real edge refraction and chromatic dispersion on press/drag.
 * - **`ONE_UI_LIQUID` / `MotionLevel.REDUCED`**: renders a calm spring-sliding pill using
 *   `translationX` + `rememberUpdatedState` (never restarts `pointerInput` mid-drag) with
 *   `>= 4.5:1` active label contrast across every theme/accent.
 */
@Composable
fun LiquidSegmentedSwitch(
    labels: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String? = null,
    solidActivePill: Boolean = true
) {
    if (labels.isEmpty()) return
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val safeIndex = selectedIndex.coerceIn(0, labels.lastIndex)
    val backdropState = LocalLiquidGlassBackdrop.current

    if (isIosGlass && allowMotion && backdropState != null) {
        val isLight = !sem.isDark
        val trackCol = when {
            tokens.isAmoled -> Color(0xFF141C2A).copy(alpha = 0.68f)
            isLight -> Color(0xFF787880).copy(alpha = 0.16f)
            else -> Color(0xFF0E1B30).copy(alpha = 0.46f)
        }
        val thumbCol = if (solidActivePill) {
            MaterialTheme.colorScheme.primary.copy(alpha = if (isLight) 0.24f else 0.30f)
        } else if (isLight) {
            Color.White.copy(alpha = 0.88f)
        } else {
            Color.White.copy(alpha = 0.20f)
        }
        val txtColor = if (isLight) Color(0xFF0F172A) else Color(0xFFF1F5F9)

        PrismalSegmentedControl(
            labels = labels,
            selectedIndex = safeIndex,
            onSelected = onSelectIndex,
            backdrop = backdropState.layer,
            textStyle = MaterialTheme.typography.labelMedium.copy(
                fontSize = if (labels.size >= 5) 10.5.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp
            ),
            textColor = txtColor,
            trackColor = trackCol,
            thumbColor = thumbCol,
            height = 46.dp,
            magnification = 1.24f,
            dropletTrackScale = 0.94f,
            chromaticAberration = 0.38f,
            specular = {
                PrismalSpecular(
                    width = 0.9.dp,
                    blurRadius = 0.45.dp,
                    alpha = if (isLight) 0.90f else 0.78f
                )
            },
            hapticFeedback = tokens.state.hapticsEnabled,
            isLightTheme = isLight,
            modifier = modifier
                .fillMaxWidth()
                .let { m -> if (testTagPrefix != null) m.testTag(testTagPrefix) else m }
        )
        return
    }

    val haptics = LocalHapticFeedback.current
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentHaptics by rememberUpdatedState(tokens.state.hapticsEnabled)
    val currentSelected by rememberUpdatedState(safeIndex)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(safeIndex.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(safeIndex) }

    val trackShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(12.dp)

    val trackBg = when {
        tokens.isAmoled -> Color(0xFF101622)
        sem.isDark -> Color(0xFF141C2B)
        else -> Color(0xFFEAEFF6)
    }
    val trackBorder = Brush.linearGradient(
        colors = listOf(sem.cardBorder.copy(alpha = 0.55f), sem.cardBorder.copy(alpha = 0.35f))
    )

    val primary = MaterialTheme.colorScheme.primary
    val activeBg = if (solidActivePill) primary else MaterialTheme.colorScheme.primaryContainer
    val activeFg = if (solidActivePill) {
        ContrastVerifier.bestForegroundFor(primary)
    } else {
        ContrastVerifier.ensureContrast(
            preferredFg = primary,
            background = MaterialTheme.colorScheme.primaryContainer,
            minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
        )
    }
    val inactiveFg = ContrastVerifier.ensureContrast(
        preferredFg = sem.textSecondary,
        background = trackBg.copy(alpha = 1f),
        minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(trackShape)
            .background(trackBg, trackShape)
            .border(0.8.dp, trackBorder, trackShape)
            .padding(4.dp)
            // Keyed only on labels.size so changing selectedIndex mid-drag NEVER cancels the gesture
            .pointerInput(labels.size) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        isDragging = true
                        dragFraction = ((offset.x / w) * labels.size - 0.5f)
                            .coerceIn(0f, (labels.size - 1).toFloat())
                        lastHapticIndex = currentSelected
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val frac = ((change.position.x / w) * labels.size - 0.5f)
                            .coerceIn(0f, (labels.size - 1).toFloat())
                        dragFraction = frac
                        val nearest = frac.roundToInt().coerceIn(0, labels.lastIndex)
                        if (nearest != lastHapticIndex) {
                            lastHapticIndex = nearest
                            if (currentHaptics) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
                    onDragEnd = {
                        val nearest = dragFraction.roundToInt().coerceIn(0, labels.lastIndex)
                        isDragging = false
                        currentOnSelect(nearest)
                    },
                    onDragCancel = {
                        isDragging = false
                        dragFraction = currentSelected.toFloat()
                    }
                )
            }
    ) {
        val slotWidth = maxWidth / labels.size
        val slotWidthPx = constraints.maxWidth.toFloat() / labels.size
        val targetIndexFloat = if (isDragging) dragFraction else safeIndex.toFloat()

        val animatedIndex by animateFloatAsState(
            targetValue = targetIndexFloat,
            animationSpec = when {
                isDragging || !allowMotion -> snap()
                isIosGlass -> spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
                else -> spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                )
            },
            label = "segmented_index"
        )

        val delta = abs(animatedIndex - targetIndexFloat)
        val scaleX by animateFloatAsState(
            targetValue = if (!allowMotion) 1f else if (isIosGlass && (isDragging || delta > 0.04f)) 1.05f else 1f,
            animationSpec = if (allowMotion) spring(dampingRatio = Spring.DampingRatioMediumBouncy) else snap(),
            label = "segmented_scale_x"
        )

        Box(
            modifier = Modifier
                .width(slotWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = animatedIndex * slotWidthPx
                    this.scaleX = scaleX
                }
                .clip(pillShape)
                .background(activeBg, pillShape)
                .drawBehind {
                    if (isIosGlass) {
                        val sheenH = size.height * 0.48f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.White.copy(alpha = if (solidActivePill) 0.24f else 0.42f), Color.Transparent),
                                startY = 0f,
                                endY = sheenH
                            ),
                            topLeft = Offset.Zero,
                            size = Size(size.width, sheenH),
                            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                        )
                    }
                }
                .border(
                    width = 0.75.dp,
                    color = if (solidActivePill) Color.White.copy(alpha = if (isIosGlass) 0.34f else 0.16f)
                    else primary.copy(alpha = 0.28f),
                    shape = pillShape
                )
        )

        val highlighted = if (isDragging) dragFraction.roundToInt().coerceIn(0, labels.lastIndex) else safeIndex
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            labels.forEachIndexed { idx, label ->
                val active = idx == highlighted
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true, color = primary),
                            onClick = {
                                if (idx != safeIndex && tokens.state.hapticsEnabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelectIndex(idx)
                            }
                        )
                        .let { m -> if (testTagPrefix != null) m.testTag("${testTagPrefix}_$idx") else m },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            letterSpacing = 0.sp
                        ),
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) activeFg else inactiveFg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}
