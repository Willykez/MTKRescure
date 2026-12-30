package com.example.core.jobs

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.core.state.JobForegroundHooks
import java.util.concurrent.ConcurrentHashMap

/**
 * Android Foreground Service (`connectedDevice`) backing [JobForegroundHooks].
 *
 * Shows a live low-importance progress notification with speed/ETA and a Cancel action
 * wired straight to the active coroutine/transfer cancellation token.
 * Gracefully falls back (catching [SecurityException] / [IllegalStateException]) if
 * Android 14+ rejects `connectedDevice` for non-USB local jobs such as ZIP extraction.
 */
class TransferForegroundService : Service() {

    companion object {
        const val ACTION_START_OR_UPDATE = "com.example.action.JOB_START_OR_UPDATE"
        const val ACTION_CANCEL_ACTIVE = "com.example.action.JOB_CANCEL_ACTIVE"
        const val ACTION_STOP = "com.example.action.JOB_STOP"

        private const val EXTRA_JOB_ID = "extra_job_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_BYTES_DONE = "extra_bytes_done"
        private const val EXTRA_TOTAL_BYTES = "extra_total_bytes"
        private const val EXTRA_SPEED_MBPS = "extra_speed_mbps"
        private const val EXTRA_ETA_SEC = "extra_eta_sec"

        private const val PROGRESS_THROTTLE_MS = 250L

        private val cancelCallbacks = ConcurrentHashMap<String, () -> Unit>()
        @Volatile
        private var currentJobId: String? = null
        @Volatile
        private var serviceActive: Boolean = false
        @Volatile
        private var lastProgressPostMs: Long = 0L

        fun createHooks(appContext: Context): JobForegroundHooks {
            val ctx = appContext.applicationContext
            return object : JobForegroundHooks {
                override fun onJobStarted(
                    jobId: String,
                    title: String,
                    detail: String,
                    isUsbJob: Boolean,
                    onCancel: (() -> Unit)?
                ) {
                    currentJobId = jobId
                    if (onCancel != null) {
                        cancelCallbacks[jobId] = onCancel
                    }
                    lastProgressPostMs = SystemClock.elapsedRealtime()

                    val intent = Intent(ctx, TransferForegroundService::class.java).apply {
                        action = ACTION_START_OR_UPDATE
                        putExtra(EXTRA_JOB_ID, jobId)
                        putExtra(EXTRA_TITLE, title)
                        putExtra(EXTRA_DETAIL, detail)
                        putExtra(EXTRA_BYTES_DONE, 0L)
                        putExtra(EXTRA_TOTAL_BYTES, 0L)
                    }
                    try {
                        ContextCompat.startForegroundService(ctx, intent)
                        serviceActive = true
                    } catch (_: SecurityException) {
                        // Android 14+ may reject connectedDevice when no USB permission is held (e.g. local ZIP jobs).
                        serviceActive = false
                    } catch (_: IllegalStateException) {
                        serviceActive = false
                    }
                }

                override fun onJobProgress(
                    jobId: String,
                    title: String,
                    detail: String,
                    bytesDone: Long,
                    totalBytes: Long,
                    speedMBps: Double?,
                    etaSeconds: Long?
                ) {
                    if (!serviceActive || currentJobId != jobId) return
                    val now = SystemClock.elapsedRealtime()
                    if (bytesDone < totalBytes && now - lastProgressPostMs < PROGRESS_THROTTLE_MS) return
                    lastProgressPostMs = now

                    val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                    val notif = JobNotifications.buildActiveNotification(
                        context = ctx,
                        title = title,
                        detail = detail,
                        bytesDone = bytesDone,
                        totalBytes = totalBytes,
                        speedMBps = speedMBps,
                        etaSeconds = etaSeconds,
                        cancelIntent = buildCancelPendingIntent(ctx, jobId)
                    )
                    runCatching { nm.notify(JobNotifications.ACTIVE_NOTIFICATION_ID, notif) }
                }

                override fun onJobFinished(
                    jobId: String,
                    title: String,
                    success: Boolean,
                    message: String
                ) {
                    cancelCallbacks.remove(jobId)
                    if (currentJobId == jobId) {
                        currentJobId = null
                        stopSafely(ctx)
                        runCatching {
                            val nm = ctx.getSystemService(NotificationManager::class.java)
                            nm?.notify(
                                JobNotifications.RESULT_NOTIFICATION_ID,
                                JobNotifications.buildResultNotification(ctx, title, message, success)
                            )
                        }
                    }
                }

                override fun onJobCancelled(
                    jobId: String,
                    title: String,
                    message: String
                ) {
                    cancelCallbacks.remove(jobId)
                    if (currentJobId == jobId) {
                        currentJobId = null
                        stopSafely(ctx)
                        runCatching {
                            val nm = ctx.getSystemService(NotificationManager::class.java)
                            nm?.notify(
                                JobNotifications.RESULT_NOTIFICATION_ID,
                                JobNotifications.buildResultNotification(ctx, title, message, success = false)
                            )
                        }
                    }
                }
            }
        }

        private fun stopSafely(context: Context) {
            if (!serviceActive) return
            serviceActive = false
            runCatching {
                context.stopService(Intent(context, TransferForegroundService::class.java))
            }
        }

        private fun buildCancelPendingIntent(context: Context, jobId: String): PendingIntent {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_CANCEL_ACTIVE
                putExtra(EXTRA_JOB_ID, jobId)
            }
            return PendingIntent.getService(
                context,
                jobId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_ACTIVE -> {
                val targetId = intent.getStringExtra(EXTRA_JOB_ID) ?: currentJobId
                if (targetId != null) {
                    cancelCallbacks.remove(targetId)?.invoke()
                }
                stopForegroundSafely()
                stopSelf()
            }
            ACTION_STOP -> {
                stopForegroundSafely()
                stopSelf()
            }
            ACTION_START_OR_UPDATE, null -> {
                val jobId = intent?.getStringExtra(EXTRA_JOB_ID) ?: currentJobId ?: "job"
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "MtkRescue Transfer"
                val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty()
                val bytesDone = intent?.getLongExtra(EXTRA_BYTES_DONE, 0L) ?: 0L
                val totalBytes = intent?.getLongExtra(EXTRA_TOTAL_BYTES, 0L) ?: 0L
                val speedMBps = if (intent?.hasExtra(EXTRA_SPEED_MBPS) == true) {
                    intent.getDoubleExtra(EXTRA_SPEED_MBPS, 0.0)
                } else null
                val etaSec = if (intent?.hasExtra(EXTRA_ETA_SEC) == true) {
                    intent.getLongExtra(EXTRA_ETA_SEC, 0L)
                } else null

                val notification = JobNotifications.buildActiveNotification(
                    context = this,
                    title = title,
                    detail = detail,
                    bytesDone = bytesDone,
                    totalBytes = totalBytes,
                    speedMBps = speedMBps,
                    etaSeconds = etaSec,
                    cancelIntent = buildCancelPendingIntent(this, jobId)
                )
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ServiceCompat.startForeground(
                            this,
                            JobNotifications.ACTIVE_NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                        )
                    } else {
                        startForeground(JobNotifications.ACTIVE_NOTIFICATION_ID, notification)
                    }
                    serviceActive = true
                } catch (_: SecurityException) {
                    serviceActive = false
                    stopSelf()
                } catch (_: IllegalStateException) {
                    serviceActive = false
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundSafely() {
        serviceActive = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onDestroy() {
        serviceActive = false
        super.onDestroy()
    }
}
