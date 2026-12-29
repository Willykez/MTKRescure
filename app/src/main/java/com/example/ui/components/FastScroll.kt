package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.settings.MotionLevel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Pure-Compose draggable scrubber overlay for any [LazyListState].
 *
 * - Visible only when list meaningfully overflows.
 * - Auto-fades after ~1.5s idle unless actively dragged.
 * - Fires subtle haptic ticks when crossing index buckets (if enabled).
 * - Guards all math against empty lists, zero viewport height, and divide-by-zero.
 */
@Composable
fun LazyListFastScroll(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    topInset: Dp = 4.dp,
    headerOffsetItems: Int = 0,
    bubbleText: (dataIndex: Int) -> String = { "${it + 1}" },
    bubbleDotColor: ((dataIndex: Int) -> Color?)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var activeVisible by remember { mutableStateOf(false) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }

    val thumbHeightPx = with(density) { 44.dp.toPx() }

    val listOverflow by remember(itemCount) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo.size
            itemCount > 6 && total > visible + 2 && info.viewportSize.height > 0
        }
    }

    val scrollFraction by remember(itemCount, headerOffsetItems) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo.size
            val maxIndex = (total - visible).coerceAtLeast(1)
            if (total <= visible || total <= 0) 0f
            else (listState.firstVisibleItemIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
        }
    }

    val effectiveFraction = if (isDragging) dragFraction else scrollFraction

    val currentDataIndex by remember(itemCount, headerOffsetItems) {
        derivedStateOf {
            if (itemCount <= 0) 0
            else {
                val raw = if (isDragging) {
                    (dragFraction * (itemCount - 1)).roundToInt()
                } else {
                    (listState.firstVisibleItemIndex - headerOffsetItems)
                }
                raw.coerceIn(0, itemCount - 1)
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress, isDragging, listOverflow) {
        if (!listOverflow) {
            activeVisible = false
            return@LaunchedEffect
        }
        if (listState.isScrollInProgress || isDragging) {
            activeVisible = true
        } else if (activeVisible) {
            delay(1500L)
            activeVisible = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (listOverflow && (activeVisible || isDragging)) 1f else 0f,
        animationSpec = tween(durationMillis = if (allowMotion) 180 else 0),
        label = "fast_scroll_alpha"
    )

    Box(modifier = modifier.fillMaxSize()) {
        content()

        if (listOverflow) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(top = topInset, bottom = bottomInset)
                    .width(28.dp)
                    .onSizeChanged { trackHeightPx = it.height.toFloat() }
                    .alpha(thumbAlpha)
                    .pointerInput(itemCount, headerOffsetItems, trackHeightPx) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                activeVisible = true
                                val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                                val frac = ((offset.y - thumbHeightPx * 0.5f) / usable).coerceIn(0f, 1f)
                                dragFraction = frac
                                if (itemCount > 0) {
                                    val targetData = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                                    val totalItems = listState.layoutInfo.totalItemsCount.coerceAtLeast(1)
                                    val targetScroll = (targetData + headerOffsetItems).coerceIn(0, totalItems - 1)
                                    lastHapticBucket = targetData
                                    scope.launch { listState.scrollToItem(targetScroll) }
                                }
                            },
                            onDragEnd = { isDragging = false },
                            onDragCancel = { isDragging = false },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                                val frac = ((change.position.y - thumbHeightPx * 0.5f) / usable).coerceIn(0f, 1f)
                                dragFraction = frac
                                if (itemCount > 0) {
                                    val targetData = (frac * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                                    val totalItems = listState.layoutInfo.totalItemsCount.coerceAtLeast(1)
                                    val targetScroll = (targetData + headerOffsetItems).coerceIn(0, totalItems - 1)
                                    val bucketStep = (itemCount / 24).coerceAtLeast(1)
                                    if (targetData / bucketStep != lastHapticBucket / bucketStep && tokens.state.hapticsEnabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    lastHapticBucket = targetData
                                    scope.launch { listState.scrollToItem(targetScroll) }
                                }
                            }
                        )
                    }
            ) {
                val usablePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
                val thumbY = (effectiveFraction * usablePx).roundToInt()

                // Subtle vertical track line
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 5.dp)
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(sem.cardBorder.copy(alpha = 0.4f), CircleShape)
                )

                // Draggable thumb pill
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(x = 0, y = thumbY) }
                        .padding(end = 2.dp)
                        .width(if (isDragging) 9.dp else 7.dp)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDragging) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                        )
                )

                // Callout bubble while actively dragging
                AnimatedVisibility(
                    visible = isDragging && itemCount > 0,
                    enter = fadeIn(tween(if (allowMotion) 100 else 0)),
                    exit = fadeOut(tween(if (allowMotion) 160 else 0)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset {
                            val bubbleOffsetY = (thumbY + 4).coerceAtLeast(0)
                            IntOffset(x = with(density) { -30.dp.roundToPx() }, y = bubbleOffsetY)
                        }
                ) {
                    val label = bubbleText(currentDataIndex)
                    val dotColor = bubbleDotColor?.invoke(currentDataIndex)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(sem.surfaceElevated)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (dotColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                        Text(
                            text = label,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = sem.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
