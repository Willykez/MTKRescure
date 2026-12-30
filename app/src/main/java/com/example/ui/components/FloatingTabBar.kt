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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import kotlin.math.abs

/**
 * Dynamically measured bottom bar clearance (pill height + outer margins + safe breathing room)
 * exposed to every scrollable screen so zero rows or buttons are ever hidden beneath the floating pill.
 */
val LocalBottomBarClearance = staticCompositionLocalOf<Dp> { 0.dp }

@Immutable
data class FloatingTabItem(
    val id: String,
    val label: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
    val testTag: String
)

/**
 * True optical floating pill navigation bar for the 3-tab unified shell (Device, Flash, Console).
 * - Uses [LiquidGlassChromeBox] so scrolling content optically refracts behind the pill (API 33+ AGSL,
 *   API 31–32 RenderEffect blur, API < 31 / Reduced clean translucent glass).
 * - `IOS_LIQUID_GLASS`: Clear magnifying lens droplet capsule with elastic spring stretch,
 *   caustic highlight sheen, and smooth touch-drag scrubbing across tabs.
 * - `ONE_UI_LIQUID`: Sculptural calm sliding pill with gentle spring settle and soft press scale.
 */
@Composable
fun FloatingTabBar(
    items: List<FloatingTabItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onClearanceMeasured: (Dp) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(safeIndex.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(safeIndex) }
    var pressedIndex by remember { mutableIntStateOf(-1) }

    val pressSheen by animateFloatAsState(
        targetValue = if (isDragging || pressedIndex >= 0) 1f else 0f,
        animationSpec = if (allowMotion) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "tab_bar_press_sheen"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .onSizeChanged { sz ->
                val measured = with(density) { sz.height.toDp() }
                onClearanceMeasured(measured + 14.dp)
            },
        contentAlignment = Alignment.Center
    ) {
        val capsuleShape = RoundedCornerShape(32.dp)
        LiquidGlassChromeBox(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth(),
            shape = capsuleShape,
            cornerRadiusDp = 32.dp,
            refractionStrengthDp = if (isIosGlass) 8.5.dp else 0.dp,
            chromaticAmountDp = if (isIosGlass) 1.8.dp else 0.dp,
            blurRadiusDp = if (isIosGlass) 7.dp else 10.dp,
            shadowElevation = if (sem.isDark) 12.dp else 14.dp,
            pressHighlightAlpha = pressSheen
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .height(54.dp)
                    .pointerInput(items.size, safeIndex, tokens.state.hapticsEnabled) {
                        var widthPx = size.width.toFloat().coerceAtLeast(1f)
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                widthPx = size.width.toFloat().coerceAtLeast(1f)
                                isDragging = true
                                val frac = ((offset.x / widthPx) * items.size - 0.5f)
                                    .coerceIn(0f, (items.size - 1).toFloat())
                                dragFraction = frac
                                lastHapticIndex = safeIndex
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                widthPx = size.width.toFloat().coerceAtLeast(1f)
                                val frac = ((change.position.x / widthPx) * items.size - 0.5f)
                                    .coerceIn(0f, (items.size - 1).toFloat())
                                dragFraction = frac
                                val nearest = frac.toInt().let { base ->
                                    if (frac - base >= 0.5f) (base + 1).coerceAtMost(items.lastIndex) else base.coerceAtLeast(0)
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
                                val nearest = dragFraction.toInt().let { base ->
                                    if (dragFraction - base >= 0.5f) (base + 1).coerceAtMost(items.lastIndex) else base.coerceAtLeast(0)
                                }
                                if (nearest != safeIndex) {
                                    onSelectIndex(nearest)
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                            }
                        )
                    }
            ) {
                val slotWidth = maxWidth / items.size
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
                            dampingRatio = 0.80f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    },
                    label = "floating_tab_pill_offset"
                )

                // Elastic mercury droplet bulge while moving or scrubbing (iOS Liquid Glass)
                val travelDelta = abs((animatedOffset / slotWidth) - targetIndexFloat)
                val dropletScaleX by animateFloatAsState(
                    targetValue = if (!allowMotion) 1f else when {
                        isDragging && isIosGlass -> 1.07f
                        isIosGlass && travelDelta > 0.04f -> 1.08f
                        isDragging -> 1.03f
                        else -> 1f
                    },
                    animationSpec = if (allowMotion) {
                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                    } else snap(),
                    label = "droplet_scale_x"
                )
                val dropletScaleY by animateFloatAsState(
                    targetValue = if (!allowMotion) 1f else when {
                        isDragging && isIosGlass -> 1.05f
                        isIosGlass && travelDelta > 0.04f -> 0.94f
                        else -> 1f
                    },
                    animationSpec = if (allowMotion) {
                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                    } else snap(),
                    label = "droplet_scale_y"
                )

                val dropletShape = RoundedCornerShape(27.dp)
                val activeFill = if (isIosGlass) {
                    if (sem.isDark) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                    } else {
                        Color.White.copy(alpha = 0.78f)
                    }
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }

                val dropletBorder = if (isIosGlass) {
                    Brush.linearGradient(
                        colors = if (sem.isDark) {
                            listOf(
                                Color.White.copy(alpha = 0.42f + pressSheen * 0.2f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.36f),
                                Color(0xFF93C5FD).copy(alpha = 0.28f)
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

                // Sliding clear lens droplet / pill indicator
                Box(
                    modifier = Modifier
                        .offset(x = animatedOffset)
                        .width(slotWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                        .graphicsLayer {
                            scaleX = dropletScaleX
                            scaleY = dropletScaleY
                        }
                        .clip(dropletShape)
                        .background(activeFill, dropletShape)
                        .drawBehind {
                            if (isIosGlass) {
                                // Subtle curved lens top sheen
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
                                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                                )
                            }
                        }
                        .border(if (isIosGlass) 0.85.dp else 0.6.dp, dropletBorder, dropletShape)
                )

                val activeTint = ContrastVerifier.ensureContrast(
                    preferredFg = MaterialTheme.colorScheme.primary,
                    background = if (isIosGlass) {
                        if (sem.isDark) Color(0xFF192841) else Color(0xFFF3F7FD)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
                )

                // Foreground tab items (always 100% crisp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    items.forEachIndexed { idx, item ->
                        val active = idx == safeIndex
                        val tint = if (active) activeTint else sem.textSecondary
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        androidx.compose.runtime.LaunchedEffect(pressed) {
                            if (pressed) {
                                pressedIndex = idx
                            } else if (pressedIndex == idx) {
                                pressedIndex = -1
                            }
                        }

                        val itemScale by animateFloatAsState(
                            targetValue = if (pressed && allowMotion) 0.94f else 1f,
                            animationSpec = if (allowMotion) spring(stiffness = Spring.StiffnessMedium) else snap(),
                            label = "tab_item_scale_$idx"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = itemScale
                                    scaleY = itemScale
                                }
                                .clip(dropletShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(bounded = true, color = MaterialTheme.colorScheme.primary),
                                    onClick = {
                                        if (idx != safeIndex && tokens.state.hapticsEnabled) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelectIndex(idx)
                                    }
                                )
                                .padding(horizontal = 4.dp)
                                .testTag(item.testTag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (active) item.activeIcon else item.inactiveIcon,
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    letterSpacing = 0.sp
                                ),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
