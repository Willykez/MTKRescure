package com.example.core.settings

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
    AMOLED_BLACK("AMOLED")
}

enum class AccentPreset(
    val label: String,
    val primaryHex: Long,
    val secondaryHex: Long
) {
    TELEMETRY_BLUE("Telemetry Blue", 0xFF4F86F7, 0xFF6366F1),
    EMERALD_RESCUE("Emerald Rescue", 0xFF22D3A6, 0xFF10B981),
    CYBER_CYAN("Cyber Cyan", 0xFF06B6D4, 0xFF3B82F6),
    AMBER_LAB("Amber Lab", 0xFFF59E0B, 0xFFEA580C),
    INDIGO_PULSE("Indigo Pulse", 0xFF6366F1, 0xFF8B5CF6),
    COBALT_ONE("Cobalt One", 0xFF3E91FF, 0xFF2563EB);

    val color: Color get() = Color(primaryHex)
    val secondaryColor: Color get() = Color(secondaryHex)
}

enum class VisualSkin(val label: String, val subtitle: String) {
    TELEMETRY_CRISP("Crisp", "1dp hairlines & slate"),
    TRANSLUCENT_GLASS("Glass", "Frosted layered depth"),
    ONE_UI_SPACIOUS("One UI", "Soft squircles & calm"),
    COMPACT_BENCH("Compact", "High-density bench")
}

enum class NavBarStyle(val label: String) {
    DOCKED("Docked"),
    FLOATING_PILL("Floating Pill")
}

enum class CornerScale(val label: String, val radiusDp: Float) {
    SHARP("Sharp", 8f),
    BALANCED("Balanced", 14f),
    SOFT("Soft", 22f)
}

enum class LayoutDensity(
    val label: String,
    val cardPaddingDp: Float,
    val sectionSpacingDp: Float,
    val horizontalGutterDp: Float
) {
    COMPACT("Compact", 10f, 8f, 12f),
    STANDARD("Standard", 14f, 11f, 14f),
    COMFORTABLE("Comfortable", 16f, 14f, 16f)
}

enum class MotionLevel(val label: String) {
    FULL("Full"),
    REDUCED("Reduced")
}

enum class HandshakeTimeoutOption(val label: String, val timeoutMs: Long) {
    S30("30s", 30_000L),
    S60("60s", 60_000L),
    S120("120s", 120_000L),
    UNTIL_STOPPED("Until Stopped", 3_600_000L * 24L)
}

