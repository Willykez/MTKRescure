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
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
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
import com.example.core.mtk.ParsedLogResult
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
import com.example.ui.components.OfflineTestBanner
import com.example.ui.components.ParsedLogPreviewCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkThemeBackdrop

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    appearance: AppAppearanceState,
    hasAllFilesAccess: Boolean,
    recentFilesCount: Int,
    testModeEnabled: Boolean,
    pastedLogInput: String,
    parsedLogResult: ParsedLogResult?,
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
    onToggleTestMode: (Boolean) -> Unit,
    onPastedLogChange: (String) -> Unit,
    onLoadSampleLog: () -> Unit,
    onParseLog: () -> Unit,
    onResetAppearanceDefaults: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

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
                        Text("Corner Radius", style = MaterialTheme.typography.labelLarge)
                        SegmentedEnumRow(
                            options = CornerScale.entries,
                            selected = appearance.cornerScale,
                            label = { "${it.label} (${it.radiusDp.toInt()}dp)" },
                            onSelect = {
                                tick()
                                onCornerScaleChange(it)
                            }
                        )

                        Text("Layout Density", style = MaterialTheme.typography.labelLarge)
                        SegmentedEnumRow(
                            options = LayoutDensity.entries,
                            selected = appearance.density,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onDensityChange(it)
                            }
                        )

                        Text("Navigation Bar Style", style = MaterialTheme.typography.labelLarge)
                        SegmentedEnumRow(
                            options = NavBarStyle.entries,
                            selected = appearance.navBarStyle,
                            label = { it.label },
                            onSelect = {
                                tick()
                                onNavBarStyleChange(it)
                            }
                        )

                        Text("Motion Level", style = MaterialTheme.typography.labelLarge)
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
                                Text("Haptic Feedback", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Subtle tick on connect, attach, cancel, and tab switch.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = appearance.hapticsEnabled,
                                onCheckedChange = {
                                    onHapticsEnabledChange(it)
                                    if (it) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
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
                            Text("Console & Log Font Size", style = MaterialTheme.typography.labelLarge)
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
                                activeTrackColor = MaterialTheme.colorScheme.primary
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
                                text = "08:14:02.118  @LOG  RX  USB  ECHO 0x5F OK • MT6768",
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
                                    Text("All Files Access", style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    text = if (hasAllFilesAccess) "Granted — direct access to Internal, microSD & USB drives"
                                    else "Scoped mode — SAF picker fallback active",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                Text("Recent Files History", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "$recentFilesCount saved shortcut${if (recentFilesCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        Text("Auto-Handshake Window", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "How long Monitor stays armed waiting for 0E8D:2000 / 0E8D:0003.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

                // === DIAGNOSTICS (OPT-IN, STRICTLY OFF BY DEFAULT) ===
                MtkSectionHeader(
                    title = "Diagnostics (Opt-in)",
                    icon = Icons.Rounded.BugReport,
                    accentColor = sem.warning
                )

                MtkSurfaceCard(
                    containerColor = if (testModeEnabled) sem.warningContainer.copy(alpha = 0.4f) else null,
                    borderColor = sem.warning.copy(alpha = if (testModeEnabled) 0.7f else 0.35f)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Test Mode: Parse Pasted Log",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (testModeEnabled) sem.warning else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "OFF by default. Parses pasted USB text locally; never simulates real USB hardware.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = testModeEnabled,
                                onCheckedChange = {
                                    tick()
                                    onToggleTestMode(it)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = sem.warning
                                ),
                                modifier = Modifier.testTag("test_mode_switch")
                            )
                        }

                        AnimatedVisibility(visible = testModeEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OfflineTestBanner()
                                OutlinedTextField(
                                    value = pastedLogInput,
                                    onValueChange = onPastedLogChange,
                                    label = { Text("Paste real USB log text") },
                                    placeholder = { Text("VID: 0E8D PID: 2000 HW_CODE: 0x0707 …") },
                                    minLines = 3,
                                    maxLines = 6,
                                    textStyle = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pasted_log_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onLoadSampleLog,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("load_sample_log_button")
                                    ) {
                                        Text("Sample Format", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = onParseLog,
                                        enabled = pastedLogInput.isNotBlank(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = sem.warning,
                                            contentColor = Color(0xFF1A1200)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("parse_pasted_log_button")
                                    ) {
                                        Text("Parse Log", fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (parsedLogResult != null) {
                                    ParsedLogPreviewCard(result = parsedLogResult)
                                }
                            }
                        }
                    }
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
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Primary Action",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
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
                    tint = Color.White,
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
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(126.dp)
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
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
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
