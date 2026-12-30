package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.settings.AccentPreset
import com.example.core.settings.AppAppearanceState
import com.example.core.settings.CornerScale
import com.example.core.settings.HandshakeTimeoutOption
import com.example.core.settings.LayoutDensity
import com.example.core.settings.MotionLevel
import com.example.core.settings.NavBarStyle
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import com.example.ui.components.MtkSectionHeader
import com.example.ui.components.MtkStatusPill
import com.example.ui.components.MtkSurfaceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkThemeBackdrop
import com.example.ui.theme.contrastForeground
import com.example.ui.theme.mtkSwitchColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    appearance: AppAppearanceState,
    hasAllFilesAccess: Boolean,
    recentFilesCount: Int,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAccentPresetChange: (AccentPreset) -> Unit,
    onVisualSkinChange: (VisualSkin) -> Unit,
    onNavBarStyleChange: (NavBarStyle) -> Unit,
    onCornerScaleChange: (CornerScale) -> Unit,
    onDensityChange: (LayoutDensity) -> Unit,
    onLogFontScaleChange: (Float) -> Unit,
    onMotionLevelChange: (MotionLevel) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onHandshakeTimeoutChange: (HandshakeTimeoutOption) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onClearRecentFiles: () -> Unit,
    onResetAppearanceDefaults: () -> Unit,
    adbKeyFingerprint: String = "",
    onResetAdbKey: () -> Unit = {},
    chipProfilesBuiltInCount: Int = 1,
    chipProfilesCustomCount: Int = 0,
    onImportChipProfiles: () -> Unit = {},
    onExportChipProfiles: () -> Unit = {},
    onClearCustomChipProfiles: () -> Unit = {},
    legacyDaStatus: String = "UNSET",
    legacyDaConfigured: Boolean = false,
    errorCatalogCount: Int = 0,
    errorCatalogBuiltIn: Int = 3,
    slaKeyringCount: Int = 0,
    preloaderIndexCount: Int = 0,
    onImportLegacyDaMap: () -> Unit = {},
    onClearLegacyDaMap: () -> Unit = {},
    onImportErrorCatalog: () -> Unit = {},
    onClearErrorCatalog: () -> Unit = {},
    onImportSlaKeyring: () -> Unit = {},
    onClearSlaKeyring: () -> Unit = {},
    onPickPreloaderFolder: () -> Unit = {},
    onClearPreloaderIndex: () -> Unit = {},
    onOpenSetup: () -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)
    var showResetAdbConfirm by remember { mutableStateOf(false) }
    var showClearProfilesConfirm by remember { mutableStateOf(false) }

    val sem = LocalTelemetryColors.current
    val haptics = LocalHapticFeedback.current
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun tick() {
        if (appearance.hapticsEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    MtkThemeBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Sticky Header
            Surface(
                color = sem.bottomBarBg.copy(alpha = if (appearance.visualSkin == VisualSkin.TRANSLUCENT_GLASS) 0.72f else 0.96f),
                tonalElevation = 0.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                tick()
                                onClose()
                            },
                            modifier = Modifier.testTag("settings_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Close Settings",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Appearance, skins, storage & USB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                tick()
                                onClose()
                            }
                        ) {
                            Text("Done", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = sem.bottomBarDivider)
                }
            }

            // Pinned Live Theme Preview Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                LiveThemePreviewCard(appearance = appearance)
            }

            // Scrollable Settings Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // === APPEARANCE ===
                MtkSectionHeader(
                    title = "Appearance",
                    icon = Icons.Rounded.Palette,
                    accentColor = MaterialTheme.colorScheme.primary
                )

                MtkSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Theme Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SegmentedEnumRow(
                            options = ThemeMode.entries,
                            selected = appearance.themeMode,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onThemeModeChange(it)
                            }
                        )

                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))

                        // Dynamic Color Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ColorLens,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Material You Dynamic Color",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = if (supportsDynamic) {
                                        "Pulls wallpaper accent on Android 12+. Safety colors (Green/Amber/Red) stay fixed."
                                    } else {
                                        "Requires Android 12+ (API 31). Using your selected accent preset below."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = appearance.useDynamicColor && supportsDynamic,
                                enabled = supportsDynamic,
                                onCheckedChange = {
                                    tick()
                                    onDynamicColorChange(it)
                                },
                                colors = mtkSwitchColors(),
                                modifier = Modifier.testTag("settings_dynamic_color_switch")
                            )
                        }

                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))

                        // Accent Preset Swatches
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Accent Preset",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (appearance.useDynamicColor && supportsDynamic) "Dynamic Override"
                                else appearance.accentPreset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccentPreset.entries.forEach { preset ->
                                val selected = appearance.accentPreset == preset && !(appearance.useDynamicColor && supportsDynamic)
                                AccentSwatchItem(
                                    preset = preset,
                                    selected = selected,
                                    onClick = {
                                        tick()
                                        if (appearance.useDynamicColor && supportsDynamic) {
                                            onDynamicColorChange(false)
                                        }
                                        onAccentPresetChange(preset)
                                    }
                                )
                            }
                        }
                    }
                }

                // === DESIGN SKIN & LAYOUT ===
                MtkSectionHeader(
                    title = "Design Skin & Layout",
                    icon = Icons.Rounded.Style,
                    accentColor = sem.okTeal
                )

                // Horizontal Visual Skin preview cards with Canvas mini UI silhouettes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VisualSkin.entries.forEach { skin ->
                        VisualSkinPreviewCard(
                            skin = skin,
                            selected = appearance.visualSkin == skin,
                            onClick = {
                                tick()
                                onVisualSkinChange(skin)
                            }
                        )
                    }
                }

                MtkSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Corner Radius",
                            style = MaterialTheme.typography.labelLarge,
                            color = sem.textPrimary
                        )
                        SegmentedEnumRow(
                            options = CornerScale.entries,
                            selected = appearance.cornerScale,
                            label = { "${it.label} (${it.radiusDp.toInt()}dp)" },
                            onSelect = {
                                tick()
                                onCornerScaleChange(it)
                            }
                        )

                        Text(
                            text = "Layout Density",
                            style = MaterialTheme.typography.labelLarge,
                            color = sem.textPrimary
                        )
                        SegmentedEnumRow(
                            options = LayoutDensity.entries,
                            selected = appearance.density,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onDensityChange(it)
                            }
                        )

                        Text(
                            text = "Navigation Bar Style",
                            style = MaterialTheme.typography.labelLarge,
                            color = sem.textPrimary
                        )
                        SegmentedEnumRow(
                            options = NavBarStyle.entries,
                            selected = appearance.navBarStyle,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onNavBarStyleChange(it)
                            }
                        )

                        Text(
                            text = "Motion Level",
                            style = MaterialTheme.typography.labelLarge,
                            color = sem.textPrimary
                        )
                        SegmentedEnumRow(
                            options = MotionLevel.entries,
                            selected = appearance.motionLevel,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onMotionLevelChange(it)
                            }
                        )

                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Haptic Feedback",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = sem.textPrimary
                                )
                                Text(
                                    "Subtle tick on connect, attach, cancel, and tab switch.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.textSecondary
                                )
                            }
                            Switch(
                                checked = appearance.hapticsEnabled,
                                onCheckedChange = {
                                    onHapticsEnabledChange(it)
                                    if (it) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                colors = mtkSwitchColors(),
                                modifier = Modifier.testTag("settings_haptics_switch")
                            )
                        }
                    }
                }

                // === TYPOGRAPHY ===
                MtkSectionHeader(
                    title = "Typography",
                    icon = Icons.Rounded.TextFields,
                    accentColor = sem.brom
                )

                MtkSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Console & Log Font Size",
                                style = MaterialTheme.typography.labelLarge,
                                color = sem.textPrimary
                            )
                            Text(
                                text = "%.1f sp".format(appearance.logFontScaleSp),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = appearance.logFontScaleSp,
                            onValueChange = { raw ->
                                val snapped = kotlin.math.round(raw * 2f) / 2f
                                onLogFontScaleChange(snapped.coerceIn(10f, 16f))
                            },
                            valueRange = 10f..16f,
                            steps = 11,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                                inactiveTrackColor = sem.surfaceSubtle,
                                inactiveTickColor = sem.textMuted.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.testTag("settings_log_font_slider")
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = sem.consoleBg,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "08:14:02.118  @LOG  RX  USB  ECHO 0x5F OK • READY",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = appearance.logFontScaleSp.sp,
                                lineHeight = (appearance.logFontScaleSp + 4.5f).sp,
                                color = sem.okTeal,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // === STORAGE & USB ===
                MtkSectionHeader(
                    title = "Storage & USB",
                    icon = Icons.Rounded.Usb,
                    accentColor = MaterialTheme.colorScheme.primary
                )

                MtkSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // All Files Access Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = if (hasAllFilesAccess) sem.okTeal else sem.warning,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "All Files Access",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = sem.textPrimary
                                    )
                                }
                                Text(
                                    text = if (hasAllFilesAccess) "Granted — direct access to Internal, microSD & USB drives"
                                    else "Scoped mode — SAF picker fallback active",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.textSecondary
                                )
                            }
                            MtkStatusPill(
                                label = if (hasAllFilesAccess) "GRANTED" else "SCOPED",
                                accentColor = if (hasAllFilesAccess) sem.okTeal else sem.warning,
                                showDot = false
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                tick()
                                onRequestAllFilesAccess()
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_all_files_button")
                        ) {
                            Text(
                                text = if (hasAllFilesAccess) "Manage All Files Access" else "Grant All Files Access",
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))

                        // Recent Files count + clear
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Recent Files History",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = sem.textPrimary
                                )
                                Text(
                                    text = "$recentFilesCount saved shortcut${if (recentFilesCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.textSecondary
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    tick()
                                    onClearRecentFiles()
                                },
                                enabled = recentFilesCount > 0,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settings_clear_recents_button")
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear", fontSize = 12.sp)
                            }
                        }

                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))

                        // Auto-handshake Timeout Selector
                        Text(
                            text = "Auto-Handshake Window",
                            style = MaterialTheme.typography.titleSmall,
                            color = sem.textPrimary
                        )
                        Text(
                            text = "How long Monitor stays armed waiting for 0E8D:2000 / 0E8D:0003.",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HandshakeTimeoutOption.entries.forEach { opt ->
                                val selected = appearance.handshakeTimeout == opt
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else sem.consoleBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else sem.cardBorder
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            tick()
                                            onHandshakeTimeoutChange(opt)
                                        }
                                        .testTag("timeout_${opt.name.lowercase()}")
                                ) {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // === ADB RSA-2048 KEY ===
                if (adbKeyFingerprint.isNotBlank()) {
                    MtkSurfaceCard(borderColor = sem.cardBorder) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = sem.okTeal, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "USB ADB RSA-2048 Key",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = sem.textPrimary
                                )
                            }
                            Text(
                                text = "Stored app-private in filesDir/adb_keys/. SHA-256 fingerprint:",
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.textSecondary
                            )
                            Text(
                                text = adbKeyFingerprint,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = sem.okTeal
                            )
                            OutlinedButton(
                                onClick = {
                                    tick()
                                    showResetAdbConfirm = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = sem.warning),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_reset_adb_key_button")
                            ) {
                                Text("Reset ADB Key", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // === MEDIATEK CHIP PROFILES (chip_profiles.json) ===
                MtkSurfaceCard(borderColor = sem.cardBorder) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "MediaTek Chip Profiles (JSON)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = sem.textPrimary
                        )
                        Text(
                            text = "$chipProfilesBuiltInCount built-in (0x0707) • $chipProfilesCustomCount custom imported. " +
                                "Import chip_profiles.json entries (e.g. from mtkclient brom_config.py) for any MediaTek SoC. " +
                                "Unknown SoCs read DA addresses strictly from the DA header.",
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.textSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    tick()
                                    onImportChipProfiles()
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("settings_import_chip_profiles")
                            ) {
                                Text("Import JSON", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    tick()
                                    onExportChipProfiles()
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("settings_export_chip_profiles")
                            ) {
                                Text("Export JSON", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        if (chipProfilesCustomCount > 0) {
                            OutlinedButton(
                                onClick = {
                                    tick()
                                    showClearProfilesConfirm = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = sem.warning),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_clear_chip_profiles")
                            ) {
                                Text("Clear Custom Profiles ($chipProfilesCustomCount)", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // === PROTOCOL & REFERENCE MAPS (JSON) ===
                com.example.ui.components.ProtocolMapsSettingsCard(
                    legacyDaStatus = legacyDaStatus,
                    legacyDaConfigured = legacyDaConfigured,
                    errorCatalogCount = errorCatalogCount,
                    errorCatalogBuiltIn = errorCatalogBuiltIn,
                    slaKeyringCount = slaKeyringCount,
                    preloaderIndexCount = preloaderIndexCount,
                    onImportLegacyDaMap = onImportLegacyDaMap,
                    onClearLegacyDaMap = onClearLegacyDaMap,
                    onImportErrorCatalog = onImportErrorCatalog,
                    onClearErrorCatalog = onClearErrorCatalog,
                    onImportSlaKeyring = onImportSlaKeyring,
                    onClearSlaKeyring = onClearSlaKeyring,
                    onPickPreloaderFolder = onPickPreloaderFolder,
                    onClearPreloaderIndex = onClearPreloaderIndex
                )

                // === SETUP & DEVICE READINESS ===
                OutlinedButton(
                    onClick = {
                        tick()
                        onOpenSetup()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_open_setup_button")
                ) {
                    Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Setup & Device Readiness", fontWeight = FontWeight.SemiBold)
                }

                // === RESET APPEARANCE DEFAULTS ===
                OutlinedButton(
                    onClick = {
                        tick()
                        onResetAppearanceDefaults()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, sem.danger.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = sem.danger),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_reset_appearance_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Reset Appearance Defaults", fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showResetAdbConfirm) {
        AlertDialog(
            onDismissRequest = { showResetAdbConfirm = false },
            containerColor = sem.surfaceElevated,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textSecondary,
            title = { Text("Reset ADB Keypair?") },
            text = { Text("Generates a new app-private RSA-2048 keypair. Target devices will prompt 'Allow USB debugging' again.") },
            confirmButton = {
                TextButton(onClick = {
                    showResetAdbConfirm = false
                    onResetAdbKey()
                }) {
                    Text("Reset Key", color = sem.warning, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetAdbConfirm = false }) {
                    Text("Cancel", color = sem.textSecondary)
                }
            }
        )
    }

    if (showClearProfilesConfirm) {
        AlertDialog(
            onDismissRequest = { showClearProfilesConfirm = false },
            containerColor = sem.surfaceElevated,
            titleContentColor = sem.textPrimary,
            textContentColor = sem.textSecondary,
            title = { Text("Clear Custom Chip Profiles?") },
            text = { Text("Removes all user-imported chip_profiles.json entries while keeping built-in verified entries (0x0707).") },
            confirmButton = {
                TextButton(onClick = {
                    showClearProfilesConfirm = false
                    onClearCustomChipProfiles()
                }) {
                    Text("Clear", color = sem.warning, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearProfilesConfirm = false }) {
                    Text("Cancel", color = sem.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun LiveThemePreviewCard(appearance: AppAppearanceState) {
    val sem = LocalTelemetryColors.current
    val accent = MaterialTheme.colorScheme.primary
    MtkSurfaceCard(
        borderColor = accent.copy(alpha = 0.45f)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "LIVE PREVIEW • ${appearance.visualSkin.label.uppercase()}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                MtkStatusPill(
                    label = "PRELOADER",
                    accentColor = sem.warning,
                    containerColor = sem.warningContainer,
                    pulsing = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape((appearance.cornerScale.radiusDp - 2f).coerceAtLeast(6f).dp),
                    color = accent,
                    contentColor = contrastForeground(accent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Primary Action",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = contrastForeground(accent),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
                PreviewBadge(text = "SBC ON", fg = sem.ok, bg = sem.okContainer)
                PreviewBadge(text = "DAA", fg = sem.danger, bg = sem.dangerContainer)
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = sem.consoleBg,
                border = BorderStroke(1.dp, sem.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "@LOG RX 0xA0 -> 0x5F • Sync OK",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = appearance.logFontScaleSp.coerceIn(10f, 14f).sp,
                    color = sem.okTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun PreviewBadge(text: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
private fun AccentSwatchItem(
    preset: AccentPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag("accent_${preset.name.lowercase()}")
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(preset.color, preset.secondaryColor)))
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else sem.cardBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected ${preset.label}",
                    tint = contrastForeground(preset.color),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Text(
            text = preset.label.substringBefore(' '),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun VisualSkinPreviewCard(
    skin: VisualSkin,
    selected: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val accent = MaterialTheme.colorScheme.primary
    val borderColor = if (selected) accent else sem.cardBorder
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = sem.textPrimary,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(138.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("skin_card_${skin.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Stylized mini UI silhouette drawn with Compose Canvas
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (sem.isDark) Color(0xFF0A101B) else Color(0xFFE7EEF7))
            ) {
                val w = size.width
                val h = size.height
                val cardCorner = when (skin) {
                    VisualSkin.ONE_UI_SPACIOUS -> 9.dp.toPx()
                    VisualSkin.COMPACT_BENCH -> 3.dp.toPx()
                    else -> 5.dp.toPx()
                }
                when (skin) {
                    VisualSkin.TRANSLUCENT_GLASS -> {
                        drawCircle(accent.copy(alpha = 0.35f), radius = w * 0.34f, center = Offset(w * 0.22f, h * 0.28f))
                        drawCircle(sem.okTeal.copy(alpha = 0.28f), radius = w * 0.28f, center = Offset(w * 0.8f, h * 0.72f))
                    }
                    else -> Unit
                }
                val cardFill = when (skin) {
                    VisualSkin.TRANSLUCENT_GLASS -> if (sem.isDark) Color(0x9919263B) else Color(0xBBFFFFFF)
                    else -> if (sem.isDark) Color(0xFF172234) else Color.White
                }
                if (skin == VisualSkin.COMPACT_BENCH) {
                    for (r in 0..2) {
                        val top = 6.dp.toPx() + r * 15.dp.toPx()
                        drawRoundRect(
                            color = cardFill,
                            topLeft = Offset(6.dp.toPx(), top),
                            size = Size(w - 12.dp.toPx(), 11.dp.toPx()),
                            cornerRadius = CornerRadius(cardCorner)
                        )
                        drawRoundRect(
                            color = if (r == 0) accent else sem.cardBorder,
                            topLeft = Offset(6.dp.toPx(), top),
                            size = Size(w - 12.dp.toPx(), 11.dp.toPx()),
                            cornerRadius = CornerRadius(cardCorner),
                            style = Stroke(1.dp.toPx())
                        )
                    }
                } else {
                    drawRoundRect(
                        color = cardFill,
                        topLeft = Offset(6.dp.toPx(), 6.dp.toPx()),
                        size = Size(w - 12.dp.toPx(), 24.dp.toPx()),
                        cornerRadius = CornerRadius(cardCorner)
                    )
                    if (skin != VisualSkin.ONE_UI_SPACIOUS) {
                        drawRoundRect(
                            color = if (skin == VisualSkin.TRANSLUCENT_GLASS) Color.White.copy(alpha = 0.45f) else sem.cardBorder,
                            topLeft = Offset(6.dp.toPx(), 6.dp.toPx()),
                            size = Size(w - 12.dp.toPx(), 24.dp.toPx()),
                            cornerRadius = CornerRadius(cardCorner),
                            style = Stroke(1.dp.toPx())
                        )
                    }
                    // Primary pill bar
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(10.dp.toPx(), 13.dp.toPx()),
                        size = Size(w * 0.44f, 6.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    // Lower pill card
                    drawRoundRect(
                        color = cardFill,
                        topLeft = Offset(6.dp.toPx(), 35.dp.toPx()),
                        size = Size(w - 12.dp.toPx(), 13.dp.toPx()),
                        cornerRadius = CornerRadius(cardCorner)
                    )
                    if (skin != VisualSkin.ONE_UI_SPACIOUS) {
                        drawRoundRect(
                            color = sem.cardBorder,
                            topLeft = Offset(6.dp.toPx(), 35.dp.toPx()),
                            size = Size(w - 12.dp.toPx(), 13.dp.toPx()),
                            cornerRadius = CornerRadius(cardCorner),
                            style = Stroke(1.dp.toPx())
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = skin.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected skin",
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = skin.subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                color = sem.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun <T> SegmentedEnumRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val sem = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = sem.consoleBg,
        border = BorderStroke(1.dp, sem.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { item ->
                val isSelected = item == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                        )
                        .border(
                            width = if (isSelected) 1.dp else 0.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else Color.Transparent,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelect(item) }
                        .padding(horizontal = 4.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label(item),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
