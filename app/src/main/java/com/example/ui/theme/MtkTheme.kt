package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.core.settings.AccentPreset
import com.example.core.settings.AppAppearanceState
import com.example.core.settings.MotionLevel
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import com.example.ui.components.rememberAmbientBlurredBackdrop

// Canonical Telemetry Palette (Dark Slate / Navy defaults)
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

/**
 * Luminance-aware foreground color for filled buttons, selected chips, badges, and swatches.
 * Returns deep navy ink on bright accents (amber, cyan, emerald, light dynamic hues)
 * and crisp white on dark/saturated accents.
 */
fun contrastForeground(bg: Color): Color = ContrastVerifier.bestForegroundFor(bg)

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
    val mutedText: Color = MtkTextMuted,
    val textPrimary: Color = MtkTextPrimary,
    val textSecondary: Color = MtkTextSecondary,
    val textMuted: Color = MtkTextMuted,
    val surfaceCard: Color = MtkCardSurface,
    val surfaceElevated: Color = MtkCardSurfaceHigh,
    val surfaceSubtle: Color = MtkTerminalBg,
    val borderHairline: Color = MtkCardBorder,
    val borderStrong: Color = Color(0xFF334155),
    val isDark: Boolean = true,
    val glassHighlight: Color = Color(0x28FFFFFF),
    val bgTop: Color = MtkBgTop,
    val bgBottom: Color = MtkBgBottom
)

@Immutable
data class AppearanceRuntimeTokens(
    val state: AppAppearanceState = AppAppearanceState(),
    val isDark: Boolean = true,
    val cardCornerDp: Dp = 14.dp,
    val cardPaddingDp: Dp = 14.dp,
    val sectionSpacingDp: Dp = 11.dp,
    val horizontalGutterDp: Dp = 14.dp,
    val extraBottomPadding: Dp = 0.dp
)

val LocalTelemetryColors = staticCompositionLocalOf { TelemetrySemanticColors() }
val LocalAppearanceTokens = staticCompositionLocalOf { AppearanceRuntimeTokens() }

private fun buildDarkColorScheme(
    accent: Color,
    secondaryAccent: Color,
    amoled: Boolean
): ColorScheme {
    val bgTop = if (amoled) Color(0xFF000000) else MtkBgTop
    val bgBottom = if (amoled) Color(0xFF020408) else MtkBgBottom
    val card = if (amoled) Color(0xFF0B0F16) else MtkCardSurface
    val cardHigh = if (amoled) Color(0xFF141B26) else MtkCardSurfaceHigh
    val console = if (amoled) Color(0xFF04060A) else MtkTerminalBg
    val border = if (amoled) Color(0xFF1F2A3A) else MtkCardBorder
    val accentContainer = accent.copy(alpha = if (amoled) 0.24f else 0.18f)
    return darkColorScheme(
        primary = accent,
        onPrimary = contrastForeground(accent),
        primaryContainer = accentContainer,
        onPrimaryContainer = Color(0xFFEFF6FF),
        secondary = secondaryAccent,
        onSecondary = contrastForeground(secondaryAccent),
        secondaryContainer = MtkAmberContainer,
        onSecondaryContainer = MtkAmber,
        tertiary = MtkTeal,
        onTertiary = contrastForeground(MtkTeal),
        tertiaryContainer = MtkEmeraldContainer,
        onTertiaryContainer = MtkTeal,
        error = MtkRed,
        onError = contrastForeground(MtkRed),
        errorContainer = MtkRedContainer,
        onErrorContainer = Color(0xFFFECACA),
        background = bgTop,
        onBackground = MtkTextPrimary,
        surface = bgBottom,
        onSurface = MtkTextPrimary,
        surfaceVariant = card,
        onSurfaceVariant = MtkTextSecondary,
        surfaceContainerLowest = console,
        surfaceContainerLow = if (amoled) Color(0xFF06090F) else MtkBottomBarSurface,
        surfaceContainer = card,
        surfaceContainerHigh = cardHigh,
        surfaceContainerHighest = if (amoled) Color(0xFF1C2636) else MtkSlateSurface,
        outline = border,
        outlineVariant = if (amoled) Color(0xFF161F2D) else Color(0xFF1E2B3E)
    )
}

