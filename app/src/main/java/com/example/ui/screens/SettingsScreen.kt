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
import com.example.core.settings.HandshakeTimeoutOption
import com.example.core.settings.MotionLevel
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import com.example.ui.components.LiquidGlassChromeBox
import com.example.ui.components.LiquidSegmentedSwitch
import com.example.ui.components.MtkSectionHeader
import com.example.ui.components.MtkStatusPill
import com.example.ui.components.MtkSurfaceCard
import com.example.ui.components.liquidGlassBackdropSource
import com.example.ui.components.rememberLiquidGlassBackdrop
import com.example.ui.theme.ContrastVerifier
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LOCKED_CARD_CORNER_DP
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
                color = sem.bottomBarBg.copy(alpha = if (appearance.visualSkin == VisualSkin.IOS_LIQUID_GLASS) 0.72f else 0.94f),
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
                                text = "Theme, glass, storage & USB",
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
                        LiquidSegmentedSwitch(
                            labels = ThemeMode.entries.map { it.label },
                            selectedIndex = ThemeMode.entries.indexOf(appearance.themeMode).coerceAtLeast(0),
                            onSelectIndex = { idx ->
                                tick()
                                onThemeModeChange(ThemeMode.entries[idx])
                            },
                            testTagPrefix = "settings_theme_mode"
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
                                    text = if (supportsDynamic) "Use wallpaper accent" else "Android 12+ required",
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
                            val dynamicActive = appearance.useDynamicColor && supportsDynamic
                            Text(
                                text = if (dynamicActive) "Dynamic" else appearance.accentPreset.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        val dynamicActive = appearance.useDynamicColor && supportsDynamic
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccentPreset.entries.forEach { preset ->
                                val selected = appearance.accentPreset == preset && !dynamicActive
                                AccentSwatchItem(
                                    preset = preset,
                                    selected = selected,
                                    dimmed = dynamicActive,
                                    onClick = {
                                        tick()
                                        if (dynamicActive) {
                                            onDynamicColorChange(false)
                                        }
                                        onAccentPresetChange(preset)
                                    }
                                )
                            }
                        }
                    }
                }

                // === DESIGN SKIN ===
                MtkSectionHeader(
                    title = "Design Skin",
                    icon = Icons.Rounded.Style,
                    accentColor = sem.okTeal
                )

                // Equal-width 2-column Row: iOS Liquid Glass | One UI 9.5 Liquid (zero truncation)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VisualSkin.entries.forEach { skin ->
                        VisualSkinPreviewCard(
                            skin = skin,
                            selected = appearance.visualSkin == skin,
                            onClick = {
                                tick()
                                onVisualSkinChange(skin)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                MtkSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Motion Level",
                            style = MaterialTheme.typography.labelLarge,
                            color = sem.textPrimary
                        )
                        LiquidSegmentedSwitch(
                            labels = MotionLevel.entries.map { it.label },
                            selectedIndex = MotionLevel.entries.indexOf(appearance.motionLevel).coerceAtLeast(0),
                            onSelectIndex = { idx ->
                                tick()
                                onMotionLevelChange(MotionLevel.entries[idx])
                            },
                            testTagPrefix = "settings_motion"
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
                                    "Touch feedback",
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
    val isIosGlass = appearance.visualSkin == VisualSkin.IOS_LIQUID_GLASS
    val cardShape = RoundedCornerShape(LOCKED_CARD_CORNER_DP)

    val previewBackdrop = rememberLiquidGlassBackdrop()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
    ) {
        // Recorded backdrop subtree: ambient accent orbs + high-contrast color strip behind the glass card
        Box(
            modifier = Modifier
                .matchParentSize()
                .liquidGlassBackdropSource(previewBackdrop)
                .background(if (sem.isDark) Color(0xFF070C16) else Color(0xFFE6EEF9))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isIosGlass) 0.78f else 0.34f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.14f, h * 0.24f),
                        radius = w * 0.38f
                    ),
                    radius = w * 0.38f,
                    center = Offset(w * 0.14f, h * 0.24f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            sem.okTeal.copy(alpha = if (isIosGlass) 0.68f else 0.28f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.88f, h * 0.78f),
                        radius = w * 0.34f
                    ),
                    radius = w * 0.34f,
                    center = Offset(w * 0.88f, h * 0.78f)
                )
                // High-contrast mock diagonal strip so PrismalAGSL edge lensing/refraction is unmistakably visible
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            accent.copy(alpha = if (isIosGlass) 0.78f else 0.28f),
                            sem.brom.copy(alpha = if (isIosGlass) 0.68f else 0.22f),
                            sem.okTeal.copy(alpha = if (isIosGlass) 0.72f else 0.24f)
                        )
                    ),
                    topLeft = Offset(w * 0.05f, h * 0.42f),
                    size = Size(w * 0.90f, 18.dp.toPx()),
                    cornerRadius = CornerRadius(9.dp.toPx())
                )
                drawRoundRect(
                    color = if (sem.isDark) Color.White.copy(alpha = if (isIosGlass) 0.18f else 0.06f)
                    else Color(0xFF0F172A).copy(alpha = if (isIosGlass) 0.16f else 0.05f),
                    topLeft = Offset(w * 0.05f, h * 0.12f),
                    size = Size(w * 0.90f, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
            }
        }

        LiquidGlassChromeBox(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            shape = RoundedCornerShape(18.dp),
            cornerRadiusDp = 18.dp,
            backdropOverride = previewBackdrop,
            refractionHeightDp = if (isIosGlass) 15.dp else 7.dp,
            refractionAmountDp = if (isIosGlass) 24.dp else 4.dp,
            chromaticAberration = if (isIosGlass) 0.58f else 0f,
            blurRadiusDp = if (isIosGlass) 4.dp else 9.dp,
            shadowElevation = if (isIosGlass) 6.dp else 2.dp,
            tintAlphaOverride = if (isIosGlass) {
                if (sem.isDark) 0.28f else 0.34f
            } else {
                if (sem.isDark) 0.78f else 0.84f
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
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
                        text = if (isIosGlass) "PREVIEW · iOS LIQUID GLASS" else "PREVIEW · ONE UI 9.5 LIQUID",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = sem.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                val pillFg = ContrastVerifier.bestForegroundFor(accent)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accent,
                    contentColor = pillFg,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Primary Action",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = pillFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                PreviewBadge(text = "SBC ON", fg = sem.ok, bg = sem.okContainer)
                PreviewBadge(text = "DAA", fg = sem.danger, bg = sem.dangerContainer)
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = sem.consoleBg.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, sem.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "RX 0xA0 → 0x5F · OK",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = appearance.logFontScaleSp.coerceIn(10f, 14f).sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = sem.okTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            }
        }
    }
}

