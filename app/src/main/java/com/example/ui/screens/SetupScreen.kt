package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.model.formatByteSize
import com.example.core.storage.TempCacheManager
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.MtkStatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkThemeBackdrop
import com.example.ui.theme.contrastForeground
import java.io.File

private fun dirSizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { child ->
        total += if (child.isDirectory) dirSizeBytes(child) else child.length()
    }
    return total
}

private fun freeStorageBytes(context: Context): Long {
    return try {
        val stat = StatFs(context.filesDir.absolutePath)
        stat.availableBlocksLong * stat.blockSizeLong
    } catch (_: Exception) {
        0L
    }
}

/**
 * First-run (and Settings-reopenable) Device Readiness Checklist.
 * Runs strictly real Android API checks refreshed automatically on ON_RESUME.
 */
@Composable
fun SetupScreen(
    onRequestAllFilesAccess: () -> Unit,
    onContinue: () -> Unit,
    isReopenedFromSettings: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (isReopenedFromSettings) {
        BackHandler(onBack = onContinue)
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sem = LocalTelemetryColors.current

    var hasUsbHost by remember {
        mutableStateOf(context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST))
    }
    var hasAllFiles by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
            else ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasNotifPerm by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }
    var freeBytes by remember { mutableLongStateOf(freeStorageBytes(context)) }
    var tempCacheBytes by remember {
        mutableLongStateOf(dirSizeBytes(File(context.cacheDir, "mtkrescue_tmp")))
    }
    var cacheCleanMessage by remember { mutableStateOf<String?>(null) }

    fun refreshChecks() {
        hasUsbHost = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        hasNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        freeBytes = freeStorageBytes(context)
        tempCacheBytes = dirSizeBytes(File(context.cacheDir, "mtkrescue_tmp"))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshChecks()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
    }

    MtkThemeBackdrop(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isReopenedFromSettings) "Device Readiness" else "Welcome to MtkRescue",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = sem.textPrimary
                    )
                    Text(
                        text = "Live hardware, storage & USB OTG readiness checks",
                        style = MaterialTheme.typography.bodySmall,
                        color = sem.textSecondary
                    )
                }
                TextButton(
                    onClick = onContinue,
                    modifier = Modifier.testTag("setup_skip_button")
                ) {
                    Text(
                        text = if (isReopenedFromSettings) "Done" else "Skip for now",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. USB Host (OTG)
                SetupCheckCard(
                    icon = Icons.Rounded.Usb,
                    title = "USB Host (OTG) Hardware",
                    badgeText = if (hasUsbHost) "SUPPORTED" else "MISSING",
                    badgeColor = if (hasUsbHost) sem.okTeal else sem.danger,
                    detail = if (hasUsbHost) {
                        "This device reports android.hardware.usb.host and can communicate with MTK BROM/Preloader and Fastboot phones over OTG."
                    } else {
                        "Warning: This phone does not advertise USB Host hardware support. Direct OTG flashing may not work."
                    }
                )

                // 2. All Files Access
                SetupCheckCard(
                    icon = Icons.Rounded.FolderOpen,
                    title = "All Files Access (Android 11+)",
                    badgeText = if (hasAllFiles) "GRANTED" else "SAF ONLY",
                    badgeColor = if (hasAllFiles) sem.okTeal else sem.warning,
                    detail = if (hasAllFiles) {
                        "Direct browsing across Internal Storage, microSD, and USB drives is ready with live header inspection and fast ZIP browsing."
                    } else {
                        "Optional. If skipped, you can still pick firmware and images safely via Android's built-in system document picker (SAF)."
                    }
                ) {
                    if (!hasAllFiles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        OutlinedButton(
                            onClick = onRequestAllFilesAccess,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("setup_grant_all_files_button")
                        ) {
                            Text("Grant All Files Access", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // 3. Notifications (Optional, API 33+)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SetupCheckCard(
                        icon = Icons.Rounded.Notifications,
                        title = "Notifications (Optional)",
                        badgeText = if (hasNotifPerm) "ENABLED" else "OPTIONAL",
                        badgeColor = if (hasNotifPerm) sem.okTeal else sem.textSecondary,
                        detail = "Allows optional status alerts on Android 13+. Completely optional for USB flashing."
                    ) {
                        if (!hasNotifPerm) {
                            OutlinedButton(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("setup_notifications_button")
                            ) {
                                Text("Enable Notifications (Optional)")
                            }
                        }
                    }
                }

                // 4. Storage & Temp Cache
                SetupCheckCard(
                    icon = Icons.Rounded.Storage,
                    title = "Storage & Temp Cache",
                    badgeText = formatByteSize(freeBytes) + " FREE",
                    badgeColor = if (freeBytes > 512L * 1024L * 1024L) sem.okTeal else sem.warning,
                    detail = "Free space via StatFs. Temporary decompression cache: ${formatByteSize(tempCacheBytes)} in cacheDir/mtkrescue_tmp."
                ) {
                    if (tempCacheBytes > 0L) {
                        OutlinedButton(
                            onClick = {
                                val removed = TempCacheManager.cleanupAll(context)
                                tempCacheBytes = dirSizeBytes(File(context.cacheDir, "mtkrescue_tmp"))
                                cacheCleanMessage = "Removed $removed temp file(s)."
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, sem.warning.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("setup_clean_cache_button")
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clean Temp Cache (${formatByteSize(tempCacheBytes)})")
                        }
                    }
                    cacheCleanMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.okTeal
                        )
                    }
                }

                // 5. USB Quick Guide Card
                LiquidGlassCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "USB Quick Guide",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = sem.textPrimary
                        )
                        HorizontalDivider(color = sem.cardBorder.copy(alpha = 0.6f))
                        GuideBullet("Use a short, firmly seated OTG adapter/cable — loose adapters drop Preloader during its 2-second boot window.")
                        GuideBullet("MTK modes: BROM (0E8D:0003), Preloader (0E8D:2000), Fastboot & fastbootd. Arm Wait & Auto-Handshake before plugging in.")
                        GuideBullet("Persistent USB auto-grant without the permission dialog requires res/xml/device_filter.xml when built from the exported Android project.")
                    }
                }

                Spacer(Modifier.height(6.dp))
            }

            // Bottom Primary CTA
            Button(
                onClick = onContinue,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = contrastForeground(MaterialTheme.colorScheme.primary)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .height(52.dp)
                    .testTag("setup_continue_button")
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isReopenedFromSettings) "Back to App" else "Continue to App",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SetupCheckCard(
    icon: ImageVector,
    title: String,
    badgeText: String,
    badgeColor: Color,
    detail: String,
    extra: @Composable () -> Unit = {}
) {
    val sem = LocalTelemetryColors.current
    LiquidGlassCard(
        borderColor = if (badgeColor == sem.danger) sem.danger.copy(alpha = 0.6f) else sem.cardBorder
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (badgeColor == sem.danger) Icons.Rounded.WarningAmber else icon,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = sem.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                MtkStatusPill(
                    label = badgeText,
                    accentColor = badgeColor,
                    showDot = false
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = sem.textSecondary
            )
            extra()
        }
    }
}

@Composable
private fun GuideBullet(text: String) {
    val sem = LocalTelemetryColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "•",
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
            color = sem.textSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}