private fun buildLightColorScheme(
    accent: Color,
    secondaryAccent: Color
): ColorScheme {
    val bgTop = Color(0xFFF4F7FB)
    val bgBottom = Color(0xFFEBF0F7)
    val card = Color(0xFFFFFFFF)
    val cardHigh = Color(0xFFF1F5FA)
    val border = Color(0xFFD5DFEC)
    val primaryDark = darkenForLightBg(accent)
    val secondaryDark = darkenForLightBg(secondaryAccent)
    val tertiaryLight = Color(0xFF059669)
    val errorLight = Color(0xFFDC2626)
    return lightColorScheme(
        primary = primaryDark,
        onPrimary = contrastForeground(primaryDark),
        primaryContainer = primaryDark.copy(alpha = 0.14f),
        onPrimaryContainer = primaryDark,
        secondary = secondaryDark,
        onSecondary = contrastForeground(secondaryDark),
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF92400E),
        tertiary = tertiaryLight,
        onTertiary = contrastForeground(tertiaryLight),
        tertiaryContainer = Color(0xFFD1FAE5),
        onTertiaryContainer = Color(0xFF065F46),
        error = errorLight,
        onError = contrastForeground(errorLight),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF991B1B),
        background = bgTop,
        onBackground = Color(0xFF0F172A),
        surface = bgBottom,
        onSurface = Color(0xFF0F172A),
        surfaceVariant = cardHigh,
        onSurfaceVariant = Color(0xFF475569),
        surfaceContainerLowest = Color(0xFFE8EEF6),
        surfaceContainerLow = Color(0xFFF8FAFD),
        surfaceContainer = card,
        surfaceContainerHigh = cardHigh,
        surfaceContainerHighest = Color(0xFFE2E8F0),
        outline = border,
        outlineVariant = Color(0xFFE2E8F0)
    )
}

private fun darkenForLightBg(color: Color): Color {
    return if (color.luminance() > 0.45f) {
        Color(
            red = (color.red * 0.68f).coerceIn(0f, 1f),
            green = (color.green * 0.68f).coerceIn(0f, 1f),
            blue = (color.blue * 0.68f).coerceIn(0f, 1f),
            alpha = 1f
        )
    } else {
        color
    }
}

