package com.example.core.fastboot

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class ImageFormat(val label: String) {
    SPARSE("SPARSE (0xED26FF3A)"),
    RAW("RAW BINARY"),
    INVALID_SPARSE("INVALID SPARSE")
}

data class SparseImageInfo(
    val uri: Uri,
    val fileName: String,
    val fileSize: Long,
    val format: ImageFormat,
    val majorVersion: Int = 0,
    val minorVersion: Int = 0,
    val fileHeaderSize: Int = 0,
    val chunkHeaderSize: Int = 0,
    val blockSize: Long = 0L,
    val totalBlocks: Long = 0L,
    val totalChunks: Long = 0L,
    val imageChecksum: Long = 0L,
    val expandedSize: Long = fileSize,
    val rawChunks: Int = 0,
    val fillChunks: Int = 0,
    val dontCareChunks: Int = 0,
    val crc32Chunks: Int = 0,
    val validationPassed: Boolean = true,
    val validationNote: String = ""
)

object SparseImageParser {
    const val SPARSE_HEADER_MAGIC = 0xED26FF3A.toInt()
    const val EXPECTED_MAJOR_VERSION = 1
    const val EXPECTED_MINOR_VERSION = 0
    const val FILE_HEADER_SIZE = 28
    const val CHUNK_HEADER_SIZE = 12
    private const val MAX_INSPECT_CHUNKS = 200_000L

    const val CHUNK_TYPE_RAW = 0xCAC1
    const val CHUNK_TYPE_FILL = 0xCAC2
    const val CHUNK_TYPE_DONT_CARE = 0xCAC3
    const val CHUNK_TYPE_CRC32 = 0xCAC4

