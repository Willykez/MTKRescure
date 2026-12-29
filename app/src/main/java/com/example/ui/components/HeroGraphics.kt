package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.DeviceMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MtkDaBannerBrush
import kotlin.math.sin

/**
 * Pure Compose Canvas glowing SoC / smartphone hero visual for the Monitor tab.
 * Shifts glow hue dynamically by live USB mode (slate when disconnected,
 * emerald-teal for Preloader/Fastboot, cyan-blue for BROM 0E8D:0003).
 */
@Composable
fun MonitorHeroCanvas(
    mode: DeviceMode,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val targetGlow = when (mode) {
        DeviceMode.BROM -> sem.brom
        DeviceMode.PRELOADER -> sem.okTeal
        DeviceMode.FASTBOOT -> sem.ok
        DeviceMode.FASTBOOTD -> sem.blue
        DeviceMode.QUALCOMM_EDL -> sem.warning
        DeviceMode.ADB, DeviceMode.ADB_RECOVERY, DeviceMode.ADB_SIDELOAD -> sem.indigo
        DeviceMode.UNKNOWN_USB -> sem.warning
        DeviceMode.DISCONNECTED -> Color(0xFF475569)
    }
    val targetSecondary = when (mode) {
        DeviceMode.BROM -> sem.blue
        DeviceMode.PRELOADER -> sem.blue
        DeviceMode.FASTBOOT -> sem.okTeal
        DeviceMode.FASTBOOTD -> sem.indigo
        DeviceMode.QUALCOMM_EDL -> sem.warningDeep
        DeviceMode.ADB, DeviceMode.ADB_RECOVERY, DeviceMode.ADB_SIDELOAD -> sem.blue
        DeviceMode.UNKNOWN_USB -> sem.warningDeep
        DeviceMode.DISCONNECTED -> Color(0xFF334155)
    }
    val glow by animateColorAsState(targetGlow, tween(450), label = "hero_glow")
    val secondary by animateColorAsState(targetSecondary, tween(450), label = "hero_glow2")

    val infinite = rememberInfiniteTransition(label = "hero_pulse")
    val waveShift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "wave_shift"
    )
    val haloAlpha by infinite.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.40f,
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
        label = "halo_alpha"
    )

    val chipLabel = when (mode) {
        DeviceMode.BROM -> "BROM"
        DeviceMode.PRELOADER -> "PRELOADER"
        DeviceMode.FASTBOOT -> "FASTBOOT"
        DeviceMode.FASTBOOTD -> "FASTBOOTD"
        DeviceMode.QUALCOMM_EDL -> "EDL 9008"
        DeviceMode.ADB -> "ADB"
        DeviceMode.ADB_SIDELOAD -> "SIDELOAD"
        else -> "MTK USB"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f

            // Ambient radial glow behind angled device
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glow.copy(alpha = if (mode == DeviceMode.DISCONNECTED) 0.16f else haloAlpha),
                        secondary.copy(alpha = if (mode == DeviceMode.DISCONNECTED) 0.06f else 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = h * 0.95f
                ),
                radius = h * 0.95f,
                center = Offset(cx, cy)
            )

            // Flowing telemetry circuit waves (left & right)
            val lineCount = 5
            for (i in 0 until lineCount) {
                val frac = (i - 2).toFloat()
                val baseY = cy + frac * (h * 0.085f)
                val alpha = (0.34f - kotlin.math.abs(frac) * 0.08f).coerceAtLeast(0.08f)
                val lineColor = if (i % 2 == 0) glow else secondary
                val path = Path()
                val steps = 28
                for (s in 0..steps) {
                    val px = w * (s.toFloat() / steps)
                    val envelope = kotlin.math.sin((s.toFloat() / steps) * Math.PI).toFloat()
                    val py = baseY + sin(s * 0.42f + waveShift + i * 0.7f) * (10f * envelope)
                    if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(
                    path = path,
                    color = lineColor.copy(alpha = if (mode == DeviceMode.DISCONNECTED) alpha * 0.45f else alpha),
                    style = Stroke(width = 1.6f, cap = StrokeCap.Round)
                )
            }

            // Angled glowing smartphone silhouette + internal SoC die
            rotate(degrees = -26f, pivot = Offset(cx, cy)) {
                val bodyW = minOf(w * 0.40f, 152.dp.toPx())
                val bodyH = h * 0.62f
                val left = cx - bodyW / 2f
                val top = cy - bodyH / 2f

                // Outer glow edge
                drawRoundRect(
                    color = glow.copy(alpha = if (isConnected) 0.35f else 0.16f),
                    topLeft = Offset(left - 5f, top - 5f),
                    size = Size(bodyW + 10f, bodyH + 10f),
                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                    style = Stroke(width = 4f)
                )

                // Device body fill
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF0E1726), Color(0xFF1A2A42), Color(0xFF0C1524)),
                        start = Offset(left, top),
                        end = Offset(left + bodyW, top + bodyH)
                    ),
                    topLeft = Offset(left, top),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                )

                // Crisp metallic rim
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(glow.copy(alpha = 0.85f), secondary.copy(alpha = 0.65f)),
                        start = Offset(left, top),
                        end = Offset(left + bodyW, top + bodyH)
                    ),
                    topLeft = Offset(left, top),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                    style = Stroke(width = 2.2f)
                )

                // Internal SoC chip frame
                val chipSize = minOf(bodyW, bodyH) * 0.48f
                val chipLeft = cx - chipSize / 2f
                val chipTop = cy - chipSize / 2f

                // PCB pins around SoC die
                val pinCount = 4
                val pinStep = chipSize / (pinCount + 1)
                val pinLen = 8.dp.toPx()
                for (p in 1..pinCount) {
                    val px = chipLeft + pinStep * p
                    val py = chipTop + pinStep * p
                    drawLine(glow.copy(alpha = 0.65f), Offset(px, chipTop - pinLen), Offset(px, chipTop), 2f)
                    drawLine(glow.copy(alpha = 0.65f), Offset(px, chipTop + chipSize), Offset(px, chipTop + chipSize + pinLen), 2f)
                    drawLine(secondary.copy(alpha = 0.65f), Offset(chipLeft - pinLen, py), Offset(chipLeft, py), 2f)
                    drawLine(secondary.copy(alpha = 0.65f), Offset(chipLeft + chipSize, py), Offset(chipLeft + chipSize + pinLen, py), 2f)
                }

                // Glowing chip package
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF102033), Color(0xFF1E3A5F)),
                        start = Offset(chipLeft, chipTop),
                        end = Offset(chipLeft + chipSize, chipTop + chipSize)
                    ),
                    topLeft = Offset(chipLeft, chipTop),
                    size = Size(chipSize, chipSize),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
                drawRoundRect(
                    color = glow.copy(alpha = 0.9f),
                    topLeft = Offset(chipLeft, chipTop),
                    size = Size(chipSize, chipSize),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 1.8f)
                )
            }
        }

        // Crisp subtle badge floating inside the bottom-center chip readout
        Surface(
            shape = RoundedCornerShape(50),
            color = Color(0xFF0A1220).copy(alpha = 0.85f),
            border = BorderStroke(1.dp, glow.copy(alpha = 0.55f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            Text(
                text = if (isConnected) "$chipLabel • LINK UP" else chipLabel,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (mode == DeviceMode.DISCONNECTED) sem.mutedText else glow,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

/**
 * Purple-Indigo gradient banner card with custom Canvas stacked-chip illustration for DA & Payload tab.
 */
@Composable
fun DaHeroBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, Color(0xFF4338CA).copy(alpha = 0.55f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MtkDaBannerBrush)
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Canvas(modifier = Modifier.size(width = 88.dp, height = 74.dp)) {
                    val w = size.width
                    val h = size.height
                    val cx = w / 2f
                    val cy = h / 2f

                    // Soft indigo aura
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF6366F1).copy(alpha = 0.45f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = h * 0.72f
                        ),
                        radius = h * 0.72f,
                        center = Offset(cx, cy)
                    )

                    // Helper to draw isometric diamond slab
                    fun drawSlab(offsetY: Float, fillTop: Color, fillBottom: Color, stroke: Color) {
                        val halfW = w * 0.38f
                        val halfH = h * 0.21f
                        val thickness = 6.dp.toPx()
                        val midY = cy + offsetY

                        // Side skirt
                        val side = Path().apply {
                            moveTo(cx - halfW, midY)
                            lineTo(cx, midY + halfH)
                            lineTo(cx + halfW, midY)
                            lineTo(cx + halfW, midY + thickness)
                            lineTo(cx, midY + halfH + thickness)
                            lineTo(cx - halfW, midY + thickness)
                            close()
                        }
                        drawPath(side, color = fillBottom)

                        // Top diamond face
                        val top = Path().apply {
                            moveTo(cx, midY - halfH)
                            lineTo(cx + halfW, midY)
                            lineTo(cx, midY + halfH)
                            lineTo(cx - halfW, midY)
                            close()
                        }
                        drawPath(top, color = fillTop)
                        drawPath(top, color = stroke, style = Stroke(width = 1.6f))
                    }

                    // Stacked DA layers
                    drawSlab(
                        offsetY = 12.dp.toPx(),
                        fillTop = Color(0xFF1E3A8A),
                        fillBottom = Color(0xFF172554),
                        stroke = Color(0xFF38BDF8).copy(alpha = 0.8f)
                    )
                    drawSlab(
                        offsetY = 1.dp.toPx(),
                        fillTop = Color(0xFF4338CA),
                        fillBottom = Color(0xFF312E81),
                        stroke = Color(0xFF818CF8).copy(alpha = 0.9f)
                    )
                    drawSlab(
                        offsetY = (-10).dp.toPx(),
                        fillTop = Color(0xFF6366F1),
                        fillBottom = Color(0xFF4F46E5),
                        stroke = Color(0xFFC4B5FD)
                    )

                    // Inner glowing die square on top slab
                    val diePath = Path().apply {
                        val dY = cy - 10.dp.toPx()
                        moveTo(cx, dY - 6.dp.toPx())
                        lineTo(cx + 12.dp.toPx(), dY)
                        lineTo(cx, dY + 6.dp.toPx())
                        lineTo(cx - 12.dp.toPx(), dY)
                        close()
                    }
                    drawPath(diePath, color = Color(0xFFA5F3FC).copy(alpha = 0.9f))
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Select Your\nDownload Agent",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Choose a compatible DA binary for your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }
        }
    }
}

