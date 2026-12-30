package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.settings.MotionLevel
import com.example.core.settings.VisualSkin
import com.example.ui.theme.LocalAppearanceTokens
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.mtkSwitchColors
import com.styropyr0.prismal.components.PrismalGlassSlider
import com.styropyr0.prismal.components.PrismalGlassToggle

/**
 * Skin-aware toggle wrapping `PrismalGlassToggle` (PrismalAGSL v1.0.9) on `IOS_LIQUID_GLASS` +
 * `MotionLevel.FULL`, and crisp Material 3 `Switch` on `ONE_UI_LIQUID` / `MotionLevel.REDUCED`.
 */
@Composable
fun LiquidSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = Color.Unspecified
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val usePrismal = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS &&
        tokens.state.motionLevel == MotionLevel.FULL
    val backdrop = LocalLiquidGlassBackdrop.current

    if (usePrismal && backdrop != null) {
        Box(
            modifier = modifier.heightIn(min = 48.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            PrismalGlassToggle(
                selected = { checked },
                onSelect = onCheckedChange,
                backdrop = backdrop.layer,
                hapticFeedback = tokens.state.hapticsEnabled,
                accentColor = if (accentColor != Color.Unspecified) accentColor else MaterialTheme.colorScheme.primary,
                isLightTheme = !sem.isDark
            )
        }
    } else {
        val colors = if (accentColor != Color.Unspecified) {
            mtkSwitchColors(checkedTrackColor = accentColor)
        } else {
            mtkSwitchColors()
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = colors,
            modifier = modifier
        )
    }
}

/**
 * Skin-aware slider wrapping `PrismalGlassSlider` (PrismalAGSL v1.0.9) on `IOS_LIQUID_GLASS` +
 * `MotionLevel.FULL`, and Material 3 `Slider` on `ONE_UI_LIQUID` / `MotionLevel.REDUCED`.
 */
@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val usePrismal = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS &&
        tokens.state.motionLevel == MotionLevel.FULL
    val backdrop = LocalLiquidGlassBackdrop.current

    if (usePrismal && backdrop != null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            PrismalGlassSlider(
                value = { value },
                onValueChange = onValueChange,
                valueRange = valueRange,
                visibilityThreshold = 0.05f,
                backdrop = backdrop.layer,
                hapticFeedback = tokens.state.hapticsEnabled,
                accentColor = MaterialTheme.colorScheme.primary,
                isLightTheme = !sem.isDark,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ),
            modifier = modifier.fillMaxWidth()
        )
    }
}
