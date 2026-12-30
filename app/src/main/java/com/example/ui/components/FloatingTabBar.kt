package com.example.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.Spring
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.styropyr0.prismal.components.LocalPrismalBottomTabHighlightedIndex
import com.styropyr0.prismal.components.PrismalGlassBottomTab
import com.styropyr0.prismal.components.PrismalGlassBottomTabs
import com.styropyr0.prismal.specular.PrismalSpecular
import kotlin.math.abs
import kotlin.math.roundToInt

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
 * Floating Pill navigation bar for the 3-tab shell (`Device`, `Flash`, `Console`).
 *
 * - **`IOS_LIQUID_GLASS` + `MotionLevel.FULL`**: uses the authentic **`PrismalGlassBottomTabs`**
 *   from `styropyr0/PrismalAGSL v1.0.9` with `PrismalSpringMotion`, live nested-glass magnifying
 *   droplet refraction, RGB chromatic dispersion, shrinking backdrop inside the lens, and
 *   `LocalPrismalBottomTabHighlightedIndex` so highlight tracks the droplet smoothly during drag.
 * - **`ONE_UI_LIQUID` / `MotionLevel.REDUCED`**: renders a sculptural calm sliding pill inside
 *   [LiquidGlassChromeBox], using `translationX` + `rememberUpdatedState` so dragging never
 *   restarts `pointerInput` mid-gesture or stalls between tabs.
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
    val density = LocalDensity.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val backdropState = LocalLiquidChromeBackdrop.current ?: LocalLiquidGlassBackdrop.current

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
        if (isIosGlass && allowMotion && backdropState != null) {
            val isLight = !sem.isDark
            val barContainerColor = when {
                tokens.isAmoled -> Color(0xFF070B12).copy(alpha = 0.56f)
                isLight -> Color(0xFFF6F9FF).copy(alpha = 0.52f)
                else -> Color(0xFF0D1728).copy(alpha = 0.44f)
            }
            val dropletTint = ContrastVerifier.ensureContrast(
                preferredFg = MaterialTheme.colorScheme.primary,
                background = if (isLight) Color(0xFFF4F7FD) else Color(0xFF142238),
                minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
            )
            val inactiveColor = if (isLight) Color(0xFF334155) else Color(0xFFD5E0F0)

            PrismalGlassBottomTabs(
                selectedTabIndex = { safeIndex },
                onTabSelected = onSelectIndex,
                backdrop = backdropState.layer,
                tabsCount = items.size,
                tintDropletContent = true,
                dropletContentTint = dropletTint,
                specular = {
                    PrismalSpecular(
                        width = 0.9.dp,
                        blurRadius = 0.45.dp,
                        alpha = if (isLight) 0.92f else 0.80f
                    )
                },
                blurRadius = 4.dp,
                refractionHeight = 16.dp,
                refractionAmount = 28.dp,
                dropletBlurRadius = 2.dp,
                dropletChromaticAberration = 0.55f,
                dropletRefractionHeight = 14.dp,
                dropletRefractionAmount = 16.dp,
                dropletContentScaleX = 0.90f,
                dropletContentScaleY = 0.90f,
                pressGlow = 0.72f,
                renderWithLowOverhead = true,
                hapticFeedback = tokens.state.hapticsEnabled,
                isLightTheme = isLight,
                containerColorOverride = barContainerColor,
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
            ) {
                items.forEachIndexed { idx, item ->
                    val highlightedIndex = LocalPrismalBottomTabHighlightedIndex.current()
                    val active = highlightedIndex == idx
                    val fg = if (active) dropletTint else inactiveColor
                    PrismalGlassBottomTab(
                        onClick = { onSelectIndex(idx) },
                        modifier = Modifier.testTag(item.testTag)
                    ) {
                        Icon(
                            imageVector = if (active) item.activeIcon else item.inactiveIcon,
                            contentDescription = item.label,
                            tint = fg,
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
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            OneUiSlidingFloatingTabBar(
                items = items,
                selectedIndex = safeIndex,
                onSelectIndex = onSelectIndex,
                allowMotion = allowMotion,
                hapticsEnabled = tokens.state.hapticsEnabled,
                isIosReduced = isIosGlass
            )
        }
    }
}

@Composable
private fun OneUiSlidingFloatingTabBar(
    items: List<FloatingTabItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    allowMotion: Boolean,
    hapticsEnabled: Boolean,
    isIosReduced: Boolean
) {
    val sem = LocalTelemetryColors.current
    val haptics = LocalHapticFeedback.current
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentHaptics by rememberUpdatedState(hapticsEnabled)
    val currentSelected by rememberUpdatedState(selectedIndex)

    var isDragging by remember { mutableStateOf(false) }
    var dragIndexFloat by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var lastHapticIdx by remember { mutableIntStateOf(selectedIndex) }
    var pressedIndex by remember { mutableIntStateOf(-1) }

    val targetIndex = if (isDragging) dragIndexFloat else selectedIndex.toFloat()
    val animatedIndex by animateFloatAsState(
        targetValue = targetIndex,
        animationSpec = when {
            isDragging || !allowMotion -> snap()
            isIosReduced -> spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
            else -> spring(
                dampingRatio = 0.80f,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "one_ui_tab_index"
    )

    val pressSheen by animateFloatAsState(
        targetValue = if (isDragging || pressedIndex >= 0) 1f else 0f,
        animationSpec = if (allowMotion) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "one_ui_tab_sheen"
    )

    val capsuleShape = RoundedCornerShape(32.dp)
    val pillShape = RoundedCornerShape(27.dp)

    val activeBg = if (isIosReduced) {
        if (sem.isDark) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
        else Color.White.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val activeTint = ContrastVerifier.ensureContrast(
        preferredFg = MaterialTheme.colorScheme.primary,
        background = if (isIosReduced) {
            if (sem.isDark) Color(0xFF142238) else Color(0xFFF6F9FE)
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
    )
    val inactiveTint = ContrastVerifier.ensureContrast(
        preferredFg = sem.textSecondary,
        background = if (sem.isDark) Color(0xFF121A2B) else Color(0xFFF5F7FC),
        minRatio = ContrastVerifier.MIN_NORMAL_TEXT_RATIO
    )
    val pillBorder = if (isIosReduced) {
        Brush.linearGradient(
            if (sem.isDark) {
                listOf(Color.White.copy(alpha = 0.36f), MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
            } else {
                listOf(Color.White, Color(0xFF94A3B8).copy(alpha = 0.34f))
            }
        )
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = if (sem.isDark) 0.30f else 0.22f),
                MaterialTheme.colorScheme.primary.copy(alpha = if (sem.isDark) 0.14f else 0.10f)
            )
        )
    }

    LiquidGlassChromeBox(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
        shape = capsuleShape,
        cornerRadiusDp = 32.dp,
        refractionHeightDp = 16.dp,
        refractionAmountDp = 22.dp,
        chromaticAberration = 0f,
        blurRadiusDp = 10.dp,
        shadowElevation = if (sem.isDark) 10.dp else 12.dp,
        pressHighlightAlpha = pressSheen
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .height(54.dp)
                // Keyed only on items.size so changing selectedIndex mid-drag NEVER cancels the gesture!
                .pointerInput(items.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val frac = ((offset.x / w) * items.size - 0.5f)
                                .coerceIn(0f, (items.size - 1).toFloat())
                            isDragging = true
                            dragIndexFloat = frac
                            lastHapticIdx = currentSelected
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val frac = ((change.position.x / w) * items.size - 0.5f)
                                .coerceIn(0f, (items.size - 1).toFloat())
                            dragIndexFloat = frac
                            val nearest = frac.roundToInt().coerceIn(0, items.lastIndex)
                            if (nearest != lastHapticIdx) {
                                lastHapticIdx = nearest
                                if (currentHaptics) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        },
                        onDragEnd = {
                            val nearest = dragIndexFloat.roundToInt().coerceIn(0, items.lastIndex)
                            isDragging = false
                            currentOnSelect(nearest)
                        },
                        onDragCancel = {
                            isDragging = false
                            dragIndexFloat = currentSelected.toFloat()
                        }
                    )
                }
        ) {
            val slotWidth = maxWidth / items.size
            val slotWidthPx = constraints.maxWidth.toFloat() / items.size
            val travelDelta = abs(animatedIndex - targetIndex)
            // Gel motion: the pill stretches with the distance still to travel and lifts under a finger.
            val stretch = if (allowMotion) travelDelta.coerceAtMost(1f) else 0f
            val lift = if (allowMotion) pressSheen * 0.04f else 0f
            val pillScaleX = 1f + stretch * 0.24f + lift
            val pillScaleY = 1f - stretch * 0.12f + lift

            Box(
                modifier = Modifier
                    .width(slotWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = animatedIndex * slotWidthPx
                        scaleX = pillScaleX
                        scaleY = pillScaleY
                    }
                    .padding(horizontal = 2.dp, vertical = 1.dp)
                    .clip(pillShape)
                    .background(activeBg, pillShape)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (sem.isDark) 0.14f else 0.55f),
                            0.55f to Color.Transparent
                        ),
                        pillShape
                    )
                    .border(0.75.dp, pillBorder, pillShape)
            )

            val highlighted = if (isDragging) dragIndexFloat.roundToInt().coerceIn(0, items.lastIndex) else selectedIndex

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start
            ) {
                items.forEachIndexed { idx, item ->
                    val active = idx == highlighted
                    val tint = if (active) activeTint else inactiveTint
                    val interactionSource = remember { MutableInteractionSource() }
                    val pressed by interactionSource.collectIsPressedAsState()
                    LaunchedEffect(pressed) {
                        if (pressed) pressedIndex = idx else if (pressedIndex == idx) pressedIndex = -1
                    }
                    val itemScale by animateFloatAsState(
                        targetValue = if (pressed && allowMotion) 0.95f else 1f,
                        animationSpec = if (allowMotion) spring(stiffness = Spring.StiffnessMedium) else snap(),
                        label = "one_ui_item_scale_$idx"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .graphicsLayer {
                                scaleX = itemScale
                                scaleY = itemScale
                            }
                            .clip(pillShape)
                            .semantics { selected = idx == selectedIndex }
                            .clickable(
                                role = Role.Tab,
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true, color = MaterialTheme.colorScheme.primary),
                                onClick = {
                                    if (idx != selectedIndex && hapticsEnabled) {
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
                            contentDescription = null,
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
