package com.example.core.transfer

import java.util.Locale
import kotlin.math.roundToLong

/**
 * Immutable snapshot returned by [TransferProgressMath].
 * Uses [Long] byte counters so images larger than 4 GB never overflow.
 */
data class TransferProgressSnapshot(
    val bytesDone: Long,
    val totalBytes: Long,
    val fraction: Float,
    val speedBytesPerSec: Double,
    val etaSeconds: Long?,
    val chunkIndex: Int? = null,
    val chunkCount: Int? = null,
    val phase: String = ""
) {
    val speedMBps: Double
        get() = speedBytesPerSec / (1024.0 * 1024.0)

    val percentInt: Int
        get() = (fraction.coerceIn(0f, 1f) * 100f).toInt()

    /**
     * Compact human-readable readout, e.g.:
     * "64.2 MB / 1.84 GB • 18.4 MB/s • 1:38 left"
     */
    fun formatSummary(includeChunk: Boolean = true): String =
        TransferProgressMath.formatSummary(
            snapshot = this,
            includeChunk = includeChunk
        )
}

/**
 * Pure, stateless transfer progress & EMA speed math helper.
 * Safe against zero/negative totals, zero elapsed time, and >4 GB files.
 */
object TransferProgressMath {
    const val DEFAULT_EMA_ALPHA = 0.28

    /**
     * Computes exact progress fraction in [0f, 1f] using [Long]/[Double] math.
     */
    fun fraction(bytesDone: Long, totalBytes: Long): Float {
        if (totalBytes <= 0L) return 0f
        val safeDone = bytesDone.coerceAtLeast(0L)
        if (safeDone >= totalBytes) return 1f
        return (safeDone.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Updates an exponential moving average (EMA) transfer speed in bytes/second.
     */
    fun updateEmaSpeed(
        previousSpeedBps: Double,
        deltaBytes: Long,
        deltaElapsedMs: Long,
        alpha: Double = DEFAULT_EMA_ALPHA
    ): Double {
        if (deltaBytes <= 0L || deltaElapsedMs <= 0L) {
            return previousSpeedBps.coerceAtLeast(0.0)
        }
        val instantBps = (deltaBytes.toDouble() * 1000.0) / deltaElapsedMs.toDouble()
        val safeAlpha = alpha.coerceIn(0.05, 1.0)
        return if (previousSpeedBps <= 0.0) {
            instantBps.coerceAtLeast(0.0)
        } else {
            ((safeAlpha * instantBps) + ((1.0 - safeAlpha) * previousSpeedBps)).coerceAtLeast(0.0)
        }
    }

    /**
     * Computes average speed over the full elapsed window.
     */
    fun averageSpeedBps(bytesDone: Long, totalElapsedMs: Long): Double {
        if (bytesDone <= 0L || totalElapsedMs <= 0L) return 0.0
        return (bytesDone.toDouble() * 1000.0) / totalElapsedMs.toDouble()
    }

    /**
     * Estimates remaining seconds with zero divide-by-zero or negative ETA glitches.
     */
    fun estimateEtaSeconds(bytesDone: Long, totalBytes: Long, speedBytesPerSec: Double): Long? {
        if (totalBytes <= 0L || speedBytesPerSec <= 1.0) return null
        val remaining = (totalBytes - bytesDone.coerceAtLeast(0L))
        if (remaining <= 0L) return 0L
        val seconds = (remaining.toDouble() / speedBytesPerSec).roundToLong()
        return seconds.coerceAtLeast(0L)
    }

    /**
     * Stateless calculation returning a full [TransferProgressSnapshot].
     */
    fun compute(
        bytesDone: Long,
        totalBytes: Long,
        previousSpeedBps: Double,
        deltaBytes: Long,
        deltaElapsedMs: Long,
        phase: String = "",
        chunkIndex: Int? = null,
        chunkCount: Int? = null,
        alpha: Double = DEFAULT_EMA_ALPHA
    ): TransferProgressSnapshot {
        val safeDone = bytesDone.coerceAtLeast(0L)
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val emaBps = updateEmaSpeed(previousSpeedBps, deltaBytes, deltaElapsedMs, alpha)
        return TransferProgressSnapshot(
            bytesDone = safeDone,
            totalBytes = safeTotal,
            fraction = fraction(safeDone, safeTotal),
            speedBytesPerSec = emaBps,
            etaSeconds = estimateEtaSeconds(safeDone, safeTotal, emaBps),
            chunkIndex = chunkIndex?.takeIf { it > 0 },
            chunkCount = chunkCount?.takeIf { it > 0 },
            phase = phase
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes.toDouble() / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatEta(etaSeconds: Long?): String? {
        val sec = etaSeconds?.coerceAtLeast(0L) ?: return null
        if (sec >= 3600L) {
            val h = sec / 3600L
            val m = (sec % 3600L) / 60L
            val s = sec % 60L
            return String.format(Locale.US, "%d:%02d:%02d left", h, m, s)
        }
        val m = sec / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%d:%02d left", m, s)
    }

    fun formatSummary(snapshot: TransferProgressSnapshot, includeChunk: Boolean = true): String {
        val parts = mutableListOf<String>()
        if (includeChunk && snapshot.chunkIndex != null && snapshot.chunkCount != null) {
            parts.add("Chunk ${snapshot.chunkIndex} / ${snapshot.chunkCount}")
        }
        val sizePart = if (snapshot.totalBytes > 0L) {
            "${formatBytes(snapshot.bytesDone)} / ${formatBytes(snapshot.totalBytes)}"
        } else {
            formatBytes(snapshot.bytesDone)
        }
        parts.add(sizePart)
        if (snapshot.speedMBps >= 0.05) {
            parts.add(String.format(Locale.US, "%.1f MB/s", snapshot.speedMBps))
        }
        formatEta(snapshot.etaSeconds)?.let { parts.add(it) }
        return parts.joinToString(" • ")
    }
}

/**
 * Lightweight stateful tracker wrapper over [TransferProgressMath] for streaming loops
 * (Fastboot upload, sparse chunking, `.img.gz` decompression, and SHA-256 hashing).
 */
class TransferProgressTracker(
    private val totalBytes: Long,
    private val phase: String = "",
    private val chunkIndex: Int? = null,
    private val chunkCount: Int? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastBytes: Long = 0L
    private var lastTimestampMs: Long = nowMs()
    private var emaSpeedBps: Double = 0.0

    fun update(bytesDone: Long, phaseOverride: String = phase): TransferProgressSnapshot {
        val now = nowMs()
        val deltaBytes = (bytesDone - lastBytes).coerceAtLeast(0L)
        val deltaMs = (now - lastTimestampMs).coerceAtLeast(0L)
        val snap = TransferProgressMath.compute(
            bytesDone = bytesDone,
            totalBytes = totalBytes,
            previousSpeedBps = emaSpeedBps,
            deltaBytes = deltaBytes,
            deltaElapsedMs = deltaMs,
            phase = phaseOverride,
            chunkIndex = chunkIndex,
            chunkCount = chunkCount
        )
        if (deltaMs > 0L && deltaBytes > 0L) {
            emaSpeedBps = snap.speedBytesPerSec
            lastBytes = bytesDone.coerceAtLeast(0L)
            lastTimestampMs = now
        }
        return snap
    }
}
