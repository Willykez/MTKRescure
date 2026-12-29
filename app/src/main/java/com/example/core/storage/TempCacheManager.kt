package com.example.core.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.core.model.CancellationToken
import com.example.core.model.formatByteSize
import com.example.core.transfer.TransferProgressMath
import com.example.core.transfer.TransferProgressTracker
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CompressedFormat(val label: String, val supportedInApp: Boolean, val userNote: String) {
    NONE("Uncompressed", true, ""),
    GZIP(".img.gz (GZIP)", true, "Supports one-tap streaming decompression to temporary cache."),
    XZ(".img.xz (XZ / LZMA2)", false, "Extract externally (e.g., ZArchiver) before flashing — XZ is not supported natively in pure Kotlin."),
    ZSTD(".img.zst (Zstandard)", false, "Extract externally (e.g., ZArchiver) before flashing — Zstandard is not supported natively in pure Kotlin."),
    SEVEN_Z(".7z (7-Zip)", false, "Extract externally (e.g., ZArchiver) before flashing — 7-Zip archives must be unpacked first."),
    ZIP(".zip", true, "Inspect in the ZIP Inspector sub-tab.")
}

data class GzipDecompressProgress(
    val writtenBytes: Long,
    val compressedReadEstimate: Long,
    val status: String
)

/**
 * Safe temporary cache manager rooted strictly at `cacheDir/mtkrescue_tmp`.
 * Checks available `StatFs` disk space before writing temp files and cleans stale artifacts safely.
 */
object TempCacheManager {
    private const val TMP_DIR_NAME = "mtkrescue_tmp"
    private const val SAFETY_HEADROOM_BYTES = 32L * 1024L * 1024L // 32 MiB minimum free reserve

