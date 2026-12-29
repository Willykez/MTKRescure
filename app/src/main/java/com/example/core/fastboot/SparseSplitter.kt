package com.example.core.fastboot

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.core.model.CancellationToken
import com.example.core.storage.TempCacheManager
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class SparseSubImage(
    val file: File,
    val chunkIndex: Int, // 1-based
    val estimatedTotalChunks: Int,
    val byteSize: Long,
    val writtenOutputBlocks: Long
)

/**
 * Pure Kotlin streaming Android Sparse Image splitter (v1.0).
 *
 * Splits oversized RAW images AND oversized SPARSE images (including slicing oversized RAW chunks
 * cleanly on `blk_sz` boundaries) into valid sequential sparse sub-images strictly smaller than
 * `(maxDownloadSize - safetyMargin)`.
 *
 * Every subsequent sub-image begins with a leading DONT_CARE (0xCAC3) chunk covering the
 * already-written block offset so `flash:<partition>` writes each slice at the exact offset.
 *
 * Uses 64-bit Long arithmetic throughout — zero 32-bit overflow on 2 GB–4 GB+ images and never
 * loads a full image into RAM.
 */
object SparseSplitter {
    const val DEFAULT_BLOCK_SIZE = 4096L
    private const val STREAM_BUFFER_BYTES = 65536

    fun computeSafetyMargin(maxDownloadSize: Long): Long {
        return when {
            maxDownloadSize >= 8L * 1024L * 1024L -> 1024L * 1024L // 1 MiB margin
            maxDownloadSize >= 512L * 1024L -> 64L * 1024L // 64 KiB margin
            else -> 4096L // 4 KiB minimum margin
        }
    }

    fun computeEffectiveBudget(maxDownloadSize: Long): Long {
        if (maxDownloadSize <= 0L) return 128L * 1024L * 1024L // conservative fallback if device omitted var
        val margin = computeSafetyMargin(maxDownloadSize)
        return (maxDownloadSize - margin).coerceAtLeast(SparseImageParser.FILE_HEADER_SIZE + SparseImageParser.CHUNK_HEADER_SIZE + DEFAULT_BLOCK_SIZE)
    }

    fun estimateChunkCount(
        fileSize: Long,
        maxDownloadSize: Long
    ): Int {
        if (fileSize <= 0L) return 1
        val budget = computeEffectiveBudget(maxDownloadSize)
        if (fileSize <= budget) return 1
        val usablePayloadPerChunk = (budget - 128L).coerceAtLeast(DEFAULT_BLOCK_SIZE)
        return ((fileSize + usablePayloadPerChunk - 1L) / usablePayloadPerChunk)
            .coerceIn(1L, 10_000L)
            .toInt()
    }

    fun needsSplitting(fileSize: Long, maxDownloadSize: Long): Boolean {
        if (maxDownloadSize <= 0L) return false
        return fileSize > computeEffectiveBudget(maxDownloadSize)
    }

