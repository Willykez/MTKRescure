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
import com.example.core.settings.AppAppearanceState
import com.example.core.settings.MotionLevel
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import com.example.ui.components.rememberAmbientBlurredBackdrop

// Hardcoded locked layout constants: Soft (22dp) + Comfortable + Floating Pill
val LOCKED_CARD_CORNER_DP: Dp = 22.dp
val LOCKED_CARD_PADDING_DP: Dp = 16.dp
val LOCKED_SECTION_SPACING_DP: Dp = 14.dp
val LOCKED_HORIZONTAL_GUTTER_DP: Dp = 16.dp

// Canonical Telemetry Palette (Dark Slate / Navy defaults)
val MtkBgTop = Color(0xFF070D17)
val MtkBgBottom = Color(0xFF0E1624)
val MtkCardSurface = Color(0xFF141E2E)
val MtkCardSurfaceHigh = Color(0xFF1B283D)
val MtkCardBorder = Color(0xFF25354B)
val MtkBottomBarSurface = Color(0xFF0C1422)
val MtkBottomBarDivider = Color(0xFF1E2B3E)
val MtkTerminalBg = Color(0xFF0A101B)

// Accents
val MtkPrimaryBlue = Color(0xFF4F86F7)
val MtkPrimaryIndigo = Color(0xFF6366F1)
val MtkPrimaryBlueContainer = Color(0xFF162A4C)

// Invariant Safety Colors (fixed across dynamic color & both skins)
val MtkTeal = Color(0xFF22D3A6)
val MtkEmerald = Color(0xFF22C55E)
val MtkEmeraldContainer = Color(0xFF0D2B22)

val MtkAmber = Color(0xFFF59E0B)
val MtkAmberDeep = Color(0xFFEA8C1B)
val MtkAmberContainer = Color(0xFF332208)

val MtkRed = Color(0xFFEF4444)
val MtkRedContainer = Color(0xFF341418)

val MtkBromCyan = Color(0xFF06B6D4)
val MtkBromContainer = Color(0xFF0C2B3B)

val MtkSlateSurface = Color(0xFF223045)
val MtkTextPrimary = Color(0xFFF1F5F9)
val MtkTextSecondary = Color(0xFF9FB0C7)
val MtkTextMuted = Color(0xFF6E8099)

// Reusable Action Gradients
val MtkSendDaGradientBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkPrimaryBlue, MtkPrimaryIndigo)
)

val MtkAmberActionBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkAmber, MtkAmberDeep)
)

val MtkEmeraldActionBrush: Brush = Brush.horizontalGradient(
    colors = listOf(MtkEmerald, MtkTeal)
)

