package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.ContrastVerifier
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
}
