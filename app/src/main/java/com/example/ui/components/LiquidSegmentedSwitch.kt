package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.offset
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
import kotlin.math.abs

/**
 * Spring-animated optical segmented switch used across Flash modes, Console tabs, and Settings controls.
 * Guarantees >= 48.dp touch target height, >= 4.5:1 active label contrast across every theme/accent,
 * elastic droplet stretch on `IOS_LIQUID_GLASS`, and silky calm spring sliding on `ONE_UI_LIQUID`.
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
    val haptics = LocalHapticFeedback.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val safeIndex = selectedIndex.coerceIn(0, labels.lastIndex)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(safeIndex.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(safeIndex) }

    val trackShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(12.dp)

    val trackBg = when {
        tokens.isAmoled && isIosGlass -> Color(0xFF0B111C).copy(alpha = 0.85f)
        tokens.isAmoled -> Color(0xFF101622)
        sem.isDark && isIosGlass -> Color(0xFF101A2C).copy(alpha = 0.62f)
        sem.isDark -> Color(0xFF141C2B)
        isIosGlass -> Color(0xFFE7EEF7).copy(alpha = 0.72f)
        else -> Color(0xFFEAEFF6)
    }

    val trackBorder = if (isIosGlass) {
        Brush.linearGradient(
            colors = if (sem.isDark) {
                listOf(Color.White.copy(alpha = 0.24f), Color(0xFF93C5FD).copy(alpha = 0.14f))
            } else {
                listOf(Color.White.copy(alpha = 0.90f), Color(0xFF94A3B8).copy(alpha = 0.30f))
            }
        )
    } else {
        Brush.linearGradient(
            colors = listOf(sem.cardBorder.copy(alpha = 0.55f), sem.cardBorder.copy(alpha = 0.35f))
        )
    }

    val primary = MaterialTheme.colorScheme.primary
    val activeBg = if (solidActivePill) {
        primary
    } else if (isIosGlass) {
        if (sem.isDark) primary.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.90f)
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val activeFg = if (solidActivePill) {
        ContrastVerifier.bestForegroundFor(primary)
    } else {
        ContrastVerifier.ensureContrast(
            preferredFg = primary,
            background = if (isIosGlass && !sem.isDark) Color(0xFFF6F9FE) else MaterialTheme.colorScheme.primaryContainer,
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
            .pointerInput(labels.size, safeIndex, tokens.state.hapticsEnabled) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        isDragging = true
                        dragFraction = ((offset.x / w) * labels.size - 0.5f)
                            .coerceIn(0f, (labels.size - 1).toFloat())
                        lastHapticIndex = safeIndex
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val frac = ((change.position.x / w) * labels.size - 0.5f)
                            .coerceIn(0f, (labels.size - 1).toFloat())
                        dragFraction = frac
                        val nearest = frac.toInt().let { b ->
                            if (frac - b >= 0.5f) (b + 1).coerceAtMost(labels.lastIndex) else b.coerceAtLeast(0)
                        }
                        if (nearest != lastHapticIndex) {
                            lastHapticIndex = nearest
                            if (tokens.state.hapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectIndex(nearest)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val nearest = dragFraction.toInt().let { b ->
                            if (dragFraction - b >= 0.5f) (b + 1).coerceAtMost(labels.lastIndex) else b.coerceAtLeast(0)
                        }
                        if (nearest != safeIndex) {
                            onSelectIndex(nearest)
                        }
                    },
                    onDragCancel = { isDragging = false }
                )
            }
    ) {
        val slotWidth = maxWidth / labels.size
        val targetIndexFloat = if (isDragging) dragFraction else safeIndex.toFloat()

        val animatedOffset by animateDpAsState(
            targetValue = slotWidth * targetIndexFloat,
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
            label = "segmented_offset"
        )

        val delta = abs((animatedOffset / slotWidth) - targetIndexFloat)
        val scaleX by animateFloatAsState(
            targetValue = if (!allowMotion) 1f else if (isIosGlass && (isDragging || delta > 0.04f)) 1.05f else 1f,
            animationSpec = if (allowMotion) spring(dampingRatio = Spring.DampingRatioMediumBouncy) else snap(),
            label = "segmented_scale_x"
        )

        // Active sliding capsule
        Box(
            modifier = Modifier
                .offset(x = animatedOffset)
                .width(slotWidth)
                .fillMaxHeight()
                .graphicsLayer { this.scaleX = scaleX }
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            labels.forEachIndexed { idx, label ->
                val active = idx == safeIndex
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