/**
 * Luminance-aware foreground color for filled buttons, selected chips, badges, and swatches.
 * Guarantees >= 4.5:1 WCAG contrast on bright dynamic/preset accents as well as dark accents.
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
    val isAmoled: Boolean = false,
    val glassHighlight: Color = Color(0x36FFFFFF),
    val bgTop: Color = MtkBgTop,
    val bgBottom: Color = MtkBgBottom
)

@Immutable
data class AppearanceRuntimeTokens(
    val state: AppAppearanceState = AppAppearanceState(),
    val isDark: Boolean = true,
    val isAmoled: Boolean = false,
    val cardCornerDp: Dp = LOCKED_CARD_CORNER_DP,
    val cardPaddingDp: Dp = LOCKED_CARD_PADDING_DP,
    val sectionSpacingDp: Dp = LOCKED_SECTION_SPACING_DP,
    val horizontalGutterDp: Dp = LOCKED_HORIZONTAL_GUTTER_DP,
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
    val bgBottom = if (amoled) Color(0xFF000000) else MtkBgBottom
    val card = if (amoled) Color(0xFF0B0F17) else MtkCardSurface
    val cardHigh = if (amoled) Color(0xFF141B27) else MtkCardSurfaceHigh
    val console = if (amoled) Color(0xFF05070C) else MtkTerminalBg
    val border = if (amoled) Color(0xFF202C3D) else MtkCardBorder
    val accentContainer = accent.copy(alpha = if (amoled) 0.24f else 0.19f)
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
        outlineVariant = if (amoled) Color(0xFF162030) else Color(0xFF1E2B3E)
    )
}

private fun buildLightColorScheme(
    accent: Color,
    secondaryAccent: Color
): ColorScheme {
    val bgTop = Color(0xFFF3F6FC)
    val bgBottom = Color(0xFFE7EEF8)
    val card = Color(0xFFFFFFFF)
    val cardHigh = Color(0xFFEEF3FA)
    val border = Color(0xFFD2DCEB)
    val primaryDark = darkenForLightBg(accent)
    val secondaryDark = darkenForLightBg(secondaryAccent)
    val tertiaryLight = Color(0xFF059669)
    val errorLight = Color(0xFFDC2626)
    return lightColorScheme(
        primary = primaryDark,
        onPrimary = contrastForeground(primaryDark),
        primaryContainer = primaryDark.copy(alpha = 0.14f),
        onPrimaryContainer = ContrastVerifier.ensureContrast(primaryDark, cardHigh, 4.5f),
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
        surfaceContainerLowest = Color(0xFFE4ECF6),
        surfaceContainerLow = Color(0xFFF6F9FE),
        surfaceContainer = card,
        surfaceContainerHigh = cardHigh,
        surfaceContainerHighest = Color(0xFFDCE5F2),
        outline = border,
        outlineVariant = Color(0xFFDDE6F2)
    )
}

private fun darkenForLightBg(color: Color): Color {
    return if (color.luminance() > 0.42f) {
        Color(
            red = (color.red * 0.62f).coerceIn(0f, 1f),
            green = (color.green * 0.62f).coerceIn(0f, 1f),
            blue = (color.blue * 0.62f).coerceIn(0f, 1f),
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
            okContainer = if (amoled) Color(0xFF07211B) else MtkEmeraldContainer,
            warning = MtkAmber,
            warningDeep = MtkAmberDeep,
            warningContainer = if (amoled) Color(0xFF261805) else MtkAmberContainer,
            danger = MtkRed,
            dangerContainer = if (amoled) Color(0xFF290C11) else MtkRedContainer,
            cancel = MtkAmber,
            cancelContainer = if (amoled) Color(0xFF261805) else MtkAmberContainer,
            authBlocked = Color(0xFFFB923C),
            authBlockedContainer = if (amoled) Color(0xFF261408) else Color(0xFF341E0E),
            brom = MtkBromCyan,
            bromContainer = if (amoled) Color(0xFF071C26) else MtkBromContainer,
            blue = primaryAccent,
            indigo = secondaryAccent,
            blueContainer = primaryAccent.copy(alpha = if (amoled) 0.24f else 0.19f),
            slateButton = if (amoled) Color(0xFF141C28) else MtkSlateSurface,
            consoleBg = if (amoled) Color(0xFF05070C) else MtkTerminalBg,
            cardBorder = if (amoled) Color(0xFF233044) else MtkCardBorder,
            bottomBarBg = if (amoled) Color(0xFF080C14) else MtkBottomBarSurface,
            bottomBarDivider = if (amoled) Color(0xFF182232) else MtkBottomBarDivider,
            mutedText = MtkTextMuted,
            textPrimary = MtkTextPrimary,
            textSecondary = if (amoled) Color(0xFFAAB9CF) else MtkTextSecondary,
            textMuted = MtkTextMuted,
            surfaceCard = if (amoled) Color(0xFF0B0F17) else MtkCardSurface,
            surfaceElevated = if (amoled) Color(0xFF141C28) else MtkCardSurfaceHigh,
            surfaceSubtle = if (amoled) Color(0xFF05070C) else MtkTerminalBg,
            borderHairline = if (amoled) Color(0xFF1F2B3D) else MtkCardBorder,
            borderStrong = if (amoled) Color(0xFF314158) else Color(0xFF36475F),
            isDark = true,
            isAmoled = amoled,
            glassHighlight = Color(0x36FFFFFF),
            bgTop = if (amoled) Color.Black else MtkBgTop,
            bgBottom = if (amoled) Color.Black else MtkBgBottom
        )
    } else {
        val accentLight = darkenForLightBg(primaryAccent)
        val indigoLight = darkenForLightBg(secondaryAccent)
        TelemetrySemanticColors(
            ok = Color(0xFF047857),
            okTeal = Color(0xFF0F766E),
            okContainer = Color(0xFFD1FAE5),
            warning = Color(0xFFB45309),
            warningDeep = Color(0xFF92400E),
            warningContainer = Color(0xFFFEF3C7),
            danger = Color(0xFFB91C1C),
            dangerContainer = Color(0xFFFEE2E2),
            cancel = Color(0xFFB45309),
            cancelContainer = Color(0xFFFEF3C7),
            authBlocked = Color(0xFFC2410C),
            authBlockedContainer = Color(0xFFFFEDD5),
            brom = Color(0xFF0369A1),
            bromContainer = Color(0xFFE0F2FE),
            blue = accentLight,
            indigo = indigoLight,
            blueContainer = accentLight.copy(alpha = 0.14f),
            slateButton = Color(0xFFE2E8F0),
            consoleBg = Color(0xFFEDF2F8),
            cardBorder = Color(0xFFCEDAE9),
            bottomBarBg = Color(0xFFF8FAFE),
            bottomBarDivider = Color(0xFFDCE5F2),
            mutedText = Color(0xFF55657B),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF3D4F68),
            textMuted = Color(0xFF5B6B82),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFEEF3FA),
            surfaceSubtle = Color(0xFFE6EDF7),
            borderHairline = Color(0xFFD4DFEE),
            borderStrong = Color(0xFFB5C5DA),
            isDark = false,
            isAmoled = false,
            glassHighlight = Color(0xD6FFFFFF),
            bgTop = Color(0xFFF3F6FC),
            bgBottom = Color(0xFFE6EEF9)
        )
    }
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
                onPrimaryContainer = ContrastVerifier.ensureContrast(dyn.onPrimaryContainer, dyn.primaryContainer, 4.5f),
                onBackground = MtkTextPrimary,
                onSurface = MtkTextPrimary
            )
            if (isAmoled) {
                safeDyn.copy(
                    background = Color.Black,
                    surface = Color.Black,
                    surfaceContainerLowest = Color(0xFF05070C),
                    surfaceContainerLow = Color(0xFF080C14),
                    surfaceContainer = Color(0xFF0B0F17),
                    surfaceContainerHigh = Color(0xFF141C28),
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
                onPrimaryContainer = ContrastVerifier.ensureContrast(dyn.onPrimaryContainer, dyn.primaryContainer, 4.5f),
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
        baseScheme.secondary
    } else {
        appearance.accentPreset.secondaryColor
    }

    val rawSemantics = buildSemanticColors(
        isDark = isDark,
        amoled = isAmoled,
        primaryAccent = effectiveAccent,
        secondaryAccent = effectiveSecondary
    )
    val semantics = ContrastVerifier.verifyAndAdjustSemantics(
        base = rawSemantics,
        surfaceBg = baseScheme.background
    )

    // Hardcoded Soft (22dp) corner scale across the entire app
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(LOCKED_CARD_CORNER_DP),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(30.dp)
    )

    val runtimeTokens = AppearanceRuntimeTokens(
        state = appearance,
        isDark = isDark,
        isAmoled = isAmoled,
        cardCornerDp = if (appearance.visualSkin == VisualSkin.IOS_LIQUID_GLASS) LOCKED_CARD_CORNER_DP else 28.dp,
        cardPaddingDp = if (appearance.visualSkin == VisualSkin.IOS_LIQUID_GLASS) LOCKED_CARD_PADDING_DP else 20.dp,
        sectionSpacingDp = LOCKED_SECTION_SPACING_DP,
        horizontalGutterDp = LOCKED_HORIZONTAL_GUTTER_DP,
        extraBottomPadding = extraBottomPadding
    )

    // Dynamically keep status bar clock & navigation bar icons crisp in Light vs Dark/AMOLED mode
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
        LocalAppearanceTokens provides runtimeTokens,
        androidx.compose.ui.platform.LocalHapticFeedback provides rememberMtkHaptics(runtimeTokens.state.hapticsEnabled),
        com.styropyr0.prismal.interactive.LocalPrismalHapticFeedback provides runtimeTokens.state.hapticsEnabled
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
 * - `IOS_LIQUID_GLASS`: Luminous optical color orbs that visibly refract behind floating glass pills & cards.
 * - `ONE_UI_LIQUID`: Calm sculptural tonal canvas with ultra-soft ambient accent wash.
 * Decorative orb blur uses hardware RenderEffect strictly on API 31+ Full Motion; API < 31 / Reduced
 * uses a cached downscaled SoftwareBlur bitmap or clean alpha radial gradients.
 */
