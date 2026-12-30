package com.example.core.storage

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import com.example.core.model.CancellationToken
import com.example.core.model.formatByteSize
import com.example.core.state.JobForegroundRegistry
import com.example.core.transfer.TransferProgressTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class ZipPackageType(val label: String) {
    AB_PAYLOAD_OTA("A/B Payload OTA"),
    LEGACY_BLOCK_OTA("Legacy Block OTA"),
    FASTBOOT_IMAGES_ZIP("Fastboot Images ZIP"),
    STANDARD_ARCHIVE("Standard Archive")
}

data class ZipEntryInfo(
    val name: String,
    val isDirectory: Boolean,
    val compressedSizeBytes: Long,
    val uncompressedSizeBytes: Long,
    val crc32Hex: String?,
    val isTextPreviewable: Boolean
) {
    val compressionRatioPercent: Int?
        get() {
            if (isDirectory || uncompressedSizeBytes <= 0L || compressedSizeBytes < 0L) return null
            val saved = 1.0 - (compressedSizeBytes.toDouble() / uncompressedSizeBytes.toDouble())
            return (saved * 100.0).toInt().coerceIn(0, 99)
        }
}

data class ZipBrowseResult(
    val displayName: String,
    val packageType: ZipPackageType,
    val entries: List<ZipEntryInfo>,
    val totalUncompressedBytes: Long,
    val usedStreamingScan: Boolean
)

data class ZipExtractProgress(
    val currentEntry: String,
    val extractedFiles: Int,
    val totalFiles: Int,
    val bytesDone: Long,
    val totalBytes: Long,
    val summary: String,
    val fraction: Float
)

data class ZipExtractReport(
    val destinationPath: String,
    val filesExtracted: Int,
    val bytesExtracted: Long
)

/**
 * Pure-Kotlin ZIP browse, preview, selective extract, and bundle suite built solely
 * on `java.util.zip` with strict Zip-Slip, bomb-ratio, and StatFs free-space safeguards.
 */
object ZipTools {
    private const val STREAM_BUFFER_SIZE = 65536 // 64 KB
    private const val FREE_SPACE_RESERVE_BYTES = 32L * 1024L * 1024L // 32 MiB
    private const val MAX_CUMULATIVE_EXTRACT_BYTES = 16L * 1024L * 1024L * 1024L // 16 GiB cap
    private const val BOMB_RATIO_LIMIT = 100.0
    private const val BOMB_CHECK_MIN_UNCOMPRESSED = 10L * 1024L * 1024L // 10 MiB