    /**
     * Streams [sourceUri] and emits sequential valid Android Sparse sub-images into [onSubImage].
     * Each emitted temp file is deleted immediately after [onSubImage] returns (even on cancel/error).
     */
    suspend fun streamSplitAndConsume(
        context: Context,
        resolver: ContentResolver,
        sourceUri: Uri,
        sourceSize: Long,
        maxDownloadSize: Long,
        token: CancellationToken,
        onSubImage: suspend (SparseSubImage) -> Unit
    ) {
        val budgetBytes = computeEffectiveBudget(maxDownloadSize)
        val estimatedChunks = estimateChunkCount(sourceSize, maxDownloadSize)

        val rawStream = resolver.openInputStream(sourceUri)
            ?: throw IOException("Unable to open image URI for sparse splitting.")

        BufferedInputStream(rawStream, STREAM_BUFFER_BYTES).use { input ->
            input.mark(SparseImageParser.FILE_HEADER_SIZE + 4)
            val probe = ByteArray(SparseImageParser.FILE_HEADER_SIZE)
            val probeLen = readInto(input, probe, SparseImageParser.FILE_HEADER_SIZE)
            val isSparse = probeLen == SparseImageParser.FILE_HEADER_SIZE &&
                ByteBuffer.wrap(probe, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int == SparseImageParser.SPARSE_HEADER_MAGIC

            if (isSparse) {
                splitSparseStream(
                    context = context,
                    input = input,
                    headerBytes = probe,
                    budgetBytes = budgetBytes,
                    estimatedChunks = estimatedChunks,
                    token = token,
                    onSubImage = onSubImage
                )
            } else {
                input.reset()
                splitRawStream(
                    context = context,
                    input = input,
                    totalRawBytes = sourceSize,
                    blockSize = DEFAULT_BLOCK_SIZE,
                    budgetBytes = budgetBytes,
                    estimatedChunks = estimatedChunks,
                    token = token,
                    onSubImage = onSubImage
                )
            }
        }
    }

    private suspend fun splitRawStream(
        context: Context,
        input: InputStream,
        totalRawBytes: Long,
        blockSize: Long,
        budgetBytes: Long,
        estimatedChunks: Int,
        token: CancellationToken,
        onSubImage: suspend (SparseSubImage) -> Unit
    ) {
        // Reserve room for 28B file header + optional 12B leading DONT_CARE + 12B RAW chunk header
        val maxPayloadPerChunk = ((budgetBytes - SparseImageParser.FILE_HEADER_SIZE - 2L * SparseImageParser.CHUNK_HEADER_SIZE) / blockSize) * blockSize
        if (maxPayloadPerChunk < blockSize) {
            throw IOException("max-download-size budget ($budgetBytes B) is too small for block size $blockSize B.")
        }
        val maxBlocksPerChunk = maxPayloadPerChunk / blockSize
        val totalOutputBlocks = if (totalRawBytes > 0L) (totalRawBytes + blockSize - 1L) / blockSize else 0L

        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var currentBlockOffset = 0L
        var chunkIndex = 0
        var eof = false

        while (!eof) {
            token.throwIfCancelled("Sparse split cancelled before chunk #${chunkIndex + 1}")
            if (!TempCacheManager.hasSpaceFor(context, budgetBytes)) {
                throw IOException("Insufficient cache space in mtkrescue_tmp for next sparse chunk.")
            }

            val writer = SubImageWriter(
                context = context,
                blockSize = blockSize,
                leadingSkipBlocks = currentBlockOffset,
                budgetBytes = budgetBytes
            )
            var chunkDataBlocks = 0L
            var finalizedFile: File? = null
            try {
                // Write data up to maxBlocksPerChunk
                val chunkBytesTarget = maxBlocksPerChunk * blockSize
                var chunkPayloadWritten = 0L
                val rawHeaderPos = writer.beginRawChunkPlaceholder()
                var bytesInPartialBlock = 0L

                while (chunkPayloadWritten < chunkBytesTarget) {
                    token.throwIfCancelled("Sparse split cancelled while staging chunk #${chunkIndex + 1}")
                    val toRead = minOf(buffer.size.toLong(), chunkBytesTarget - chunkPayloadWritten).toInt()
                    val n = input.read(buffer, 0, toRead)
                    if (n < 0) {
                        eof = true
                        break
                    }
                    if (n == 0) continue
                    writer.writeRawBytes(buffer, 0, n)
                    chunkPayloadWritten += n
                    bytesInPartialBlock = (bytesInPartialBlock + n) % blockSize
                }

                if (chunkPayloadWritten == 0L) {
                    writer.abortAndDelete()
                    break
                }

                // Zero-pad final partial block on raw EOF to maintain strict blk_sz alignment
                if (eof && bytesInPartialBlock > 0L) {
                    val pad = (blockSize - bytesInPartialBlock).toInt()
                    writer.writeRawBytes(ByteArray(pad), 0, pad)
                    chunkPayloadWritten += pad
                }

                chunkDataBlocks = chunkPayloadWritten / blockSize
                writer.finalizeRawChunk(rawHeaderPos, chunkDataBlocks, chunkPayloadWritten)

                val totalBlksInHeader = maxOf(totalOutputBlocks, currentBlockOffset + chunkDataBlocks)
                finalizedFile = writer.finishAndClose(totalBlksInHeader)
                currentBlockOffset += chunkDataBlocks
                chunkIndex++

                onSubImage(
                    SparseSubImage(
                        file = finalizedFile,
                        chunkIndex = chunkIndex,
                        estimatedTotalChunks = maxOf(estimatedChunks, chunkIndex),
                        byteSize = finalizedFile.length(),
                        writtenOutputBlocks = chunkDataBlocks
                    )
                )
            } finally {
                withContext(NonCancellable) {
                    if (finalizedFile != null) {
                        TempCacheManager.safeDelete(finalizedFile)
                    } else {
                        writer.abortAndDelete()
                    }
                }
            }
        }
    }

    private suspend fun splitSparseStream(
        context: Context,
        input: InputStream,
        headerBytes: ByteArray,
        budgetBytes: Long,
        estimatedChunks: Int,
        token: CancellationToken,
        onSubImage: suspend (SparseSubImage) -> Unit
    ) {
        val bb = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val major = bb.getShort(4).toInt() and 0xFFFF
        val minor = bb.getShort(6).toInt() and 0xFFFF
        val fileHdrSz = bb.getShort(8).toInt() and 0xFFFF
        val chunkHdrSz = bb.getShort(10).toInt() and 0xFFFF
        val blkSz = bb.getInt(12).toLong() and 0xFFFFFFFFL
        val totalBlks = bb.getInt(16).toLong() and 0xFFFFFFFFL
        val totalChunks = bb.getInt(20).toLong() and 0xFFFFFFFFL

        if (major != 1 || minor != 0 || fileHdrSz != SparseImageParser.FILE_HEADER_SIZE ||
            chunkHdrSz != SparseImageParser.CHUNK_HEADER_SIZE || blkSz == 0L
        ) {
            throw IOException("Unsupported sparse header (v$major.$minor, fileHdrSz=$fileHdrSz, chunkHdrSz=$chunkHdrSz, blkSz=$blkSz).")
        }

        val chunkHdrBuf = ByteArray(SparseImageParser.CHUNK_HEADER_SIZE)
        val copyBuf = ByteArray(STREAM_BUFFER_BYTES)
        var currentBlockOffset = 0L
        var emittedCount = 0

        var activeWriter: SubImageWriter? = null

        suspend fun flushActiveWriter() {
            val w = activeWriter ?: return
            activeWriter = null
            if (!w.hasPayloadChunks()) {
                w.abortAndDelete()
                return
            }
            var finishedFile: File? = null
            try {
                finishedFile = w.finishAndClose(maxOf(totalBlks, w.totalBlocksCovered()))
                emittedCount++
                onSubImage(
                    SparseSubImage(
                        file = finishedFile,
                        chunkIndex = emittedCount,
                        estimatedTotalChunks = maxOf(estimatedChunks, emittedCount),
                        byteSize = finishedFile.length(),
                        writtenOutputBlocks = w.dataBlocksWritten
                    )
                )
            } finally {
                withContext(NonCancellable) {
                    if (finishedFile != null) TempCacheManager.safeDelete(finishedFile)
                    else w.abortAndDelete()
                }
            }
        }

        fun ensureWriter(): SubImageWriter {
            activeWriter?.let { return it }
            if (!TempCacheManager.hasSpaceFor(context, budgetBytes)) {
                throw IOException("Insufficient cache space in mtkrescue_tmp for next sparse sub-image.")
            }
            val w = SubImageWriter(
                context = context,
                blockSize = blkSz,
                leadingSkipBlocks = currentBlockOffset,
                budgetBytes = budgetBytes
            )
            activeWriter = w
            return w
        }

        try {
            for (i in 0L until totalChunks) {
                token.throwIfCancelled("Sparse split cancelled at source chunk $i/$totalChunks")
                val r = readInto(input, chunkHdrBuf, SparseImageParser.CHUNK_HEADER_SIZE)
                if (r < SparseImageParser.CHUNK_HEADER_SIZE) {
                    throw IOException("Truncated sparse chunk header at chunk $i/$totalChunks.")
                }
                val cb = ByteBuffer.wrap(chunkHdrBuf).order(ByteOrder.LITTLE_ENDIAN)
                val chunkType = cb.getShort(0).toInt() and 0xFFFF
                val chunkSzBlks = cb.getInt(4).toLong() and 0xFFFFFFFFL
                val totalSzBytes = cb.getInt(8).toLong() and 0xFFFFFFFFL
                val payloadBytes = totalSzBytes - SparseImageParser.CHUNK_HEADER_SIZE

                when (chunkType) {
                    SparseImageParser.CHUNK_TYPE_RAW -> {
                        val expectedBytes = chunkSzBlks * blkSz
                        if (payloadBytes != expectedBytes) {
                            throw IOException("RAW chunk $i payload mismatch ($payloadBytes != $expectedBytes).")
                        }
                        var remainingBlks = chunkSzBlks
                        while (remainingBlks > 0L) {
                            token.throwIfCancelled("Sparse split cancelled inside RAW chunk $i")
                            var w = ensureWriter()
                            val roomForRawPayload = w.remainingBudgetBytes() - SparseImageParser.CHUNK_HEADER_SIZE
                            if (roomForRawPayload < blkSz) {
                                flushActiveWriter()
                                w = ensureWriter()
                            }
                            val maxBlksHere = ((w.remainingBudgetBytes() - SparseImageParser.CHUNK_HEADER_SIZE) / blkSz)
                                .coerceAtLeast(1L)
                            val takeBlks = minOf(remainingBlks, maxBlksHere)
                            val takeBytes = takeBlks * blkSz

                            val rawHdrPos = w.beginRawChunkPlaceholder()
                            var writtenHere = 0L
                            while (writtenHere < takeBytes) {
                                token.throwIfCancelled("Sparse split cancelled copying RAW payload")
                                val toRead = minOf(copyBuf.size.toLong(), takeBytes - writtenHere).toInt()
                                val n = input.read(copyBuf, 0, toRead)
                                if (n < 0) throw IOException("Unexpected EOF inside RAW chunk $i.")
                                if (n == 0) continue
                                w.writeRawBytes(copyBuf, 0, n)
                                writtenHere += n
                            }
                            w.finalizeRawChunk(rawHdrPos, takeBlks, takeBytes)
                            currentBlockOffset += takeBlks
                            remainingBlks -= takeBlks

                            if (remainingBlks > 0L) {
                                flushActiveWriter()
                            }
                        }
                    }

                    SparseImageParser.CHUNK_TYPE_FILL -> {
                        if (payloadBytes != 4L) throw IOException("FILL chunk $i invalid payload size: $payloadBytes.")
                        val fillWord = ByteArray(4)
                        if (readInto(input, fillWord, 4) < 4) throw IOException("Truncated FILL payload at chunk $i.")
                        var w = ensureWriter()
                        if (w.remainingBudgetBytes() < SparseImageParser.CHUNK_HEADER_SIZE + 4L) {
                            flushActiveWriter()
                            w = ensureWriter()
                        }
                        w.writeFillChunk(chunkSzBlks, fillWord)
                        currentBlockOffset += chunkSzBlks
                    }

                    SparseImageParser.CHUNK_TYPE_DONT_CARE -> {
                        if (payloadBytes != 0L) throw IOException("DONT_CARE chunk $i invalid payload size: $payloadBytes.")
                        val w = activeWriter
                        if (w != null && w.remainingBudgetBytes() >= SparseImageParser.CHUNK_HEADER_SIZE) {
                            w.writeDontCareChunk(chunkSzBlks)
                        }
                        // Even if flushed or no active writer yet, advancing currentBlockOffset ensures next sub-image starts with leading DONT_CARE!
                        currentBlockOffset += chunkSzBlks
                    }

                    SparseImageParser.CHUNK_TYPE_CRC32 -> {
                        if (payloadBytes != 4L) throw IOException("CRC32 chunk $i invalid payload size: $payloadBytes.")
                        val crcWord = ByteArray(4)
                        if (readInto(input, crcWord, 4) < 4) throw IOException("Truncated CRC32 payload at chunk $i.")
                        // Skip re-emitting CRC32 on split sub-images because each slice has its own header/offset
                    }

                    else -> throw IOException("Unknown sparse chunk type 0x%04X at chunk $i.".format(chunkType))
                }
            }
            flushActiveWriter()
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                activeWriter?.abortAndDelete()
                activeWriter = null
            }
            throw t
        }
    }