/**
 * Centered glowing circular lightning gauge for the Fastboot Flasher tab.
 * Sweep angle animates smoothly with real download/flash transfer progress.
 */
@Composable
fun FastbootGaugeCanvas(
    progressFraction: Float?,
    isRunning: Boolean,
    isConnected: Boolean,
    isCancelled: Boolean,
    isError: Boolean,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val accentTarget = when {
        isError -> sem.danger
        isCancelled -> sem.warning
        isRunning -> sem.ok
        isConnected -> sem.okTeal
        else -> Color(0xFF475569)
    }
    val accent by animateColorAsState(accentTarget, tween(350), label = "fb_gauge_color")
    val targetSweep = when {
        progressFraction != null -> (progressFraction.coerceIn(0f, 1f)) * 360f
        isRunning -> 240f
        isConnected -> 360f
        else -> 120f
    }
    val sweep by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "fb_gauge_sweep"
    )

    val pulse = rememberInfiniteTransition(label = "fb_halo")
    val haloAlpha by pulse.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "fb_halo_alpha"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(164.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.36f
                val strokeW = 9.dp.toPx()

                // Soft glowing outer halo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isConnected || isRunning) haloAlpha else 0.14f),
                            accent.copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.50f
                    ),
                    radius = size.minDimension * 0.50f,
                    center = center
                )

                // Dark inner circle disk
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF142434), Color(0xFF0C1524)),
                        center = center,
                        radius = radius
                    ),
                    radius = radius - strokeW / 2f,
                    center = center
                )

                // Track ring
                drawCircle(
                    color = Color(0xFF1E2D42),
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeW)
                )

                // Progress / status arc
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(accent, sem.okTeal.takeIf { !isError && !isCancelled } ?: accent, accent)
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }

            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = title,
                tint = if (isConnected || isRunning || isError || isCancelled) accent else sem.mutedText,
                modifier = Modifier.size(54.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
