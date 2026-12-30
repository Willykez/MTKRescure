package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.example.ui.components.GlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.ConnectionStepState
import com.example.core.model.ConnectionStepperState
import com.example.ui.theme.LocalTelemetryColors

private data class StepNodeSpec(
    val number: Int,
    val label: String,
    val icon: ImageVector,
    val state: ConnectionStepState
)

@Composable
fun ConnectionStepperCard(
    stepper: ConnectionStepperState,
    modifier: Modifier = Modifier
) {
    val sem = LocalTelemetryColors.current
    val pulseTransition = rememberInfiniteTransition(label = "stepper_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val steps = listOf(
        StepNodeSpec(1, "USB\nDetected", Icons.Rounded.Usb, stepper.usbDetected),
        StepNodeSpec(2, "Handshake", Icons.Rounded.Memory, stepper.handshake),
        StepNodeSpec(3, "Sending\nDA", Icons.AutoMirrored.Rounded.Send, stepper.sendingDa),
        StepNodeSpec(4, stepper.readyLabel, Icons.Rounded.Check, stepper.ready)
    )

    fun colorFor(state: ConnectionStepState): Color = when (state) {
        ConnectionStepState.COMPLETED -> sem.okTeal
        ConnectionStepState.ACTIVE -> sem.blue
        ConnectionStepState.CANCELLED -> sem.warning
        ConnectionStepState.ERROR -> sem.danger
        ConnectionStepState.PENDING -> sem.mutedText.copy(alpha = 0.55f)
    }

    TelemetryCard(
        title = "CONNECTION STEPS",
        borderColor = sem.cardBorder,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                steps.forEachIndexed { idx, spec ->
                    val accent = colorFor(spec.state)
                    val isActive = spec.state == ConnectionStepState.ACTIVE
                    val isCompleted = spec.state == ConnectionStepState.COMPLETED
                    val isError = spec.state == ConnectionStepState.ERROR
                    val isCancelled = spec.state == ConnectionStepState.CANCELLED

                    Column(
                        modifier = Modifier.weight(1.1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(50.dp)
                        ) {
                            if (isActive) {
                                Canvas(modifier = Modifier.size(50.dp)) {
                                    drawCircle(
                                        color = accent.copy(alpha = pulseAlpha * 0.45f),
                                        radius = size.minDimension / 2f
                                    )
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isCompleted -> sem.okContainer
                                            isActive -> sem.blueContainer
                                            isCancelled -> sem.warningContainer
                                            isError -> sem.dangerContainer
                                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                                        }
                                    )
                                    .border(
                                        width = if (isActive || isCompleted || isError || isCancelled) 1.5.dp else 1.dp,
                                        color = accent,
                                        shape = CircleShape
                                    )
                            ) {
                                Icon(
                                    imageVector = when {
                                        isCompleted -> Icons.Rounded.Check
                                        isError -> Icons.Rounded.Close
                                        isCancelled -> Icons.Rounded.Pause
                                        else -> spec.icon
                                    },
                                    contentDescription = "Step ${spec.number}: ${spec.label.replace("\n", " ")}",
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            // Compact numeric badge pinned at bottom center
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.85f)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .size(17.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = spec.number.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = accent
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = spec.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (isActive || isCompleted) FontWeight.SemiBold else FontWeight.Normal,
                                lineHeight = 12.sp
                            ),
                            color = if (spec.state == ConnectionStepState.PENDING) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                accent
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }

                    if (idx < steps.lastIndex) {
                        val connectorColor = if (spec.state == ConnectionStepState.COMPLETED) {
                            sem.okTeal.copy(alpha = 0.8f)
                        } else {
                            sem.cardBorder
                        }
                        Canvas(
                            modifier = Modifier
                                .weight(0.55f)
                                .height(48.dp)
                        ) {
                            val y = size.height * 0.44f
                            drawLine(
                                color = connectorColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, sem.cardBorder.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dotColor = when {
                        stepper.ready == ConnectionStepState.ACTIVE ||
                            stepper.sendingDa == ConnectionStepState.ACTIVE ||
                            stepper.handshake == ConnectionStepState.ACTIVE ||
                            stepper.usbDetected == ConnectionStepState.ACTIVE -> sem.blue
                        stepper.ready == ConnectionStepState.ERROR ||
                            stepper.sendingDa == ConnectionStepState.ERROR ||
                            stepper.handshake == ConnectionStepState.ERROR ||
                            stepper.usbDetected == ConnectionStepState.ERROR -> sem.danger
                        stepper.ready == ConnectionStepState.CANCELLED ||
                            stepper.sendingDa == ConnectionStepState.CANCELLED ||
                            stepper.handshake == ConnectionStepState.CANCELLED ||
                            stepper.usbDetected == ConnectionStepState.CANCELLED -> sem.warning
                        stepper.ready == ConnectionStepState.COMPLETED -> sem.okTeal
                        else -> sem.mutedText
                    }
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stepper.statusNote,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }
        }
    }
}