    fun tmpDir(context: Context): File {
        val dir = File(context.cacheDir, TMP_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun availableBytes(context: Context): Long {
        return try {
            val dir = tmpDir(context)
            val stat = StatFs(dir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            0L
        }
    }

    fun hasSpaceFor(context: Context, requiredBytes: Long, reserveBytes: Long = SAFETY_HEADROOM_BYTES): Boolean {
        if (requiredBytes <= 0L) return true
        val avail = availableBytes(context)
        return avail >= (requiredBytes + reserveBytes)
    }

    fun createTempFile(context: Context, prefix: String, suffix: String): File {
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(32).ifBlank { "tmp" }
        val dir = tmpDir(context)
        return File(dir, "${safePrefix}_${System.currentTimeMillis()}$suffix")
    }

    /**
     * Deletes all temporary files in `cacheDir/mtkrescue_tmp`. Safe to call at app start or in finally.
     */
    fun cleanupAll(context: Context): Int {
        val dir = File(context.cacheDir, TMP_DIR_NAME)
        if (!dir.exists()) return 0
        var removed = 0
        dir.listFiles()?.forEach { f ->
            runCatching {
                if (f.isDirectory) f.deleteRecursively() else f.delete()
            }.onSuccess { ok -> if (ok) removed++ }
        }
        return removed
    }

    fun safeDelete(file: File?) {
        if (file == null) return
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    fun detectCompressedFormat(fileName: String): CompressedFormat {
        val lower = fileName.lowercase(Locale.US)
        return when {
            lower.endsWith(".gz") || lower.endsWith(".gzip") -> CompressedFormat.GZIP
            lower.endsWith(".xz") || lower.endsWith(".lzma") -> CompressedFormat.XZ
            lower.endsWith(".zst") || lower.endsWith(".zstd") -> CompressedFormat.ZSTD
            lower.endsWith(".7z") -> CompressedFormat.SEVEN_Z
            lower.endsWith(".zip") -> CompressedFormat.ZIP
            else -> CompressedFormat.NONE
        }
    }

    /**
     * Streams a `.img.gz` (or `.gz`) archive directly into `cacheDir/mtkrescue_tmp/<baseName>`.
     * Checks StatFs headroom up front and continuously during decompression to avoid filling device storage.
     */
    suspend fun decompressGzipToTemp(
        context: Context,
        resolver: ContentResolver,
        sourceUri: Uri,
        sourceName: String,
        compressedSizeBytes: Long,
        token: CancellationToken,
        onProgress: (GzipDecompressProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val estimatedMinOut = maxOf(compressedSizeBytes * 2L, 4L * 1024L * 1024L)
        val avail = availableBytes(context)
        if (avail < estimatedMinOut + SAFETY_HEADROOM_BYTES) {
            return@withContext Result.failure(
                IOException(
                    "Insufficient cache space for decompression: free=${formatByteSize(avail)}, " +
                        "recommended minimum=${formatByteSize(estimatedMinOut + SAFETY_HEADROOM_BYTES)}."
                )
            )
        }
        val strippedName = sourceName
            .replace(Regex("\\.(gz|gzip)$", RegexOption.IGNORE_CASE), "")
            .ifBlank { "decompressed.img" }
        val targetFile = createTempFile(
            context = context,
            prefix = strippedName.substringBeforeLast('.'),
            suffix = if (strippedName.contains('.')) ".${strippedName.substringAfterLast('.')}" else ".img"
        )
        var written = 0L
        try {
            val rawIn = resolver.openInputStream(sourceUri)
                ?: throw IOException("Unable to open compressed source URI.")
            rawIn.use { stream ->
                GZIPInputStream(stream, 65536).use { gzIn ->
                    FileOutputStream(targetFile).use { out ->
                        val buf = ByteArray(65536)
                        var lastCheckBytes = 0L
                        val tracker = TransferProgressTracker(
                            totalBytes = compressedSizeBytes.coerceAtLeast(0L),
                            phase = "Decompressing"
                        )
                        while (true) {
                            token.throwIfCancelled("Decompression cancelled at ${formatByteSize(written)}")
                            val n = gzIn.read(buf)
                            if (n < 0) break
                            if (n == 0) continue
                            out.write(buf, 0, n)
                            written += n
                            if (written - lastCheckBytes >= 16L * 1024L * 1024L) {
                                lastCheckBytes = written
                                if (availableBytes(context) < SAFETY_HEADROOM_BYTES) {
                                    throw IOException("Ran low on internal storage while decompressing (< 32 MiB free).")
                                }
                                val snap = tracker.update(written)
                                onProgress(
                                    GzipDecompressProgress(
                                        writtenBytes = written,
                                        compressedReadEstimate = compressedSizeBytes,
                                        status = "Decompressed ${TransferProgressMath.formatBytes(written)}" +
                                            if (snap.speedMBps >= 0.1) " • %.1f MB/s".format(snap.speedMBps) else ""
                                    )
                                )
                            }
                        }
                        out.flush()
                    }
                }
            }
            onProgress(
                GzipDecompressProgress(
                    writtenBytes = written,
                    compressedReadEstimate = compressedSizeBytes,
                    status = "Ready (${formatByteSize(written)})"
                )
            )
            Result.success(targetFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            safeDelete(targetFile)
            throw ce
        } catch (e: Exception) {
            safeDelete(targetFile)
            Result.failure(e)
        }
    }

    /**
     * Streaming SHA-256 hash using a 64 KiB buffer (never loads whole multi-GB image into RAM).
     */
    suspend fun computeSha256(
        resolver: ContentResolver,
        uri: Uri,
        token: CancellationToken? = null,
        totalBytes: Long = 0L,
        onProgress: ((String) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val tracker = TransferProgressTracker(totalBytes = totalBytes.coerceAtLeast(0L), phase = "Hashing")
            var hashed = 0L
            var lastReport = 0L
            resolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(65536)
                while (true) {
                    token?.throwIfCancelled("SHA-256 cancelled")
                    val n = stream.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        md.update(buf, 0, n)
                        hashed += n
                        if (onProgress != null && hashed - lastReport >= 16L * 1024L * 1024L) {
                            lastReport = hashed
                            onProgress(tracker.update(hashed).formatSummary(includeChunk = false))
                        }
                    }
                }
            } ?: throw IOException("Unable to open file for SHA-256.")
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            Result.success(hex)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