private fun buildSemanticColors(
    isDark: Boolean,
    amoled: Boolean,
    primaryAccent: Color,
    secondaryAccent: Color
): TelemetrySemanticColors {
    return if (isDark) {
        TelemetrySemanticColors(
            ok = MtkEmerald,
            okTeal = MtkTeal,
            okContainer = if (amoled) Color(0xFF071F19) else MtkEmeraldContainer,
            warning = MtkAmber,
            warningDeep = MtkAmberDeep,
            warningContainer = if (amoled) Color(0xFF241705) else MtkAmberContainer,
            danger = MtkRed,
            dangerContainer = if (amoled) Color(0xFF260C10) else MtkRedContainer,
            cancel = MtkAmber,
            cancelContainer = if (amoled) Color(0xFF241705) else MtkAmberContainer,
            authBlocked = Color(0xFFFB923C),
            authBlockedContainer = if (amoled) Color(0xFF261408) else Color(0xFF341E0E),
            brom = MtkBromCyan,
            bromContainer = if (amoled) Color(0xFF071C26) else MtkBromContainer,
            blue = primaryAccent,
            indigo = secondaryAccent,
            blueContainer = primaryAccent.copy(alpha = if (amoled) 0.24f else 0.18f),
            slateButton = if (amoled) Color(0xFF141C28) else MtkSlateSurface,
            consoleBg = if (amoled) Color(0xFF04060A) else MtkTerminalBg,
            cardBorder = if (amoled) Color(0xFF1F2A3A) else MtkCardBorder,
            bottomBarBg = if (amoled) Color(0xFF06090F) else MtkBottomBarSurface,
            bottomBarDivider = if (amoled) Color(0xFF161F2D) else MtkBottomBarDivider,
            mutedText = MtkTextMuted,
            textPrimary = MtkTextPrimary,
            textSecondary = if (amoled) Color(0xFFA8B7CC) else MtkTextSecondary,
            textMuted = MtkTextMuted,
            surfaceCard = if (amoled) Color(0xFF0B0F16) else MtkCardSurface,
            surfaceElevated = if (amoled) Color(0xFF141B26) else MtkCardSurfaceHigh,
            surfaceSubtle = if (amoled) Color(0xFF04060A) else MtkTerminalBg,
            borderHairline = if (amoled) Color(0xFF1F2A3A) else MtkCardBorder,
            borderStrong = if (amoled) Color(0xFF2D3B50) else Color(0xFF334155),
            isDark = true,
            glassHighlight = Color(0x2EFFFFFF),
            bgTop = if (amoled) Color.Black else MtkBgTop,
            bgBottom = if (amoled) Color(0xFF03060B) else MtkBgBottom
        )
    } else {
        // High-contrast WCAG-safe semantic colors on Light backgrounds
        val accentLight = darkenForLightBg(primaryAccent)
        val indigoLight = darkenForLightBg(secondaryAccent)
        TelemetrySemanticColors(
            ok = Color(0xFF059669),
            okTeal = Color(0xFF0D9488),
            okContainer = Color(0xFFD1FAE5),
            warning = Color(0xFFB45309),
            warningDeep = Color(0xFF92400E),
            warningContainer = Color(0xFFFEF3C7),
            danger = Color(0xFFDC2626),
            dangerContainer = Color(0xFFFEE2E2),
            cancel = Color(0xFFB45309),
            cancelContainer = Color(0xFFFEF3C7),
            authBlocked = Color(0xFFC2410C),
            authBlockedContainer = Color(0xFFFFEDD5),
            brom = Color(0xFF0284C7),
            bromContainer = Color(0xFFE0F2FE),
            blue = accentLight,
            indigo = indigoLight,
            blueContainer = accentLight.copy(alpha = 0.14f),
            slateButton = Color(0xFFE2E8F0),
            consoleBg = Color(0xFFEDF2F8),
            cardBorder = Color(0xFFD5DFEC),
            bottomBarBg = Color(0xFFFFFFFF),
            bottomBarDivider = Color(0xFFE2E8F0),
            mutedText = Color(0xFF64748B),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF475569),
            textMuted = Color(0xFF64748B),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFF1F5FA),
            surfaceSubtle = Color(0xFFE8EEF6),
            borderHairline = Color(0xFFD5DFEC),
            borderStrong = Color(0xFFB8C7DC),
            isDark = false,
            glassHighlight = Color(0xB8FFFFFF),
            bgTop = Color(0xFFF4F7FB),
            bgBottom = Color(0xFFE8EFF8)
        )
    }
}

private fun buildLightConsoleSafeSemantics(base: TelemetrySemanticColors): TelemetrySemanticColors {
    return base.copy(consoleBg = Color(0xFFEDF2F8))
}

