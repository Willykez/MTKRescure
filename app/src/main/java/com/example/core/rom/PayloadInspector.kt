package com.example.core.rom

import android.os.StatFs
import com.example.core.model.CancellationToken
import com.example.core.transfer.TransferProgressSnapshot
import com.example.core.transfer.TransferProgressTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class PayloadExtent(
    val startBlock: Long,
    val numBlocks: Long
)

data class PayloadInstallOp(
    val type: Int,
    val dataOffset: Long,
    val dataLength: Long,
    val dstExtents: List<PayloadExtent>
) {
    val typeLabel: String
        get() = when (type) {
            0 -> "REPLACE"
            1 -> "REPLACE_BZ"
            2 -> "MOVE"
            3 -> "BSDIFF"
            4 -> "SOURCE_COPY"
            5 -> "SOURCE_BSDIFF"
            6 -> "ZERO"
            7 -> "DISCARD"
            8 -> "REPLACE_XZ"
            else -> "TYPE_$type"
        }

    val isRawSupported: Boolean get() = type == 0 || type == 6 || type == 7
}

data class PayloadPartitionInfo(
    val name: String,
    val newSizeBytes: Long,
    val expectedSha256Hex: String?,
    val operations: List<PayloadInstallOp>
) {
    val rawCount: Int get() = operations.count { it.type == 0 }
    val zeroCount: Int get() = operations.count { it.type == 6 || it.type == 7 }
    val xzCount: Int get() = operations.count { it.type == 8 }
    val bzCount: Int get() = operations.count { it.type == 1 }
    val deltaCount: Int get() = operations.count { it.type in setOf(2, 3, 4, 5) }
    val otherTypes: List<Int> get() = operations.map { it.type }.filter { it > 8 }.distinct().sorted()
    val canExtractNatively: Boolean get() = operations.isNotEmpty() && operations.all { it.isRawSupported }

    val unsupportedReason: String?
        get() = if (canExtractNatively) null else {
            val bad = operations.map { it.typeLabel }.filter {
                it != "REPLACE" && it != "ZERO" && it != "DISCARD"
            }.distinct()
            "Compressed/Delta (${bad.joinToString(", ")}) — requires external extractor or ADB Sideload"
        }

    val opBreakdownLabel: String
        get() = buildList {
            if (rawCount > 0) add("RAW:$rawCount")
            if (zeroCount > 0) add("ZERO:$zeroCount")
            if (xzCount > 0) add("XZ:$xzCount")
            if (bzCount > 0) add("BZ:$bzCount")
            if (deltaCount > 0) add("DELTA:$deltaCount")
            if (otherTypes.isNotEmpty()) add("OTHER:${otherTypes.joinToString("/") { "T$it" }}")
        }.joinToString(" • ").ifEmpty { "NO OPS" }
}

data class PayloadInspection(
    val sourceFile: File,
    val sourceLabel: String,
    val isInsideZip: Boolean,
    val payloadBaseOffset: Long,
    val payloadSizeBytes: Long,
    val fileFormatVersion: Long,
    val manifestSize: Long,
    val metadataSignatureSize: Long,
    val dataOffset: Long,
    val blockSize: Int,
    val minorVersion: Int,
    val partitions: List<PayloadPartitionInfo>
) {
    val isIncrementalDelta: Boolean get() = minorVersion > 0
}

data class PayloadExtractReport(
    val outputFile: File,
    val bytesWritten: Long,
    val sha256Hex: String,
    val hashMatched: Boolean?
)

/**
 * Pure-Kotlin streaming `CrAU` payload.bin inspector and raw-op partition extractor.
 * Reads `STORED` payload.bin entries directly from OTA ZIP files via local file header offset
 * without extracting gigabytes.
 */
object PayloadInspector {
    private val MAGIC = byteArrayOf('C'.code.toByte(), 'r'.code.toByte(), 'A'.code.toByte(), 'U'.code.toByte())
    private const val ZIP_LOCAL_HEADER_SIG = 0x04034B50
    private const val MAX_MANIFEST_BYTES = 64L * 1024L * 1024L // 64 MiB safety cap
    private const val STREAM_BUF = 65536
    private const val FREE_SPACE_RESERVE = 32L * 1024L * 1024L