@Composable
fun MtkThemeBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val tokens = LocalAppearanceTokens.current
    val isIosGlass = tokens.state.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val animate = tokens.state.motionLevel == MotionLevel.FULL
    val topColor by animateColorAsState(
        targetValue = if (tokens.isAmoled) Color.Black
        else if (tokens.state.useDynamicColor) MaterialTheme.colorScheme.background
        else sem.bgTop,
        animationSpec = tween(if (animate) 280 else 0),
        label = "bg_top"
    )
    val bottomColor by animateColorAsState(
        targetValue = if (tokens.isAmoled) Color.Black
        else if (tokens.state.useDynamicColor) MaterialTheme.colorScheme.surface
        else sem.bgBottom,
        animationSpec = tween(if (animate) 280 else 0),
        label = "bg_bottom"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
    ) {
        val accent = MaterialTheme.colorScheme.primary
        val useHardwareOrbBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && animate

        if (isIosGlass) {
            if (useHardwareOrbBlur) {
                val orbAlpha = when {
                    tokens.isAmoled -> 0.34f
                    sem.isDark -> 0.44f
                    else -> 0.32f
                }
                val tealAlpha = when {
                    tokens.isAmoled -> 0.24f
                    sem.isDark -> 0.34f
                    else -> 0.24f
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(48.dp)
                ) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = orbAlpha), Color.Transparent),
                            center = Offset(size.width * 0.14f, size.height * 0.10f),
                            radius = size.maxDimension * 0.44f
                        ),
                        radius = size.maxDimension * 0.44f,
                        center = Offset(size.width * 0.14f, size.height * 0.10f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sem.okTeal.copy(alpha = tealAlpha), Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.38f),
                            radius = size.maxDimension * 0.38f
                        ),
                        radius = size.maxDimension * 0.38f,
                        center = Offset(size.width * 0.88f, size.height * 0.38f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sem.indigo.copy(alpha = orbAlpha * 0.9f), Color.Transparent),
                            center = Offset(size.width * 0.26f, size.height * 0.86f),
                            radius = size.maxDimension * 0.40f
                        ),
                        radius = size.maxDimension * 0.40f,
                        center = Offset(size.width * 0.26f, size.height * 0.86f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sem.brom.copy(alpha = tealAlpha * 0.72f), Color.Transparent),
                            center = Offset(size.width * 0.78f, size.height * 0.92f),
                            radius = size.maxDimension * 0.32f
                        ),
                        radius = size.maxDimension * 0.32f,
                        center = Offset(size.width * 0.78f, size.height * 0.92f)
                    )
                }
            } else {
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
                    val orbAlpha = if (sem.isDark) 0.20f else 0.14f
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
        } else if (!tokens.isAmoled) {
            // One UI 9.5 Liquid: calm sculptural ambient depth wash (zero harsh neon orbs)
            val softAlpha = if (sem.isDark) 0.10f else 0.08f
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = softAlpha), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.08f),
                        radius = size.maxDimension * 0.48f
                    ),
                    radius = size.maxDimension * 0.48f,
                    center = Offset(size.width * 0.82f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = softAlpha * 0.6f), Color.Transparent),
                        center = Offset(size.width * 0.16f, size.height * 0.94f),
                        radius = size.maxDimension * 0.44f
                    ),
                    radius = size.maxDimension * 0.44f,
                    center = Offset(size.width * 0.16f, size.height * 0.94f)
                )
            }
        }
        content()
    }
}