@Composable
fun MtkRescueTheme(
    appearance: AppAppearanceState = AppAppearanceState(),
    extraBottomPadding: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK, ThemeMode.AMOLED_BLACK -> true
        ThemeMode.LIGHT -> false
    }
    val isAmoled = appearance.themeMode == ThemeMode.AMOLED_BLACK
    val context = LocalContext.current
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseScheme = when {
        appearance.useDynamicColor && supportsDynamic && isDark -> {
            val dyn = dynamicDarkColorScheme(context)
            val safeDyn = dyn.copy(
                onPrimary = contrastForeground(dyn.primary),
                onSecondary = contrastForeground(dyn.secondary),
                onTertiary = contrastForeground(dyn.tertiary),
                onBackground = MtkTextPrimary,
                onSurface = MtkTextPrimary
            )
            if (isAmoled) {
                safeDyn.copy(
                    background = Color.Black,
                    surface = Color(0xFF03060B),
                    surfaceContainerLowest = Color(0xFF04060A),
                    surfaceContainerLow = Color(0xFF06090F),
                    surfaceContainer = Color(0xFF0B0F16),
                    surfaceContainerHigh = Color(0xFF141B26),
                    surfaceContainerHighest = Color(0xFF1C2636)
                )
            } else safeDyn
        }
        appearance.useDynamicColor && supportsDynamic && !isDark -> {
            val dyn = dynamicLightColorScheme(context)
            dyn.copy(
                onPrimary = contrastForeground(dyn.primary),
                onSecondary = contrastForeground(dyn.secondary),
                onTertiary = contrastForeground(dyn.tertiary),
                onBackground = Color(0xFF0F172A),
                onSurface = Color(0xFF0F172A)
            )
        }
        isDark -> buildDarkColorScheme(
            accent = appearance.accentPreset.color,
            secondaryAccent = appearance.accentPreset.secondaryColor,
            amoled = isAmoled
        )
        else -> buildLightColorScheme(
            accent = appearance.accentPreset.color,
            secondaryAccent = appearance.accentPreset.secondaryColor
        )
    }

    val effectiveAccent = if (appearance.useDynamicColor && supportsDynamic) {
        baseScheme.primary
    } else {
        appearance.accentPreset.color
    }
    val effectiveSecondary = if (appearance.useDynamicColor && supportsDynamic) {
        baseScheme.tertiary
    } else {
        appearance.accentPreset.secondaryColor
    }

    val rawSemantics = buildSemanticColors(
        isDark = isDark,
        amoled = isAmoled,
        primaryAccent = effectiveAccent,
        secondaryAccent = effectiveSecondary
    )
    val baseSemantics = if (isDark) rawSemantics else buildLightConsoleSafeSemantics(rawSemantics)
    val semantics = ContrastVerifier.verifyAndAdjustSemantics(
        base = baseSemantics,
        surfaceBg = baseScheme.background
    )

    val cornerDp = appearance.cornerScale.radiusDp.dp
    val shapes = Shapes(
        extraSmall = RoundedCornerShape((appearance.cornerScale.radiusDp * 0.45f).coerceAtLeast(4f).dp),
        small = RoundedCornerShape((appearance.cornerScale.radiusDp * 0.72f).coerceAtLeast(6f).dp),
        medium = RoundedCornerShape(cornerDp),
        large = RoundedCornerShape((appearance.cornerScale.radiusDp + 4f).coerceAtMost(28f).dp),
        extraLarge = RoundedCornerShape((appearance.cornerScale.radiusDp + 10f).coerceAtMost(32f).dp)
    )

    val runtimeTokens = AppearanceRuntimeTokens(
        state = appearance,
        isDark = isDark,
        cardCornerDp = cornerDp,
        cardPaddingDp = appearance.density.cardPaddingDp.dp,
        sectionSpacingDp = appearance.density.sectionSpacingDp.dp,
        horizontalGutterDp = appearance.density.horizontalGutterDp.dp,
        extraBottomPadding = extraBottomPadding
    )

    // Keep status & navigation bar icons crisp in both Light and Dark/AMOLED themes
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(
        LocalTelemetryColors provides semantics,
        LocalAppearanceTokens provides runtimeTokens
    ) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = MtkTypography,
            shapes = shapes
        ) {
            CompositionLocalProvider(
                LocalContentColor provides baseScheme.onBackground,
                content = content
            )
        }
    }
}

@Composable
fun mtkSwitchColors(
    checkedTrackColor: Color = MaterialTheme.colorScheme.primary
): SwitchColors {
    val sem = LocalTelemetryColors.current
    return SwitchDefaults.colors(
        checkedThumbColor = contrastForeground(checkedTrackColor),
        checkedTrackColor = checkedTrackColor,
        checkedBorderColor = checkedTrackColor,
        uncheckedThumbColor = sem.textSecondary,
        uncheckedTrackColor = sem.surfaceSubtle,
        uncheckedBorderColor = sem.borderStrong,
        disabledCheckedThumbColor = sem.textMuted,
        disabledCheckedTrackColor = checkedTrackColor.copy(alpha = 0.35f),
        disabledUncheckedThumbColor = sem.textMuted.copy(alpha = 0.6f),
        disabledUncheckedTrackColor = sem.surfaceSubtle.copy(alpha = 0.5f),
        disabledUncheckedBorderColor = sem.borderHairline
    )
}

@Composable
fun mtkCheckboxColors(): CheckboxColors {
    val sem = LocalTelemetryColors.current
    val primary = MaterialTheme.colorScheme.primary
    return CheckboxDefaults.colors(
        checkedColor = primary,
        checkmarkColor = contrastForeground(primary),
        uncheckedColor = sem.borderStrong,
        disabledCheckedColor = sem.textMuted.copy(alpha = 0.45f),
        disabledUncheckedColor = sem.borderHairline
    )
}