    private class SubImageWriter(
        context: Context,
        private val blockSize: Long,
        leadingSkipBlocks: Long,
        private val budgetBytes: Long
    ) {
        val file: File = TempCacheManager.createTempFile(context, "sparse_part", ".simg")
        private val raf = RandomAccessFile(file, "rw")
        private var chunkCount = 0L
        var dataBlocksWritten = 0L
            private set
        private var blocksCovered = 0L
        private var currentSize = SparseImageParser.FILE_HEADER_SIZE.toLong()
        private var hasRealPayload = false

        init {
            // Reserve 28-byte sparse file header
            raf.write(ByteArray(SparseImageParser.FILE_HEADER_SIZE))
            if (leadingSkipBlocks > 0L) {
                writeDontCareChunk(leadingSkipBlocks)
            }
        }

        fun remainingBudgetBytes(): Long = (budgetBytes - currentSize).coerceAtLeast(0L)
        fun hasPayloadChunks(): Boolean = hasRealPayload
        fun totalBlocksCovered(): Long = blocksCovered

        fun beginRawChunkPlaceholder(): Long {
            val pos = raf.filePointer
            raf.write(ByteArray(SparseImageParser.CHUNK_HEADER_SIZE))
            currentSize += SparseImageParser.CHUNK_HEADER_SIZE
            return pos
        }

        fun writeRawBytes(buf: ByteArray, offset: Int, len: Int) {
            raf.write(buf, offset, len)
            currentSize += len
        }

        fun finalizeRawChunk(headerPos: Long, blocks: Long, payloadBytes: Long) {
            val endPos = raf.filePointer
            raf.seek(headerPos)
            raf.write(
                encodeChunkHeader(
                    chunkType = SparseImageParser.CHUNK_TYPE_RAW,
                    chunkSzBlks = blocks,
                    totalSzBytes = SparseImageParser.CHUNK_HEADER_SIZE + payloadBytes
                )
            )
            raf.seek(endPos)
            chunkCount++
            dataBlocksWritten += blocks
            blocksCovered += blocks
            hasRealPayload = true
        }

        fun writeFillChunk(blocks: Long, fillWord: ByteArray) {
            raf.write(
                encodeChunkHeader(
                    chunkType = SparseImageParser.CHUNK_TYPE_FILL,
                    chunkSzBlks = blocks,
                    totalSzBytes = SparseImageParser.CHUNK_HEADER_SIZE + 4L
                )
            )
            raf.write(fillWord, 0, 4)
            currentSize += SparseImageParser.CHUNK_HEADER_SIZE + 4L
            chunkCount++
            dataBlocksWritten += blocks
            blocksCovered += blocks
            hasRealPayload = true
        }

        fun writeDontCareChunk(blocks: Long) {
            raf.write(
                encodeChunkHeader(
                    chunkType = SparseImageParser.CHUNK_TYPE_DONT_CARE,
                    chunkSzBlks = blocks,
                    totalSzBytes = SparseImageParser.CHUNK_HEADER_SIZE.toLong()
                )
            )
            currentSize += SparseImageParser.CHUNK_HEADER_SIZE
            chunkCount++
            blocksCovered += blocks
        }

        fun finishAndClose(headerTotalBlocks: Long): File {
            val hdr = ByteBuffer.allocate(SparseImageParser.FILE_HEADER_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(SparseImageParser.SPARSE_HEADER_MAGIC)
                .putShort(SparseImageParser.EXPECTED_MAJOR_VERSION.toShort())
                .putShort(SparseImageParser.EXPECTED_MINOR_VERSION.toShort())
                .putShort(SparseImageParser.FILE_HEADER_SIZE.toShort())
                .putShort(SparseImageParser.CHUNK_HEADER_SIZE.toShort())
                .putInt((blockSize and 0xFFFFFFFFL).toInt())
                .putInt((headerTotalBlocks and 0xFFFFFFFFL).toInt())
                .putInt((chunkCount and 0xFFFFFFFFL).toInt())
                .putInt(0) // image checksum = 0 (standard Android sparse)
                .array()
            raf.seek(0L)
            raf.write(hdr)
            raf.close()
            return file
        }

        fun abortAndDelete() {
            runCatching { raf.close() }
            TempCacheManager.safeDelete(file)
        }

        private fun encodeChunkHeader(chunkType: Int, chunkSzBlks: Long, totalSzBytes: Long): ByteArray {
            return ByteBuffer.allocate(SparseImageParser.CHUNK_HEADER_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(chunkType.toShort())
                .putShort(0)
                .putInt((chunkSzBlks and 0xFFFFFFFFL).toInt())
                .putInt((totalSzBytes and 0xFFFFFFFFL).toInt())
                .array()
        }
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
}
