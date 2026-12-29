package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors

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
 * Frosted liquid-glass floating pill navigation bar with spring-sliding active indicator,
 * crisp never-blurred icons/labels, narrow-screen label sizing (~360dp safe), and live
 * clearance measurement reported via [onClearanceMeasured].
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
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .onSizeChanged { sz ->
                val measured = with(density) { sz.height.toDp() }
                onClearanceMeasured(measured + 12.dp)
            },
        contentAlignment = Alignment.Center
    ) {
        val capsuleShape = RoundedCornerShape(30.dp)
        Box(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .shadow(
                    elevation = if (sem.isDark) 10.dp else 12.dp,
                    shape = capsuleShape,
                    clip = false
                )
                .liquidGlassSurface(
                    shape = capsuleShape,
                    containerColor = sem.bottomBarBg,
                    preferredGlassAlpha = if (sem.isDark) 0.80f else 0.88f,
                    forceGlass = true
                )
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            CompositionLocalProvider(LocalContentColor provides sem.textPrimary) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    val slotWidth = maxWidth / items.size
                    val targetOffset = slotWidth * safeIndex
                    val indicatorOffset by animateDpAsState(
                        targetValue = targetOffset,
                        animationSpec = if (allowMotion) {
                            spring(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        } else {
                            snap()
                        },
                        label = "floating_tab_pill_offset"
                    )

                    // Sliding active pill indicator
                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(slotWidth)
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    )

                    // Foreground tab items (100% razor-sharp)
                    Row(
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        items.forEachIndexed { idx, item ->
                            val active = idx == safeIndex
                            val tint = if (active) MaterialTheme.colorScheme.primary else sem.textSecondary
                            val interactionSource = remember { MutableInteractionSource() }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(24.dp))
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
                                    .padding(horizontal = 2.dp)
                                    .testTag(item.testTag),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (active) item.activeIcon else item.inactiveIcon,
                                    contentDescription = item.label,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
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
}