@Composable
fun mtkTextFieldColors(): TextFieldColors {
    val sem = LocalTelemetryColors.current
    val scheme = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = scheme.onSurface,
        unfocusedTextColor = scheme.onSurface,
        disabledTextColor = sem.textMuted,
        focusedContainerColor = sem.consoleBg,
        unfocusedContainerColor = sem.consoleBg,
        disabledContainerColor = sem.surfaceSubtle.copy(alpha = 0.55f),
        cursorColor = scheme.primary,
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = sem.cardBorder,
        errorBorderColor = sem.danger,
        focusedLabelColor = scheme.primary,
        unfocusedLabelColor = sem.textSecondary,
        focusedPlaceholderColor = sem.textMuted,
        unfocusedPlaceholderColor = sem.textMuted,
        focusedLeadingIconColor = scheme.primary,
        unfocusedLeadingIconColor = sem.textSecondary,
        focusedTrailingIconColor = scheme.onSurface,
        unfocusedTrailingIconColor = sem.textSecondary
    )
}

/**
 * Skin-aware app root backdrop.
 * For TRANSLUCENT_GLASS, renders subtle ambient radial orbs behind razor-sharp UI content.
 * Decorative orb blur is applied ONLY on API 31+ (RenderEffect); API < 31 uses clean alpha gradients.
 */
@Composable
fun MtkThemeBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val animate = tokens.state.motionLevel == MotionLevel.FULL
    val topColor by animateColorAsState(
        targetValue = if (tokens.state.useDynamicColor) MaterialTheme.colorScheme.background else sem.bgTop,
        animationSpec = tween(if (animate) 280 else 0),
        label = "bg_top"
    )
    val bottomColor by animateColorAsState(
        targetValue = if (tokens.state.useDynamicColor) MaterialTheme.colorScheme.surface else sem.bgBottom,
        animationSpec = tween(if (animate) 280 else 0),
        label = "bg_bottom"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
    ) {
        if (tokens.state.visualSkin == VisualSkin.TRANSLUCENT_GLASS) {
            val accent = MaterialTheme.colorScheme.primary
            val useHardwareOrbBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                tokens.state.motionLevel == MotionLevel.FULL

            if (useHardwareOrbBlur) {
                val orbModifier = Modifier
                    .fillMaxSize()
                    .blur(64.dp)
                val orbAlpha = if (sem.isDark) 0.22f else 0.16f
                val tealAlpha = if (sem.isDark) 0.16f else 0.12f
                Canvas(modifier = orbModifier) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = orbAlpha), Color.Transparent),
                            center = Offset(size.width * 0.15f, size.height * 0.12f),
                            radius = size.maxDimension * 0.42f
                        ),
                        radius = size.maxDimension * 0.42f,
                        center = Offset(size.width * 0.15f, size.height * 0.12f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sem.okTeal.copy(alpha = tealAlpha), Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.42f),
                            radius = size.maxDimension * 0.36f
                        ),
                        radius = size.maxDimension * 0.36f,
                        center = Offset(size.width * 0.88f, size.height * 0.42f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sem.indigo.copy(alpha = orbAlpha * 0.85f), Color.Transparent),
                            center = Offset(size.width * 0.25f, size.height * 0.85f),
                            radius = size.maxDimension * 0.38f
                        ),
                        radius = size.maxDimension * 0.38f,
                        center = Offset(size.width * 0.25f, size.height * 0.85f)
                    )
                }
            } else {
                // API 24-30 or REDUCED motion: render cached downscaled SoftwareBlur bitmap
                val blurredBackdrop = rememberAmbientBlurredBackdrop(
                    themeMode = tokens.state.themeMode,
                    isDark = sem.isDark,
                    visualSkin = tokens.state.visualSkin,
                    bgTop = topColor,
                    bgBottom = bottomColor,
                    primary = accent,
                    secondary = sem.indigo,
                    teal = sem.okTeal
                )
                if (blurredBackdrop != null) {
                    Image(
                        bitmap = blurredBackdrop,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val orbAlpha = if (sem.isDark) 0.18f else 0.12f
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accent.copy(alpha = orbAlpha), Color.Transparent),
                                center = Offset(size.width * 0.16f, size.height * 0.14f),
                                radius = size.maxDimension * 0.48f
                            ),
                            radius = size.maxDimension * 0.48f,
                            center = Offset(size.width * 0.16f, size.height * 0.14f)
                        )
                    }
                }
            }
        }
        content()
    }
}