    /**
     * Streams sparse header and validates chunk headers without buffering multi-GB images into RAM.
     * Enforces little-endian magic 0xED26FF3A, majorVersion == 1, fileHdrSz == 28, chunkHdrSz == 12,
     * and performs overflow-safe Long arithmetic on all block/chunk bounds.
     */
    fun inspect(
        resolver: ContentResolver,
        uri: Uri,
        fileName: String,
        fileSize: Long
    ): Result<SparseImageInfo> = try {
        val info = resolver.openInputStream(uri)?.use { stream ->
            val hdr = readExactOrLess(stream, FILE_HEADER_SIZE)
            if (hdr.size < 4) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.RAW,
                    expandedSize = fileSize,
                    validationNote = "Small raw image (${hdr.size}B)"
                )
            }
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.getInt(0)
            if (magic != SPARSE_HEADER_MAGIC) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.RAW,
                    expandedSize = fileSize,
                    validationNote = "No sparse magic — treated as raw partition image"
                )
            }

            if (hdr.size < FILE_HEADER_SIZE) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.INVALID_SPARSE,
                    validationPassed = false,
                    validationNote = "Truncated sparse header (${hdr.size}/$FILE_HEADER_SIZE bytes)"
                )
            }

            val major = bb.getShort(4).toInt() and 0xFFFF
            val minor = bb.getShort(6).toInt() and 0xFFFF
            val fileHdrSz = bb.getShort(8).toInt() and 0xFFFF
            val chunkHdrSz = bb.getShort(10).toInt() and 0xFFFF
            val blkSz = bb.getInt(12).toLong() and 0xFFFFFFFFL
            val totalBlks = bb.getInt(16).toLong() and 0xFFFFFFFFL
            val totalChunks = bb.getInt(20).toLong() and 0xFFFFFFFFL
            val checksum = bb.getInt(24).toLong() and 0xFFFFFFFFL

            if (
                major != EXPECTED_MAJOR_VERSION ||
                minor != EXPECTED_MINOR_VERSION ||
                fileHdrSz != FILE_HEADER_SIZE ||
                chunkHdrSz != CHUNK_HEADER_SIZE ||
                blkSz == 0L
            ) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.INVALID_SPARSE,
                    majorVersion = major,
                    minorVersion = minor,
                    fileHeaderSize = fileHdrSz,
                    chunkHeaderSize = chunkHdrSz,
                    blockSize = blkSz,
                    totalBlocks = totalBlks,
                    totalChunks = totalChunks,
                    imageChecksum = checksum,
                    validationPassed = false,
                    validationNote = "Invalid sparse header params (v$major.$minor, fileHdrSz=$fileHdrSz, chunkHdrSz=$chunkHdrSz, blkSz=$blkSz; expected v1.0, 28, 12, >0)"
                )
            }

            if (totalChunks > MAX_INSPECT_CHUNKS) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.INVALID_SPARSE,
                    majorVersion = major,
                    minorVersion = minor,
                    fileHeaderSize = fileHdrSz,
                    chunkHeaderSize = chunkHdrSz,
                    blockSize = blkSz,
                    totalBlocks = totalBlks,
                    totalChunks = totalChunks,
                    imageChecksum = checksum,
                    validationPassed = false,
                    validationNote = "total_chunks ($totalChunks) exceeds safe header validation limit ($MAX_INSPECT_CHUNKS)."
                )
            }

            val expanded = safeMultiply(totalBlks, blkSz)
            if (expanded == null) {
                return@use SparseImageInfo(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    format = ImageFormat.INVALID_SPARSE,
                    majorVersion = major,
                    minorVersion = minor,
                    fileHeaderSize = fileHdrSz,
                    chunkHeaderSize = chunkHdrSz,
                    blockSize = blkSz,
                    totalBlocks = totalBlks,
                    totalChunks = totalChunks,
                    imageChecksum = checksum,
                    expandedSize = -1L,
                    validationPassed = false,
                    validationNote = "Sparse expanded size overflow (totalBlks=$totalBlks * blkSz=$blkSz)."
                )
            }

            var rawChunks = 0
            var fillChunks = 0
            var dontCareChunks = 0
            var crcChunks = 0
            var totalChunkBlocks = 0L
            var currentOffset = FILE_HEADER_SIZE.toLong()
            var validationError: String? = null
            val chunkHdrSzL = CHUNK_HEADER_SIZE.toLong()
            val chunkBuf = ByteArray(CHUNK_HEADER_SIZE)

            for (i in 0L until totalChunks) {
                if (fileSize > 0L && (fileSize - currentOffset) < chunkHdrSzL) {
                    validationError = "Chunk $i header exceeds file size (offset=$currentOffset, fileSize=$fileSize)"
                    break
                }
                val read = readInto(stream, chunkBuf, CHUNK_HEADER_SIZE)
                if (read < CHUNK_HEADER_SIZE) {
                    validationError = "Truncated chunk header at chunk $i/$totalChunks"
                    break
                }
                val cb = ByteBuffer.wrap(chunkBuf).order(ByteOrder.LITTLE_ENDIAN)
                val chunkType = cb.getShort(0).toInt() and 0xFFFF
                val chunkSzBlks = cb.getInt(4).toLong() and 0xFFFFFFFFL
                val totalSzBytes = cb.getInt(8).toLong() and 0xFFFFFFFFL

                if (totalSzBytes < chunkHdrSzL) {
                    validationError = "Chunk $i has invalid total_sz=$totalSzBytes (< chunk_hdr_sz=$CHUNK_HEADER_SIZE)"
                    break
                }
                val payloadBytes = totalSzBytes - chunkHdrSzL
                if (fileSize > 0L && (fileSize - currentOffset) < totalSzBytes) {
                    validationError = "Chunk $i bounds overflow file size (offset=$currentOffset + total_sz=$totalSzBytes > $fileSize)"
                    break
                }

                when (chunkType) {
                    CHUNK_TYPE_RAW -> {
                        rawChunks++
                        val expected = safeMultiply(chunkSzBlks, blkSz)
                        if (expected == null || payloadBytes != expected) {
                            validationError = "RAW chunk $i payload mismatch (got=$payloadBytes, expected=${expected ?: "OVERFLOW"})"
                            break
                        }
                    }
                    CHUNK_TYPE_FILL -> {
                        fillChunks++
                        if (payloadBytes != 4L) {
                            validationError = "FILL chunk $i payload must be 4 bytes (got $payloadBytes)"
                            break
                        }
                    }
                    CHUNK_TYPE_DONT_CARE -> {
                        dontCareChunks++
                        if (payloadBytes != 0L) {
                            validationError = "DONT_CARE chunk $i payload must be 0 bytes (got $payloadBytes)"
                            break
                        }
                    }
                    CHUNK_TYPE_CRC32 -> {
                        crcChunks++
                        if (payloadBytes != 4L) {
                            validationError = "CRC32 chunk $i payload must be 4 bytes (got $payloadBytes)"
                            break
                        }
                    }
                    else -> {
                        validationError = "Unknown chunk type 0x%04X at chunk $i".format(chunkType)
                        break
                    }
                }

                val nextBlocks = safeAdd(totalChunkBlocks, chunkSzBlks)
                if (nextBlocks == null || nextBlocks > totalBlks) {
                    validationError = "Chunk $i block count overflows header total_blks ($totalBlks)"
                    break
                }
                totalChunkBlocks = nextBlocks

                if (payloadBytes > 0L) {
                    val skipped = skipExact(stream, payloadBytes)
                    if (skipped < payloadBytes) {
                        validationError = "Unexpected EOF inside chunk $i payload ($skipped/$payloadBytes B)"
                        break
                    }
                }
                currentOffset += totalSzBytes
            }

            if (validationError == null && totalChunkBlocks != totalBlks) {
                validationError = "Chunk block sum ($totalChunkBlocks) != header total_blks ($totalBlks)"
            }

            SparseImageInfo(
                uri = uri,
                fileName = fileName,
                fileSize = fileSize,
                format = if (validationError == null) ImageFormat.SPARSE else ImageFormat.INVALID_SPARSE,
                majorVersion = major,
                minorVersion = minor,
                fileHeaderSize = fileHdrSz,
                chunkHeaderSize = chunkHdrSz,
                blockSize = blkSz,
                totalBlocks = totalBlks,
                totalChunks = totalChunks,
                imageChecksum = checksum,
                expandedSize = expanded,
                rawChunks = rawChunks,
                fillChunks = fillChunks,
                dontCareChunks = dontCareChunks,
                crc32Chunks = crcChunks,
                validationPassed = validationError == null,
                validationNote = validationError ?: "All $totalChunks sparse chunk headers validated (bounds checked in 64-bit Long)."
            )
        } ?: throw IOException("Unable to open image URI.")
        Result.success(info)
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(e)
    }

    private fun safeMultiply(a: Long, b: Long): Long? {
        if (a < 0L || b < 0L) return null
        if (a == 0L || b == 0L) return 0L
        return if (a > Long.MAX_VALUE / b) null else a * b
    }

    private fun safeAdd(a: Long, b: Long): Long? {
        if (a < 0L || b < 0L) return null
        return if (a > Long.MAX_VALUE - b) null else a + b
    }

    private fun readExactOrLess(stream: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        val n = readInto(stream, buf, count)
        return if (n < count) buf.copyOf(n) else buf
    }

    private fun readInto(stream: InputStream, buf: ByteArray, count: Int): Int {
        var got = 0
        while (got < count) {
            val n = stream.read(buf, got, count - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    private fun skipExact(stream: InputStream, bytes: Long): Long {
        var skippedTotal = 0L
        val scratch = ByteArray(8192)
        while (skippedTotal < bytes) {
            val remaining = bytes - skippedTotal
            val s = stream.skip(remaining)
            if (s > 0) {
                skippedTotal += s
            } else {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n < 0) break
                skippedTotal += n
            }
        }
        return skippedTotal
    }
}
