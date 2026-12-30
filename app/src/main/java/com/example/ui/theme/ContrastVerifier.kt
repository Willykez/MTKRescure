package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight WCAG 2.1 luminance-contrast verifier and auto-corrector.
 *
 * Ensures:
 * - Normal body/label text achieves >= 4.5:1 contrast.
 * - Large text / badges / UI icons achieve >= 3.0:1 contrast.
 */
object ContrastVerifier {
    const val MIN_NORMAL_TEXT_RATIO = 4.5f
    const val MIN_UI_BADGE_RATIO = 3.0f

    private val DARK_INK = Color(0xFF09111F)
    private val LIGHT_INK = Color(0xFFF8FAFC)

    /**
     * Returns WCAG relative contrast ratio in [1.0, 21.0].
     */
    fun contrastRatio(foreground: Color, background: Color): Float {
        val l1 = foreground.luminance().coerceIn(0f, 1f)
        val l2 = background.luminance().coerceIn(0f, 1f)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    fun meetsNormalText(fg: Color, bg: Color): Boolean =
        contrastRatio(fg, bg) >= MIN_NORMAL_TEXT_RATIO

    fun meetsUiBadge(fg: Color, bg: Color): Boolean =
        contrastRatio(fg, bg) >= MIN_UI_BADGE_RATIO

    /**
     * Selects whichever ink (deep navy or crisp white) yields the higher WCAG contrast
     * ratio against [background]. Never relies on a naive luminance cutoff alone.
     */
    fun bestForegroundFor(background: Color): Color {
        val darkRatio = contrastRatio(DARK_INK, background)
        val lightRatio = contrastRatio(LIGHT_INK, background)
        val best = if (darkRatio >= lightRatio) DARK_INK else LIGHT_INK
        if (contrastRatio(best, background) >= MIN_NORMAL_TEXT_RATIO) return best
        val pureDarkRatio = contrastRatio(Color.Black, background)
        val pureLightRatio = contrastRatio(Color.White, background)
        return if (pureDarkRatio >= pureLightRatio) Color.Black else Color.White
    }

    /**
     * Ensures [preferredFg] meets [minRatio] against [background].
     * If it falls short, iteratively shifts [preferredFg] brighter or darker toward
     * [LIGHT_INK] or [DARK_INK] until the target ratio is met.
     */
    fun ensureContrast(
        preferredFg: Color,
        background: Color,
        minRatio: Float = MIN_NORMAL_TEXT_RATIO
    ): Color {
        if (contrastRatio(preferredFg, background) >= minRatio) {
            return preferredFg
        }
        val target = bestForegroundFor(background)
        if (contrastRatio(target, background) < minRatio) {
            return target
        }
        for (step in 1..10) {
            val t = step / 10f
            val candidate = lerpColor(preferredFg, target, t)
            if (contrastRatio(candidate, background) >= minRatio) {
                return candidate
            }
        }
        return target
    }

    private fun lerpColor(start: Color, stop: Color, fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        return Color(
            red = start.red + (stop.red - start.red) * f,
            green = start.green + (stop.green - start.green) * f,
            blue = start.blue + (stop.blue - start.blue) * f,
            alpha = 1f
        )
    }

    /**
     * Audits a [TelemetrySemanticColors] palette + theme surface pairings and returns
     * a corrected [TelemetrySemanticColors] guaranteed to stay readable across DARK,
     * AMOLED_BLACK, LIGHT, and Dynamic Color skins.
     */
    fun verifyAndAdjustSemantics(
        base: TelemetrySemanticColors,
        surfaceBg: Color
    ): TelemetrySemanticColors {
        val cardBg = base.surfaceCard
        return base.copy(
            textPrimary = ensureContrast(base.textPrimary, cardBg, MIN_NORMAL_TEXT_RATIO),
            textSecondary = ensureContrast(base.textSecondary, cardBg, MIN_NORMAL_TEXT_RATIO),
            textMuted = ensureContrast(base.textMuted, cardBg, MIN_UI_BADGE_RATIO),
            ok = ensureContrast(base.ok, surfaceBg, MIN_UI_BADGE_RATIO),
            okTeal = ensureContrast(base.okTeal, surfaceBg, MIN_UI_BADGE_RATIO),
            warning = ensureContrast(base.warning, surfaceBg, MIN_UI_BADGE_RATIO),
            danger = ensureContrast(base.danger, surfaceBg, MIN_UI_BADGE_RATIO),
            brom = ensureContrast(base.brom, surfaceBg, MIN_UI_BADGE_RATIO),
            blue = ensureContrast(base.blue, surfaceBg, MIN_UI_BADGE_RATIO)
        )
    }
}
