package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// Exact MtkRescue Slate / Navy Telemetry Palette
val MtkBgTop = Color(0xFF090F1A)
val MtkBgBottom = Color(0xFF0D1522)
val MtkCardSurface = Color(0xFF141E2E)
val MtkCardSurfaceHigh = Color(0xFF1B283D)
val MtkCardBorder = Color(0xFF243247)
val MtkBottomBarSurface = Color(0xFF0C1320)
val MtkBottomBarDivider = Color(0xFF1E2B3E)
val MtkTerminalBg = Color(0xFF0B111C)

// Accents
val MtkPrimaryBlue = Color(0xFF4F86F7)
val MtkPrimaryIndigo = Color(0xFF6366F1)
val MtkPrimaryBlueContainer = Color(0xFF162A4C)

val MtkTeal = Color(0xFF22D3A6)
val MtkEmerald = Color(0xFF22C55E)
val MtkEmeraldContainer = Color(0xFF0E2C24)

val MtkAmber = Color(0xFFF59E0B)
val MtkAmberDeep = Color(0xFFEA8C1B)
val MtkAmberContainer = Color(0xFF33230A)

val MtkRed = Color(0xFFEF4444)
val MtkRedContainer = Color(0xFF341418)

val MtkPurple = Color(0xFF818CF8)
val MtkPurpleDeep = Color(0xFF312E81)
val MtkPurpleContainer = Color(0xFF1E1B4B)

val MtkBromCyan = Color(0xFF06B6D4)
val MtkBromContainer = Color(0xFF0C2B3B)

val MtkSlateSurface = Color(0xFF243247)
val MtkTextPrimary = Color(0xFFF1F5F9)
val MtkTextSecondary = Color(0xFF94A3B8)
val MtkTextMuted = Color(0xFF64748B)

// Reusable Theme Gradients
val MtkAppBackgroundBrush: Brush = Brush.verticalGradient(
    colors = listOf(MtkBgTop, MtkBgBottom)
)

val MtkSendDaGradientBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkPrimaryBlue, MtkPrimaryIndigo)
)

val MtkAmberActionBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkAmber, MtkAmberDeep)
)

val MtkEmeraldActionBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkEmerald, MtkTeal)
)

val MtkDaBannerBrush: Brush = Brush.linearGradient(
    colors = listOf(Color(0xFF1A1C3A), Color(0xFF282058), Color(0xFF182236))
)

@Immutable
data class TelemetrySemanticColors(
    val ok: Color = MtkEmerald,
    val okTeal: Color = MtkTeal,
    val okContainer: Color = MtkEmeraldContainer,
    val warning: Color = MtkAmber,
    val warningDeep: Color = MtkAmberDeep,
    val warningContainer: Color = MtkAmberContainer,
    val danger: Color = MtkRed,
    val dangerContainer: Color = MtkRedContainer,
    val cancel: Color = MtkAmber,
    val cancelContainer: Color = MtkAmberContainer,
    val authBlocked: Color = Color(0xFFFB923C),
    val authBlockedContainer: Color = Color(0xFF341E0E),
    val brom: Color = MtkBromCyan,
    val bromContainer: Color = MtkBromContainer,
    val blue: Color = MtkPrimaryBlue,
    val indigo: Color = MtkPrimaryIndigo,
    val blueContainer: Color = MtkPrimaryBlueContainer,
    val slateButton: Color = MtkSlateSurface,
    val consoleBg: Color = MtkTerminalBg,
    val cardBorder: Color = MtkCardBorder,
    val bottomBarBg: Color = MtkBottomBarSurface,
    val bottomBarDivider: Color = MtkBottomBarDivider,
    val mutedText: Color = MtkTextMuted
)

val LocalTelemetryColors = staticCompositionLocalOf { TelemetrySemanticColors() }

private val MtkDarkColorScheme = darkColorScheme(
    primary = MtkPrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = MtkPrimaryBlueContainer,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = MtkAmber,
    onSecondary = Color(0xFF1C1300),
    secondaryContainer = MtkAmberContainer,
    onSecondaryContainer = MtkAmber,
    tertiary = MtkTeal,
    onTertiary = Color(0xFF04221B),
    tertiaryContainer = MtkEmeraldContainer,
    onTertiaryContainer = MtkTeal,
    error = MtkRed,
    onError = Color.White,
    errorContainer = MtkRedContainer,
    onErrorContainer = Color(0xFFFECACA),
    background = MtkBgTop,
    onBackground = MtkTextPrimary,
    surface = MtkBgBottom,
    onSurface = MtkTextPrimary,
    surfaceVariant = MtkCardSurface,
    onSurfaceVariant = MtkTextSecondary,
    surfaceContainerLowest = MtkTerminalBg,
    surfaceContainerLow = MtkBottomBarSurface,
    surfaceContainer = MtkCardSurface,
    surfaceContainerHigh = MtkCardSurfaceHigh,
    surfaceContainerHighest = MtkSlateSurface,
    outline = MtkCardBorder,
    outlineVariant = Color(0xFF1E2B3E)
)

val MtkShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MtkRescueTheme(
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(LocalContext.current)
    } else {
        MtkDarkColorScheme
    }

    val semantics = TelemetrySemanticColors()
    CompositionLocalProvider(LocalTelemetryColors provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MtkTypography,
            shapes = MtkShapes,
            content = content
        )
    }
}