    /**
     * Validates an archive entry path against Zip-Slip traversal (`..`, leading `/` or `\`, drive prefixes).
     */
    fun isEntryNameSafe(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.contains('\u0000')) return false
        if (entryName.startsWith("/") || entryName.startsWith("\\")) return false
        if (entryName.length >= 2 && entryName[0].isLetter() && entryName[1] == ':') return false
        val normalized = entryName.replace('\\', '/')
        val segments = normalized.split('/')
        return segments.none { it == ".." }
    }

    /**
     * Resolves an entry path strictly underneath [destRoot] using canonical path confinement.
     */
    fun resolveSafeDestination(destRoot: File, entryName: String): File {
        if (!isEntryNameSafe(entryName)) {
            throw SecurityException("Rejected unsafe archive entry path: $entryName")
        }
        val cleanRelative = entryName.replace('\\', '/')
        val rootCanonical = destRoot.canonicalPath
        val targetFile = File(destRoot, cleanRelative)
        val targetCanonical = targetFile.canonicalPath
        if (targetCanonical != rootCanonical && !targetCanonical.startsWith(rootCanonical + File.separator)) {
            throw SecurityException("Zip-Slip blocked for entry: $entryName")
        }
        return targetFile
    }

    private fun checkBombRatio(entryName: String, compressed: Long, uncompressed: Long) {
        if (uncompressed >= BOMB_CHECK_MIN_UNCOMPRESSED && compressed > 0L) {
            val ratio = uncompressed.toDouble() / compressed.toDouble()
            if (ratio > BOMB_RATIO_LIMIT) {
                throw SecurityException(
                    "Suspicious compression ratio (%.0fx) on entry $entryName".format(ratio)
                )
            }
        }
    }

    private fun availableBytesAt(dir: File): Long {
        return try {
            val probe = if (dir.exists()) dir else dir.parentFile ?: dir
            val stat = StatFs(probe.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            0L
        }
    }

    private fun classifyPackage(entries: List<ZipEntryInfo>): ZipPackageType {
        val names = entries.map { it.name.lowercase(Locale.US) }
        return when {
            names.any { it.endsWith("payload.bin") } &&
                names.any { it.contains("payload_properties.txt") || it.contains("meta-inf/com/android/metadata") } ->
                ZipPackageType.AB_PAYLOAD_OTA
            names.any { it.endsWith("system.new.dat") || it.endsWith("system.new.dat.br") || it.endsWith("updater-script") } ->
                ZipPackageType.LEGACY_BLOCK_OTA
            names.count { it.endsWith(".img") } >= 2 &&
                names.any { it.contains("boot.img") || it.contains("super.img") || it.contains("flash_all") } ->
                ZipPackageType.FASTBOOT_IMAGES_ZIP
            else -> ZipPackageType.STANDARD_ARCHIVE
        }
    }

    private fun sortEntriesFoldersFirst(list: List<ZipEntryInfo>): List<ZipEntryInfo> {
        return list.sortedWith(
            compareByDescending<ZipEntryInfo> { it.isDirectory }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    suspend fun browseZip(
        resolver: ContentResolver,
        localFile: File?,
        uri: Uri?,
        displayName: String
    ): Result<ZipBrowseResult> = withContext(Dispatchers.IO) {
        try {
            if (localFile != null && localFile.isFile && localFile.canRead()) {
                ZipFile(localFile).use { zip ->
                    val raw = mutableListOf<ZipEntryInfo>()
                    var totalUncompressed = 0L
                    val enumEntries = zip.entries()
                    while (enumEntries.hasMoreElements()) {
                        val e = enumEntries.nextElement()
                        val size = e.size.coerceAtLeast(0L)
                        totalUncompressed += size
                        raw.add(
                            ZipEntryInfo(
                                name = e.name,
                                isDirectory = e.isDirectory,
                                compressedSizeBytes = e.compressedSize,
                                uncompressedSizeBytes = e.size,
                                crc32Hex = if (e.crc >= 0L) "%08X".format(e.crc) else null,
                                isTextPreviewable = !e.isDirectory && TextPreviewReader.isLikelyTextFile(e.name)
                            )
                        )
                    }
                    val sorted = sortEntriesFoldersFirst(raw)
                    return@withContext Result.success(
                        ZipBrowseResult(
                            displayName = displayName,
                            packageType = classifyPackage(sorted),
                            entries = sorted,
                            totalUncompressedBytes = totalUncompressed,
                            usedStreamingScan = false
                        )
                    )
                }
            }

            // SAF Uri fallback using ZipInputStream (never extracts payload to RAM)
            if (uri == null) {
                return@withContext Result.failure(IOException("No ZIP source provided."))
            }
            val raw = mutableListOf<ZipEntryInfo>()
            var totalUncompressed = 0L
            resolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(BufferedInputStream(stream, STREAM_BUFFER_SIZE)).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val size = entry.size
                        if (size > 0L) totalUncompressed += size
                        raw.add(
                            ZipEntryInfo(
                                name = entry.name,
                                isDirectory = entry.isDirectory,
                                compressedSizeBytes = entry.compressedSize,
                                uncompressedSizeBytes = size,
                                crc32Hex = if (entry.crc >= 0L) "%08X".format(entry.crc) else null,
                                isTextPreviewable = !entry.isDirectory && TextPreviewReader.isLikelyTextFile(entry.name)
                            )
                        )
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return@withContext Result.failure(IOException("Unable to open ZIP document."))

            val sorted = sortEntriesFoldersFirst(raw)
            Result.success(
                ZipBrowseResult(
                    displayName = displayName,
                    packageType = classifyPackage(sorted),
                    entries = sorted,
                    totalUncompressedBytes = totalUncompressed,
                    usedStreamingScan = true
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Streams a single entry directly from the archive into [TextPreviewReader] without extraction.
     */
    suspend fun readEntryTextPreview(
        resolver: ContentResolver,
        localFile: File?,
        uri: Uri?,
        entryName: String,
        maxBytes: Int = TextPreviewReader.CHUNK_SIZE_BYTES
    ): TextPreviewResult = withContext(Dispatchers.IO) {
        if (!isEntryNameSafe(entryName)) {
            return@withContext TextPreviewResult.Error(entryName, "Unsafe entry path blocked.")
        }
        try {
            if (localFile != null && localFile.isFile && localFile.canRead()) {
                ZipFile(localFile).use { zip ->
                    val entry = zip.getEntry(entryName)
                        ?: return@withContext TextPreviewResult.Error(entryName, "Entry not found.")
                    zip.getInputStream(entry).use { input ->
                        return@withContext TextPreviewReader.readStreamBounded(
                            input = input,
                            displayName = entryName,
                            totalBytes = entry.size,
                            maxBytes = maxBytes
                        )
                    }
                }
            }
            if (uri == null) {
                return@withContext TextPreviewResult.Error(entryName, "No archive source available.")
            }
            resolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(BufferedInputStream(stream, STREAM_BUFFER_SIZE)).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        if (entry.name == entryName) {
                            return@withContext TextPreviewReader.readStreamBounded(
                                input = zis,
                                displayName = entryName,
                                totalBytes = entry.size,
                                maxBytes = maxBytes
                            )
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            TextPreviewResult.Error(entryName, "Entry not found in archive stream.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            TextPreviewResult.Error(entryName, e.message ?: "Unable to preview entry.")
        }
    }

    /**
     * Selectively extracts [selectedEntries] to [destDir] using 64 KB streaming buffers,
     * StatFs free-space verification, canonical Zip-Slip guard, and cancel-safe partial cleanup.
     */
    suspend fun extractSelectedToDir(
        resolver: ContentResolver,
        localFile: File?,
        uri: Uri?,
        selectedEntries: Set<String>,
        destDir: File,
        token: CancellationToken,
        onProgress: (ZipExtractProgress) -> Unit = {}
    ): Result<ZipExtractReport> = withContext(Dispatchers.IO) {
        if (selectedEntries.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No entries selected."))
        }
        // Validate all requested names up front
        selectedEntries.forEach { name ->
            if (!isEntryNameSafe(name)) {
                return@withContext Result.failure(SecurityException("Blocked unsafe path: $name"))
            }
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            return@withContext Result.failure(IOException("Unable to create destination folder: ${destDir.absolutePath}"))
        }

        val availStart = availableBytesAt(destDir)
        if (availStart in 1 until FREE_SPACE_RESERVE_BYTES) {
            return@withContext Result.failure(
                IOException("Insufficient free storage (${formatByteSize(availStart)} free).")
            )
        }

        var currentOutFile: File? = null
        var extractedFiles = 0
        var totalWritten = 0L
        val jobId = "zip_extract_${System.nanoTime()}"
        val jobTitle = "Extracting ZIP (${selectedEntries.size} item(s))"
        val hooks = JobForegroundRegistry.current
        hooks.onJobStarted(
            jobId = jobId,
            title = jobTitle,
            detail = destDir.name,
            isUsbJob = false,
            onCancel = { token.cancel() }
        )

        try {
            val buf = ByteArray(STREAM_BUFFER_SIZE)

            if (localFile != null && localFile.isFile && localFile.canRead()) {
                ZipFile(localFile).use { zip ->
                    val targets = selectedEntries.mapNotNull { zip.getEntry(it) }
                    val plannedTotalBytes = targets.sumOf { it.size.coerceAtLeast(0L) }
                    if (plannedTotalBytes > MAX_CUMULATIVE_EXTRACT_BYTES) {
                        throw SecurityException("Extraction exceeds 16 GiB safety cap.")
                    }
                    if (plannedTotalBytes > 0L && availStart < plannedTotalBytes + FREE_SPACE_RESERVE_BYTES) {
                        throw IOException(
                            "Not enough free space: need ${formatByteSize(plannedTotalBytes + FREE_SPACE_RESERVE_BYTES)}, " +
                                "have ${formatByteSize(availStart)}."
                        )
                    }

                    val tracker = TransferProgressTracker(totalBytes = plannedTotalBytes, phase = "Extracting")
                    for (entry in targets) {
                        token.throwIfCancelled("Extraction cancelled")
                        checkBombRatio(entry.name, entry.compressedSize, entry.size)
                        val outFile = resolveSafeDestination(destDir, entry.name)
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                            continue
                        }
                        outFile.parentFile?.mkdirs()
                        currentOutFile = outFile
                        var entryWritten = 0L
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(outFile).use { output ->
                                while (true) {
                                    token.throwIfCancelled("Extraction cancelled at ${entry.name}")
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    if (n == 0) continue
                                    totalWritten += n
                                    entryWritten += n
                                    if (totalWritten > MAX_CUMULATIVE_EXTRACT_BYTES) {
                                        throw SecurityException("Extraction exceeded 16 GiB cumulative safety limit.")
                                    }
                                    if (entryWritten % (16L * 1024L * 1024L) < n) {
                                        if (availableBytesAt(destDir) < FREE_SPACE_RESERVE_BYTES) {
                                            throw IOException("Ran low on storage (< 32 MiB free) during extract.")
                                        }
                                    }
                                    output.write(buf, 0, n)
                                    val snap = tracker.update(totalWritten)
                                    val fileLabel = "File ${extractedFiles + 1}/${targets.size}"
                                    hooks.onJobProgress(
                                        jobId = jobId,
                                        title = jobTitle,
                                        detail = "$fileLabel • ${entry.name}",
                                        bytesDone = totalWritten,
                                        totalBytes = plannedTotalBytes,
                                        speedMBps = snap.speedMBps,
                                        etaSeconds = snap.etaSeconds
                                    )
                                    onProgress(
                                        ZipExtractProgress(
                                            currentEntry = entry.name,
                                            extractedFiles = extractedFiles,
                                            totalFiles = targets.size,
                                            bytesDone = totalWritten,
                                            totalBytes = plannedTotalBytes,
                                            summary = "$fileLabel • ${snap.formatSummary(includeChunk = false)}",
                                            fraction = snap.fraction
                                        )
                                    )
                                }
                                output.flush()
                            }
                        }
                        currentOutFile = null
                        extractedFiles++
                    }
                }
            } else {
                if (uri == null) return@withContext Result.failure(IOException("No ZIP source available."))
                val tracker = TransferProgressTracker(totalBytes = 0L, phase = "Extracting")
                resolver.openInputStream(uri)?.use { stream ->
                    ZipInputStream(BufferedInputStream(stream, STREAM_BUFFER_SIZE)).use { zis ->
                        var entry: ZipEntry? = zis.nextEntry
                        while (entry != null) {
                            token.throwIfCancelled("Extraction cancelled")
                            if (entry.name in selectedEntries) {
                                checkBombRatio(entry.name, entry.compressedSize, entry.size)
                                val outFile = resolveSafeDestination(destDir, entry.name)
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    currentOutFile = outFile
                                    var lastCheck = 0L
                                    FileOutputStream(outFile).use { output ->
                                        while (true) {
                                            token.throwIfCancelled("Extraction cancelled at ${entry.name}")
                                            val n = zis.read(buf)
                                            if (n < 0) break
                                            if (n == 0) continue
                                            totalWritten += n
                                            if (totalWritten > MAX_CUMULATIVE_EXTRACT_BYTES) {
                                                throw SecurityException("Extraction exceeded 16 GiB cumulative safety limit.")
                                            }
                                            if (totalWritten - lastCheck >= 16L * 1024L * 1024L) {
                                                lastCheck = totalWritten
                                                if (availableBytesAt(destDir) < FREE_SPACE_RESERVE_BYTES) {
                                                    throw IOException("Ran low on storage (< 32 MiB free) during extract.")
                                                }
                                            }
                                            output.write(buf, 0, n)
                                            val snap = tracker.update(bytesDone = totalWritten)
                                            val fileLabel = "File ${extractedFiles + 1}/${selectedEntries.size}"
                                            onProgress(
                                                ZipExtractProgress(
                                                    currentEntry = entry.name,
                                                    extractedFiles = extractedFiles,
                                                    totalFiles = selectedEntries.size,
                                                    bytesDone = totalWritten,
                                                    totalBytes = 0L,
                                                    summary = "$fileLabel • ${snap.formatSummary(includeChunk = false)}",
                                                    fraction = (extractedFiles.toFloat() / selectedEntries.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                )
                                            )
                                        }
                                        output.flush()
                                    }
                                    currentOutFile = null
                                    extractedFiles++
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: return@withContext Result.failure(IOException("Unable to open ZIP document."))
            }

            hooks.onJobFinished(
                jobId = jobId,
                title = jobTitle,
                success = true,
                message = "Extracted $extractedFiles file(s) (${formatByteSize(totalWritten)})."
            )
            Result.success(
                ZipExtractReport(
                    destinationPath = destDir.absolutePath,
                    filesExtracted = extractedFiles,
                    bytesExtracted = totalWritten
                )
            )
        } catch (ce: CancellationException) {
            currentOutFile?.let { runCatching { if (it.exists()) it.delete() } }
            hooks.onJobCancelled(jobId, jobTitle, "Extraction cancelled.")
            throw ce
        } catch (e: Exception) {
            currentOutFile?.let { runCatching { if (it.exists()) it.delete() } }
            hooks.onJobFinished(jobId, jobTitle, false, e.message ?: "Extraction failed.")
            Result.failure(e)
        }
    }

    /**
     * Bundles a list of files/in-memory diagnostic entries into a single `.zip` stream.
     */
    suspend fun writeBundleZip(
        outputStream: OutputStream,
        namedFiles: List<Pair<String, File>>,
        namedTexts: List<Pair<String, String>> = emptyList()
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            var count = 0
            val buf = ByteArray(STREAM_BUFFER_SIZE)
            ZipOutputStream(outputStream).use { zos ->
                namedFiles.forEach { (entryName, file) ->
                    if (!file.isFile || !file.canRead()) return@forEach
                    val safeName = entryName.replace("..", "_").trimStart('/', '\\')
                    zos.putNextEntry(ZipEntry(safeName))
                    FileInputStream(file).use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            zos.write(buf, 0, n)
                        }
                    }
                    zos.closeEntry()
                    count++
                }
                namedTexts.forEach { (entryName, content) ->
                    val safeName = entryName.replace("..", "_").trimStart('/', '\\')
                    zos.putNextEntry(ZipEntry(safeName))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                    count++
                }
                zos.finish()
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