    suspend fun inspect(file: File): Result<PayloadInspection> = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.canRead()) {
            return@withContext Result.failure(IOException("Cannot read file: ${file.name}"))
        }
        try {
            val isZip = file.name.endsWith(".zip", ignoreCase = true)
            val (baseOffset, payloadSize, label) = if (isZip) {
                locateStoredPayloadInZip(file)
            } else {
                Triple(0L, file.length(), file.name)
            }

            RandomAccessFile(file, "r").use { raf ->
                if (payloadSize < 24L) throw IOException("payload.bin is too small ($payloadSize bytes).")
                raf.seek(baseOffset)
                val hdr = ByteArray(24)
                raf.readFully(hdr)
                if (!hdr.copyOfRange(0, 4).contentEquals(MAGIC)) {
                    throw IOException("Invalid payload magic (expected CrAU).")
                }
                val bb = ByteBuffer.wrap(hdr, 4, 20).order(ByteOrder.BIG_ENDIAN)
                val version = bb.long
                val manifestSize = bb.long
                val metaSigSize = if (version >= 2L) bb.int.toLong() and 0xFFFFFFFFL else 0L
                val headerSize = if (version >= 2L) 24L else 20L
                if (version != 2L) {
                    throw IOException("Unsupported CrAU payload format version: v$version (expected v2).")
                }
                if (manifestSize <= 0L || manifestSize > MAX_MANIFEST_BYTES) {
                    throw IOException("Invalid or oversized payload manifest: $manifestSize bytes.")
                }
                val dataOffset = headerSize + manifestSize + metaSigSize
                if (dataOffset > payloadSize) {
                    throw IOException("Payload header/manifest exceeds container size.")
                }

                val manifestBytes = ByteArray(manifestSize.toInt())
                raf.seek(baseOffset + headerSize)
                raf.readFully(manifestBytes)
                val parsed = parseDeltaArchiveManifest(manifestBytes)

                Result.success(
                    PayloadInspection(
                        sourceFile = file,
                        sourceLabel = label,
                        isInsideZip = isZip,
                        payloadBaseOffset = baseOffset,
                        payloadSizeBytes = payloadSize,
                        fileFormatVersion = version,
                        manifestSize = manifestSize,
                        metadataSignatureSize = metaSigSize,
                        dataOffset = dataOffset,
                        blockSize = parsed.blockSize,
                        minorVersion = parsed.minorVersion,
                        partitions = parsed.partitions
                    )
                )
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Finds `payload.bin` inside an OTA `.zip` and verifies `ZipEntry.STORED` so we can read
     * directly from its data offset via FileChannel without extracting gigabytes.
     */
    private fun locateStoredPayloadInZip(zipFile: File): Triple<Long, Long, String> {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry("payload.bin")
                ?: throw IOException("No payload.bin entry found in ${zipFile.name}.")
            if (entry.method != ZipEntry.STORED) {
                throw IOException("payload.bin inside ${zipFile.name} is compressed (method=${entry.method}). Extract it first.")
            }
            val dataOffset = findZipEntryDataOffset(zipFile, entry)
            return Triple(dataOffset, entry.size, "${zipFile.name} -> payload.bin")
        }
    }

    private fun findZipEntryDataOffset(zipFile: File, entry: ZipEntry): Long {
        RandomAccessFile(zipFile, "r").use { raf ->
            // Scan from start if small, otherwise search for matching local header name "payload.bin"
            val targetName = entry.name.toByteArray(Charsets.UTF_8)
            var pos = 0L
            val len = raf.length()
            val fixed = ByteArray(30)
            while (pos + 30L <= len) {
                raf.seek(pos)
                raf.readFully(fixed)
                val bb = ByteBuffer.wrap(fixed).order(ByteOrder.LITTLE_ENDIAN)
                val sig = bb.int
                if (sig != ZIP_LOCAL_HEADER_SIG) break
                val nameLen = bb.getShort(26).toInt() and 0xFFFF
                val extraLen = bb.getShort(28).toInt() and 0xFFFF
                val compSize = bb.getInt(18).toLong() and 0xFFFFFFFFL
                val nameBytes = ByteArray(nameLen)
                raf.readFully(nameBytes)
                val dataStart = pos + 30L + nameLen.toLong() + extraLen.toLong()
                if (nameBytes.contentEquals(targetName)) return dataStart
                val skipSize = if (compSize > 0L) compSize else {
                    val e = ZipFile(zipFile).use { z -> z.getEntry(String(nameBytes, Charsets.UTF_8)) }
                    e?.compressedSize?.coerceAtLeast(0L) ?: 0L
                }
                pos = dataStart + skipSize
            }
            throw IOException("Could not locate STORED local file header for payload.bin.")
        }
    }

    /**
     * Extracts a single partition strictly if it is a full-OTA partition using only
     * REPLACE (0), ZERO (6), or DISCARD (7) operations.
     */
    suspend fun extractRawPartition(
        inspection: PayloadInspection,
        partition: PayloadPartitionInfo,
        outputFile: File,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit = {}
    ): Result<PayloadExtractReport> = withContext(Dispatchers.IO) {
        if (inspection.isIncrementalDelta) {
            return@withContext Result.failure(IOException("Incremental/Delta OTA (minor_version=${inspection.minorVersion}) cannot be extracted standalone."))
        }
        if (!partition.canExtractNatively) {
            return@withContext Result.failure(IOException(partition.unsupportedReason ?: "Partition uses unsupported ops."))
        }
        val parent = outputFile.parentFile ?: return@withContext Result.failure(IOException("Invalid output path."))
        parent.mkdirs()

        val expectedSize = partition.newSizeBytes.coerceAtLeast(0L)
        val freeBytes = runCatching { StatFs(parent.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (expectedSize > 0L && freeBytes < expectedSize + FREE_SPACE_RESERVE) {
            return@withContext Result.failure(IOException("Insufficient free space to extract ${partition.name}.img."))
        }

        val tracker = TransferProgressTracker(totalBytes = expectedSize, phase = "Extracting ${partition.name}")
        val buf = ByteArray(STREAM_BUF)
        val zeroBuf = ByteArray(STREAM_BUF)
        var writtenTotal = 0L
        val blockSize = inspection.blockSize.toLong().coerceAtLeast(4096L)

        try {
            RandomAccessFile(inspection.sourceFile, "r").use { src ->
                RandomAccessFile(outputFile, "rw").use { dst ->
                    dst.setLength(0L)
                    if (expectedSize > 0L) dst.setLength(expectedSize)
                    for (op in partition.operations) {
                        token.throwIfCancelled("Cancelled extracting ${partition.name}")
                        val primaryExtent = op.dstExtents.firstOrNull() ?: continue
                        val outStart = primaryExtent.startBlock * blockSize
                        val totalDstBytes = op.dstExtents.sumOf { it.numBlocks * blockSize }
                        when (op.type) {
                            0 -> { // REPLACE
                                src.seek(inspection.payloadBaseOffset + inspection.dataOffset + op.dataOffset)
                                dst.seek(outStart)
                                var remaining = op.dataLength
                                while (remaining > 0L) {
                                    token.throwIfCancelled("Cancelled extracting ${partition.name}")
                                    val want = minOf(remaining, buf.size.toLong()).toInt()
                                    val read = src.read(buf, 0, want)
                                    if (read <= 0) throw IOException("Unexpected EOF inside payload.bin.")
                                    dst.write(buf, 0, read)
                                    remaining -= read
                                    writtenTotal += read
                                    onProgress(tracker.update(writtenTotal))
                                }
                            }
                            6, 7 -> { // ZERO / DISCARD
                                dst.seek(outStart)
                                var remaining = totalDstBytes
                                while (remaining > 0L) {
                                    token.throwIfCancelled("Cancelled extracting ${partition.name}")
                                    val want = minOf(remaining, zeroBuf.size.toLong()).toInt()
                                    dst.write(zeroBuf, 0, want)
                                    remaining -= want
                                    writtenTotal += want
                                    onProgress(tracker.update(writtenTotal))
                                }
                            }
                        }
                    }
                    if (expectedSize > 0L && dst.length() > expectedSize) {
                        dst.setLength(expectedSize)
                    }
                }
            }
            val shaHex = computeSha256(outputFile, token)
            val matched = partition.expectedSha256Hex?.let { it.equals(shaHex, ignoreCase = true) }
            Result.success(
                PayloadExtractReport(
                    outputFile = outputFile,
                    bytesWritten = outputFile.length(),
                    sha256Hex = shaHex,
                    hashMatched = matched
                )
            )
        } catch (t: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            Result.failure(t)
        }
    }

    private fun computeSha256(file: File, token: CancellationToken): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(STREAM_BUF)
        FileInputStream(file).use { fis ->
            while (true) {
                token.throwIfCancelled("SHA-256 cancelled")
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // Minimal spec-compliant Protobuf wire-format decoder for DeltaArchiveManifest
    private data class ParsedManifest(
        val blockSize: Int,
        val minorVersion: Int,
        val partitions: List<PayloadPartitionInfo>
    )

    private fun parseDeltaArchiveManifest(bytes: ByteArray): ParsedManifest {
        val reader = ProtoReader(bytes)
        var blockSize = 4096
        var minorVersion = 0
        val partitions = mutableListOf<PayloadPartitionInfo>()
        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                3 -> blockSize = reader.readVarint().toInt()
                12 -> minorVersion = reader.readVarint().toInt()
                13 -> {
                    val sub = reader.readBytes()
                    partitions.add(parsePartitionUpdate(sub))
                }
                else -> reader.skipField(wire)
            }
        }
        return ParsedManifest(blockSize, minorVersion, partitions)
    }

    private fun parsePartitionUpdate(bytes: ByteArray): PayloadPartitionInfo {
        val reader = ProtoReader(bytes)
        var name = "unknown"
        var newSize = 0L
        var hashHex: String? = null
        val ops = mutableListOf<PayloadInstallOp>()
        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> name = String(reader.readBytes(), Charsets.UTF_8)
                7 -> {
                    val info = parsePartitionInfo(reader.readBytes())
                    newSize = info.first
                    hashHex = info.second
                }
                8 -> ops.add(parseInstallOp(reader.readBytes()))
                else -> reader.skipField(wire)
            }
        }
        return PayloadPartitionInfo(name, newSize, hashHex, ops)
    }

    private fun parsePartitionInfo(bytes: ByteArray): Pair<Long, String?> {
        val reader = ProtoReader(bytes)
        var size = 0L
        var hashHex: String? = null
        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> size = reader.readVarint()
                2 -> hashHex = reader.readBytes().joinToString("") { "%02x".format(it) }
                else -> reader.skipField(wire)
            }
        }
        return size to hashHex
    }

    private fun parseInstallOp(bytes: ByteArray): PayloadInstallOp {
        val reader = ProtoReader(bytes)
        var type = 0
        var dataOffset = 0L
        var dataLength = 0L
        val extents = mutableListOf<PayloadExtent>()
        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> type = reader.readVarint().toInt()
                2 -> dataOffset = reader.readVarint()
                3 -> dataLength = reader.readVarint()
                6 -> extents.add(parseExtent(reader.readBytes()))
                else -> reader.skipField(wire)
            }
        }
        return PayloadInstallOp(type, dataOffset, dataLength, extents)
    }

    private fun parseExtent(bytes: ByteArray): PayloadExtent {
        val reader = ProtoReader(bytes)
        var startBlock = 0L
        var numBlocks = 0L
        while (reader.hasRemaining()) {
            val tag = reader.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> startBlock = reader.readVarint()
                2 -> numBlocks = reader.readVarint()
                else -> reader.skipField(wire)
            }
        }
        return PayloadExtent(startBlock, numBlocks)
    }

    private class ProtoReader(private val buf: ByteArray) {
        private var pos = 0
        fun hasRemaining(): Boolean = pos < buf.size

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < buf.size && shift < 64) {
                val b = buf[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            throw IOException("Truncated or invalid protobuf varint.")
        }

        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            if (len < 0 || pos + len > buf.size) throw IOException("Truncated protobuf length-delimited field.")
            val slice = buf.copyOfRange(pos, pos + len)
            pos += len
            return slice
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> pos = (pos + 8).coerceAtMost(buf.size)
                2 -> {
                    val len = readVarint().toInt().coerceAtLeast(0)
                    pos = (pos + len).coerceAtMost(buf.size)
                }
                5 -> pos = (pos + 4).coerceAtMost(buf.size)
                else -> throw IOException("Unsupported protobuf wire type: $wireType")
            }
        }
    }
}
