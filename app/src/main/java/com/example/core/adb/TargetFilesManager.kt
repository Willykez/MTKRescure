package com.example.core.adb

import android.content.Context
import android.hardware.usb.UsbDevice
import com.example.core.model.CancellationToken
import com.example.core.storage.StorageManagerHelper
import com.example.core.transfer.TransferProgressSnapshot
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * High-level remote file operations built over [AdbProtocol] sync & shell channels.
 * Sanitizes remote shell arguments strictly and confines local pull outputs safely.
 */
class TargetFilesManager(
    private val context: Context,
    private val adbProtocol: AdbProtocol
) {
    companion object {
        const val MAX_TEXT_PREVIEW_BYTES = 256L * 1024L
        val QUICK_ROOTS = listOf("/sdcard", "/sdcard/Download", "/tmp", "/data")

        fun isValidRemotePath(path: String): Boolean {
            if (path.isBlank() || !path.startsWith("/")) return false
            if (path.contains('\u0000') || path.contains('\n') || path.contains('\r')) return false
            return true
        }

        /**
         * Single-quotes an argument strictly for POSIX `sh` execution on target `adbd`.
         */
        fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"

        fun resolvePullDestination(baseDir: File, remotePath: String): File {
            val fileName = remotePath.substringAfterLast('/').ifBlank { "pulled_file" }
                .replace('/', '_')
                .replace('\\', '_')
            val target = File(baseDir, fileName)
            val rootCanonical = baseDir.canonicalPath
            val targetCanonical = target.canonicalPath
            if (targetCanonical != rootCanonical && !targetCanonical.startsWith(rootCanonical + File.separator)) {
                throw SecurityException("Blocked unsafe pull destination path: $fileName")
            }
            return target
        }
    }

    suspend fun list(
        device: UsbDevice,
        remotePath: String,
        token: CancellationToken
    ): Result<List<AdbRemoteEntry>> {
        if (!isValidRemotePath(remotePath)) {
            return Result.failure(IllegalArgumentException("Invalid remote path: $remotePath"))
        }
        return adbProtocol.withSession(device, token) { adb ->
            adb.syncList(remotePath, token)
        }
    }

    suspend fun pullToPhone(
        device: UsbDevice,
        remotePath: String,
        expectedSize: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit = {}
    ): Result<File> {
        if (!isValidRemotePath(remotePath)) {
            return Result.failure(IllegalArgumentException("Invalid remote path: $remotePath"))
        }
        val destDir = File(StorageManagerHelper.downloadsDir(), "MtkRescue/pulled").apply { mkdirs() }
        val outFile = try {
            resolvePullDestination(destDir, remotePath)
        } catch (e: SecurityException) {
            return Result.failure(e)
        }

        val res = adbProtocol.withSession(device, token) { adb ->
            try {
                FileOutputStream(outFile).use { fos ->
                    adb.syncPullToStream(
                        remotePath = remotePath,
                        outputStream = fos,
                        expectedSize = expectedSize,
                        freeSpaceDir = destDir,
                        token = token,
                        onProgress = onProgress
                    )
                }
                outFile
            } catch (t: Throwable) {
                runCatching { if (outFile.exists()) outFile.delete() }
                throw t
            }
        }
        return res
    }

    suspend fun pushFromPhone(
        device: UsbDevice,
        localFile: File,
        remoteDir: String,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit = {}
    ): Result<String> {
        if (!localFile.exists() || !localFile.canRead()) {
            return Result.failure(IOException("Local file is unreadable: ${localFile.name}"))
        }
        if (!isValidRemotePath(remoteDir)) {
            return Result.failure(IllegalArgumentException("Invalid remote directory: $remoteDir"))
        }
        val cleanDir = remoteDir.trimEnd('/').ifEmpty { "/" }
        val remotePath = if (cleanDir == "/") "/${localFile.name}" else "$cleanDir/${localFile.name}"
        return adbProtocol.withSession(device, token) { adb ->
            adb.syncPush(localFile, remotePath, token, onProgress)
            remotePath
        }
    }

    suspend fun pullTextPreview(
        device: UsbDevice,
        remotePath: String,
        token: CancellationToken
    ): Result<File> {
        if (!isValidRemotePath(remotePath)) {
            return Result.failure(IllegalArgumentException("Invalid remote path: $remotePath"))
        }
        val previewDir = File(context.cacheDir, "mtkrescue_tmp/adb_preview").apply { mkdirs() }
        val tmpFile = resolvePullDestination(previewDir, remotePath)
        return adbProtocol.withSession(device, token) { adb ->
            try {
                FileOutputStream(tmpFile).use { fos ->
                    adb.syncPullToStream(
                        remotePath = remotePath,
                        outputStream = fos,
                        maxBytes = MAX_TEXT_PREVIEW_BYTES,
                        token = token
                    )
                }
                tmpFile
            } catch (t: Throwable) {
                runCatching { if (tmpFile.exists()) tmpFile.delete() }
                throw t
            }
        }
    }

    suspend fun createFolder(
        device: UsbDevice,
        parentDir: String,
        folderName: String,
        token: CancellationToken
    ): Result<String> {
        val cleanName = folderName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains('\u0000') || cleanName == "." || cleanName == "..") {
            return Result.failure(IllegalArgumentException("Invalid folder name."))
        }
        val target = if (parentDir.endsWith("/")) "$parentDir$cleanName" else "$parentDir/$cleanName"
        if (!isValidRemotePath(target)) {
            return Result.failure(IllegalArgumentException("Invalid folder path."))
        }
        return adbProtocol.withSession(device, token) { adb ->
            adb.shell("mkdir -p ${shellQuote(target)}", token)
        }
    }

    suspend fun deleteEntry(
        device: UsbDevice,
        remotePath: String,
        isDirectory: Boolean,
        token: CancellationToken
    ): Result<String> {
        if (!isValidRemotePath(remotePath) || remotePath in setOf("/", "/sdcard", "/data", "/system", "/vendor", "/tmp")) {
            return Result.failure(SecurityException("Refusing to delete protected root path: $remotePath"))
        }
        val flag = if (isDirectory) "-rf" else "-f"
        return adbProtocol.withSession(device, token) { adb ->
            adb.shell("rm $flag ${shellQuote(remotePath)}", token)
        }
    }
}
