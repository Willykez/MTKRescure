package com.example

import androidx.compose.ui.graphics.Color
import com.example.core.settings.AccentPreset
import com.example.core.settings.AppPreferences
import com.example.core.settings.VisualSkin
import com.example.ui.theme.ContrastVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {

    @Test
    fun `verifies WCAG contrast on Dark AMOLED and Light surfaces`() {
        val surfaces = listOf(
            Color(0xFF0B1220), // Dark
            Color(0xFF000000), // AMOLED Black
            Color(0xFFF6F8FC)  // Light
        )
        for (bg in surfaces) {
            val best = ContrastVerifier.bestForegroundFor(bg)
            val ratio = ContrastVerifier.contrastRatio(best, bg)
            assertTrue("Expected >= 4.5:1 for $bg, got $ratio", ratio >= ContrastVerifier.MIN_NORMAL_TEXT_RATIO)

            // Intentionally low-contrast foreground should be lifted to meet WCAG >= 4.5:1
            val lowContrast = bg.copy(alpha = 1f)
            val adjusted = ContrastVerifier.ensureContrast(lowContrast, bg, ContrastVerifier.MIN_NORMAL_TEXT_RATIO)
            assertTrue(ContrastVerifier.meetsNormalText(adjusted, bg))
        }
    }

    @Test
    fun `verifies active pill foreground contrast across all accent presets`() {
        for (preset in AccentPreset.entries) {
            val primary = preset.color
            val bestFg = ContrastVerifier.bestForegroundFor(primary)
            val ratio = ContrastVerifier.contrastRatio(bestFg, primary)
            assertTrue(
                "Active pill contrast for ${preset.name} must be >= 4.5:1, got $ratio",
                ratio >= ContrastVerifier.MIN_NORMAL_TEXT_RATIO
            )
        }
    }

    @Test
    fun `verifies only two visual skins exist and legacy ids migrate cleanly`() {
        assertEquals(2, VisualSkin.entries.size)
        assertEquals(VisualSkin.IOS_LIQUID_GLASS, AppPreferences.migrateSkin("IOS_LIQUID_GLASS"))
        assertEquals(VisualSkin.IOS_LIQUID_GLASS, AppPreferences.migrateSkin("TRANSLUCENT_GLASS"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("ONE_UI_LIQUID"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("TELEMETRY_CRISP"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("COMPACT_BENCH"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("ONE_UI_SPACIOUS"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("UNKNOWN_LEGACY"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin(null))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin(""))
    }
}