@Composable
private fun PreviewBadge(text: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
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
    dimmed: Boolean,
    onClick: () -> Unit
) {
    val sem = LocalTelemetryColors.current
    val alpha = if (dimmed) 0.40f else 1f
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
                .background(
                    Brush.linearGradient(
                        listOf(preset.color.copy(alpha = alpha), preset.secondaryColor.copy(alpha = alpha))
                    )
                )
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else sem.cardBorder.copy(alpha = alpha),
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
            text = preset.label,
            style = MaterialTheme.typography.labelSmall,
            color = (if (selected) sem.textPrimary else sem.textSecondary).copy(alpha = if (dimmed) 0.55f else 1f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun VisualSkinPreviewCard(
    skin: VisualSkin,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val accent = MaterialTheme.colorScheme.primary
    val isIosGlass = skin == VisualSkin.IOS_LIQUID_GLASS
    val borderColor = if (selected) accent else sem.cardBorder
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = sem.textPrimary,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("skin_card_${skin.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Optical Canvas mini UI preview
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sem.isDark) Color(0xFF070C16) else Color(0xFFE7EEF7))
            ) {
                val w = size.width
                val h = size.height
                if (isIosGlass) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(accent.copy(alpha = 0.65f), Color.Transparent),
                            center = Offset(w * 0.24f, h * 0.28f),
                            radius = w * 0.38f
                        ),
                        radius = w * 0.38f,
                        center = Offset(w * 0.24f, h * 0.28f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(sem.okTeal.copy(alpha = 0.50f), Color.Transparent),
                            center = Offset(w * 0.78f, h * 0.72f),
                            radius = w * 0.34f
                        ),
                        radius = w * 0.34f,
                        center = Offset(w * 0.78f, h * 0.72f)
                    )
                    // Optical curved glass lens card + Fresnel rim
                    drawRoundRect(
                        color = if (sem.isDark) Color(0x66121E33) else Color(0xAAFFFFFF),
                        topLeft = Offset(8.dp.toPx(), 10.dp.toPx()),
                        size = Size(w - 16.dp.toPx(), h - 20.dp.toPx()),
                        cornerRadius = CornerRadius(12.dp.toPx())
                    )
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (sem.isDark) 0.55f else 0.96f),
                                Color(0xFF38BDF8).copy(alpha = 0.35f)
                            )
                        ),
                        topLeft = Offset(8.dp.toPx(), 10.dp.toPx()),
                        size = Size(w - 16.dp.toPx(), h - 20.dp.toPx()),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(1.2.dp.toPx())
                    )
                    // Clear lens droplet pill
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(16.dp.toPx(), 20.dp.toPx()),
                        size = Size(w * 0.42f, 8.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (sem.isDark) 0.30f else 0.65f),
                        topLeft = Offset(16.dp.toPx(), 34.dp.toPx()),
                        size = Size(w * 0.60f, 6.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                } else {
                    // One UI 9.5 Liquid sculptural squircle cards
                    val cardFill = if (sem.isDark) Color(0xFF172234) else Color.White
                    drawRoundRect(
                        color = cardFill,
                        topLeft = Offset(8.dp.toPx(), 7.dp.toPx()),
                        size = Size(w - 16.dp.toPx(), 28.dp.toPx()),
                        cornerRadius = CornerRadius(11.dp.toPx())
                    )
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(15.dp.toPx(), 17.dp.toPx()),
                        size = Size(w * 0.45f, 7.dp.toPx()),
                        cornerRadius = CornerRadius(3.5.dp.toPx())
                    )
                    drawRoundRect(
                        color = cardFill,
                        topLeft = Offset(8.dp.toPx(), 40.dp.toPx()),
                        size = Size(w - 16.dp.toPx(), 15.dp.toPx()),
                        cornerRadius = CornerRadius(9.dp.toPx())
                    )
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
                    color = if (selected) accent else sem.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected skin",
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = skin.subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                color = sem.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