@Immutable
data class AppAppearanceState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val useDynamicColor: Boolean = false,
    val accentPreset: AccentPreset = AccentPreset.TELEMETRY_BLUE,
    val visualSkin: VisualSkin = VisualSkin.TELEMETRY_CRISP,
    val navBarStyle: NavBarStyle = NavBarStyle.DOCKED,
    val cornerScale: CornerScale = CornerScale.BALANCED,
    val density: LayoutDensity = LayoutDensity.STANDARD,
    val logFontScaleSp: Float = 11f,
    val motionLevel: MotionLevel = MotionLevel.FULL,
    val hapticsEnabled: Boolean = true,
    val handshakeTimeout: HandshakeTimeoutOption = HandshakeTimeoutOption.S60,
    val hasCompletedSetup: Boolean = false
)

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppAppearanceState> = _state.asStateFlow()

    private fun load(): AppAppearanceState {
        return AppAppearanceState(
            themeMode = enumOrDefault(prefs.getString(KEY_THEME_MODE, null), ThemeMode.DARK),
            useDynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false),
            accentPreset = enumOrDefault(prefs.getString(KEY_ACCENT_PRESET, null), AccentPreset.TELEMETRY_BLUE),
            visualSkin = enumOrDefault(prefs.getString(KEY_VISUAL_SKIN, null), VisualSkin.TELEMETRY_CRISP),
            navBarStyle = enumOrDefault(prefs.getString(KEY_NAV_BAR_STYLE, null), NavBarStyle.DOCKED),
            cornerScale = enumOrDefault(prefs.getString(KEY_CORNER_SCALE, null), CornerScale.BALANCED),
            density = enumOrDefault(prefs.getString(KEY_DENSITY, null), LayoutDensity.STANDARD),
            logFontScaleSp = prefs.getFloat(KEY_LOG_FONT_SP, 11f).coerceIn(10f, 16f),
            motionLevel = enumOrDefault(prefs.getString(KEY_MOTION_LEVEL, null), MotionLevel.FULL),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            handshakeTimeout = enumOrDefault(
                prefs.getString(KEY_HANDSHAKE_TIMEOUT, null),
                HandshakeTimeoutOption.S60
            ),
            hasCompletedSetup = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
        )
    }

    fun update(transform: (AppAppearanceState) -> AppAppearanceState) {
        val next = transform(_state.value).let {
            it.copy(logFontScaleSp = it.logFontScaleSp.coerceIn(10f, 16f))
        }
        _state.value = next
        persist(next)
    }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    fun setDynamicColor(enabled: Boolean) = update { it.copy(useDynamicColor = enabled) }
    fun setAccentPreset(preset: AccentPreset) = update { it.copy(accentPreset = preset) }
    fun setVisualSkin(skin: VisualSkin) = update {
        val defaultCorner = when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> CornerScale.SOFT
            VisualSkin.COMPACT_BENCH -> CornerScale.SHARP
            else -> it.cornerScale
        }
        val defaultDensity = when (skin) {
            VisualSkin.ONE_UI_SPACIOUS -> LayoutDensity.COMFORTABLE
            VisualSkin.COMPACT_BENCH -> LayoutDensity.COMPACT
            else -> it.density
        }
        it.copy(visualSkin = skin, cornerScale = defaultCorner, density = defaultDensity)
    }

    fun setNavBarStyle(style: NavBarStyle) = update { it.copy(navBarStyle = style) }
    fun setCornerScale(scale: CornerScale) = update { it.copy(cornerScale = scale) }
    fun setDensity(density: LayoutDensity) = update { it.copy(density = density) }
    fun setLogFontScaleSp(sp: Float) = update { it.copy(logFontScaleSp = sp) }
    fun setMotionLevel(level: MotionLevel) = update { it.copy(motionLevel = level) }
    fun setHapticsEnabled(enabled: Boolean) = update { it.copy(hapticsEnabled = enabled) }
    fun setHandshakeTimeout(option: HandshakeTimeoutOption) = update { it.copy(handshakeTimeout = option) }
    fun setHasCompletedSetup(completed: Boolean) = update { it.copy(hasCompletedSetup = completed) }

    fun resetAppearanceDefaults() {
        val currentTimeout = _state.value.handshakeTimeout
        val currentSetup = _state.value.hasCompletedSetup
        val defaults = AppAppearanceState(
            handshakeTimeout = currentTimeout,
            hasCompletedSetup = currentSetup
        )
        _state.value = defaults
        persist(defaults)
    }

    private fun persist(s: AppAppearanceState) {
        prefs.edit()
            .putString(KEY_THEME_MODE, s.themeMode.name)
            .putBoolean(KEY_DYNAMIC_COLOR, s.useDynamicColor)
            .putString(KEY_ACCENT_PRESET, s.accentPreset.name)
            .putString(KEY_VISUAL_SKIN, s.visualSkin.name)
            .putString(KEY_NAV_BAR_STYLE, s.navBarStyle.name)
            .putString(KEY_CORNER_SCALE, s.cornerScale.name)
            .putString(KEY_DENSITY, s.density.name)
            .putFloat(KEY_LOG_FONT_SP, s.logFontScaleSp)
            .putString(KEY_MOTION_LEVEL, s.motionLevel.name)
            .putBoolean(KEY_HAPTICS, s.hapticsEnabled)
            .putString(KEY_HANDSHAKE_TIMEOUT, s.handshakeTimeout.name)
            .putBoolean(KEY_SETUP_COMPLETED, s.hasCompletedSetup)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private const val PREFS_NAME = "mtk_rescue_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_ACCENT_PRESET = "accent_preset"
        private const val KEY_VISUAL_SKIN = "visual_skin"
        private const val KEY_NAV_BAR_STYLE = "nav_bar_style"
        private const val KEY_CORNER_SCALE = "corner_scale"
        private const val KEY_DENSITY = "layout_density"
        private const val KEY_LOG_FONT_SP = "log_font_sp"
        private const val KEY_MOTION_LEVEL = "motion_level"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_HANDSHAKE_TIMEOUT = "handshake_timeout"
        private const val KEY_SETUP_COMPLETED = "has_completed_setup"
    }
}
