package com.example.core.jobs

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.transfer.TransferProgressMath
import java.util.Locale

/**
 * Notification channel and builder helper for long-running USB and file transfers.
 */
object JobNotifications {
    const val CHANNEL_ID = "mtkrescue_transfers"
    const val CHANNEL_NAME = "USB & File Transfers"
    const val ACTIVE_NOTIFICATION_ID = 4101
    const val RESULT_NOTIFICATION_ID = 4102

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live progress and cancel controls for active flashing, ADB, and archive jobs."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun buildActiveNotification(
        context: Context,
        title: String,
        detail: String,
        bytesDone: Long,
        totalBytes: Long,
        speedMBps: Double?,
        etaSeconds: Long?,
        cancelIntent: PendingIntent?
    ): Notification {
        ensureChannel(context)
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusLine = buildString {
            if (detail.isNotBlank()) append(detail)
            if (totalBytes > 0L) {
                if (isNotEmpty()) append(" • ")
                append(TransferProgressMath.formatBytes(bytesDone))
                append(" / ")
                append(TransferProgressMath.formatBytes(totalBytes))
            }
            if (speedMBps != null && speedMBps >= 0.05) {
                if (isNotEmpty()) append(" • ")
                append(String.format(Locale.US, "%.1f MB/s", speedMBps))
            }
            TransferProgressMath.formatEta(etaSeconds)?.let { eta ->
                if (isNotEmpty()) append(" • ")
                append(eta)
            }
        }

        val determinate = totalBytes > 0L
        val maxVal = 1000
        val progressVal = if (determinate) {
            (TransferProgressMath.fraction(bytesDone, totalBytes) * maxVal).toInt().coerceIn(0, maxVal)
        } else {
            0
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { "MtkRescue Transfer" })
            .setContentText(statusLine.ifBlank { "Working…" })
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(maxVal, progressVal, !determinate)

        if (cancelIntent != null) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelIntent
            )
        }
        return builder.build()
    }

    fun buildResultNotification(
        context: Context,
        title: String,
        message: String,
        success: Boolean
    ): Notification {
        ensureChannel(context)
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (success) "$title — Done" else "$title — Stopped")
            .setContentText(message)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
