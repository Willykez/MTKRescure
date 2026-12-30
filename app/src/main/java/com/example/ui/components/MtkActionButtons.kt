package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.settings.MotionLevel
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.contrastForeground

@Composable
fun MtkPrimaryActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    brush: Brush? = null,
    contentColor: Color = contrastForeground(MaterialTheme.colorScheme.primary)
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val haptics = LocalHapticFeedback.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && allowMotion) 0.97f else 1f,
        animationSpec = if (allowMotion) spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium) else snap(),
        label = "primary_btn_scale"
    )
    val shape = RoundedCornerShape(18.dp)
    val resolvedBrush = if (!enabled) {
        SolidColor(sem.slateButton.copy(alpha = 0.65f))
    } else {
        brush ?: Brush.horizontalGradient(
            listOf(MaterialTheme.colorScheme.primary, sem.indigo)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(resolvedBrush)
    ) {
        Button(
            onClick = {
                if (tokens.state.hapticsEnabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
            enabled = enabled,
            interactionSource = interactionSource,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = contentColor,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = sem.textMuted
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MtkSecondaryActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    accentColor: Color? = null
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val haptics = LocalHapticFeedback.current
    val allowMotion = tokens.state.motionLevel == MotionLevel.FULL
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && allowMotion) 0.97f else 1f,
        animationSpec = if (allowMotion) spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium) else snap(),
        label = "secondary_btn_scale"
    )
    val shape = RoundedCornerShape(18.dp)
    val fg = accentColor ?: MaterialTheme.colorScheme.onSurface
    val border = accentColor?.copy(alpha = 0.55f) ?: sem.cardBorder

    OutlinedButton(
        onClick = {
            if (tokens.state.hapticsEnabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = shape,
        border = BorderStroke(1.dp, if (enabled) border else sem.cardBorder.copy(alpha = 0.5f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = fg,
            disabledContentColor = sem.mutedText
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MtkDangerActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    warningTone: Boolean = false
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(18.dp)
    val accent = if (warningTone) sem.warning else sem.danger
    val container = if (warningTone) sem.warningContainer else sem.dangerContainer

    Button(
        onClick = {
            if (tokens.state.hapticsEnabled) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            onClick()
        },
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = accent,
            disabledContainerColor = sem.slateButton.copy(alpha = 0.4f),
            disabledContentColor = sem.mutedText
        ),
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) 0.7f else 0.25f)),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
