package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.settings.MotionLevel
import com.example.ui.theme.LocalAppearanceTokens

/**
 * Reusable semantic status pill with optional breathing live indicator dot.
 * Automatically disables pulsing animations when motionLevel == MotionLevel.REDUCED.
 */
@Composable
fun MtkStatusPill(
    label: String,
    accentColor: Color,
    containerColor: Color = accentColor.copy(alpha = 0.14f),
    pulsing: Boolean = false,
    showDot: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppearanceTokens.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL && pulsing

    val animBg by animateColorAsState(
        targetValue = containerColor,
        animationSpec = tween(if (tokens.state.motionLevel == MotionLevel.FULL) 220 else 0),
        label = "pill_bg"
    )
    val animFg by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(if (tokens.state.motionLevel == MotionLevel.FULL) 220 else 0),
        label = "pill_fg"
    )

    val dotAlpha = if (allowMotion) {
        val transition = rememberInfiniteTransition(label = "status_pill_pulse")
        val a by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(820), RepeatMode.Reverse),
            label = "status_pill_dot"
        )
        a
    } else {
        1f
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(animBg)
            .border(1.dp, animFg.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(animFg)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = animFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
