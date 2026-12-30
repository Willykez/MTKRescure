package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.fastboot.SparseImageParser
import com.example.core.fastboot.SparseSplitter
import com.example.core.fastboot.SparseSubImage
import com.example.core.model.CancellationToken
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SparseSplitterTest {

    @Test
    fun `splits oversized raw image strictly under max download size`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "mtkrescue_tmp").apply { mkdirs() }
        ShadowStatFs.registerStats(context.cacheDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        ShadowStatFs.registerStats(tmpDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        val rawFile = File(context.cacheDir, "raw_oversized_test.img")
        val totalSize = 64 * 1024 // 64 KiB
        rawFile.writeBytes(ByteArray(totalSize) { (it % 251).toByte() })
        val maxDownloadSize = 24L * 1024L // 24 KiB -> budget = 20 KiB
        val emittedSizes = mutableListOf<Long>()
        val subCount = mutableListOf<SparseSubImage>()

        try {
            SparseSplitter.streamSplitAndConsume(
                context = context,
                resolver = context.contentResolver,
                sourceUri = Uri.fromFile(rawFile),
                sourceSize = totalSize.toLong(),
                maxDownloadSize = maxDownloadSize,
                token = CancellationToken()
            ) { sub ->
                assertTrue("Chunk ${sub.chunkIndex} exceeded maxDownloadSize", sub.byteSize <= maxDownloadSize)
                emittedSizes.add(sub.byteSize)
                subCount.add(sub)
            }
            assertTrue("Expected multiple chunks, got ${emittedSizes.size}", emittedSizes.size >= 3)
            val totalWrittenBlocks = subCount.sumOf { it.writtenOutputBlocks }
            assertEquals((totalSize / SparseSplitter.DEFAULT_BLOCK_SIZE).toLong(), totalWrittenBlocks)
        } finally {
            rawFile.delete()
        }
    }

    @Test
    fun `splits oversized sparse image containing RAW FILL and DONT_CARE chunks`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "mtkrescue_tmp").apply { mkdirs() }
        ShadowStatFs.registerStats(context.cacheDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        ShadowStatFs.registerStats(tmpDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        val sparseFile = File(context.cacheDir, "sparse_oversized_test.img")
        val blkSz = 4096
        val rawBlocks = 10 // 40 KiB RAW
        val fillBlocks = 4
        val dontCareBlocks = 4
        val totalBlks = rawBlocks + fillBlocks + dontCareBlocks

        val out = ByteBuffer.allocate(28 + (12 + rawBlocks * blkSz) + 16 + 12).order(ByteOrder.LITTLE_ENDIAN)
        // Sparse file header (28 bytes)
        out.putInt(SparseImageParser.SPARSE_HEADER_MAGIC)
        out.putShort(1) // major
        out.putShort(0) // minor
        out.putShort(28) // file_hdr_sz
        out.putShort(12) // chunk_hdr_sz
        out.putInt(blkSz)
        out.putInt(totalBlks)
        out.putInt(3) // total_chunks
        out.putInt(0) // image_checksum
        // RAW chunk
        out.putShort(0xCAC1.toShort())
        out.putShort(0)
        out.putInt(rawBlocks)
        out.putInt(12 + rawBlocks * blkSz)
        out.put(ByteArray(rawBlocks * blkSz) { 0x5A })
        // FILL chunk
        out.putShort(0xCAC2.toShort())
        out.putShort(0)
        out.putInt(fillBlocks)
        out.putInt(16)
        out.putInt(0x11223344)
        // DONT_CARE chunk
        out.putShort(0xCAC3.toShort())
        out.putShort(0)
        out.putInt(dontCareBlocks)
        out.putInt(12)

        sparseFile.writeBytes(out.array())
        val maxDownloadSize = 20L * 1024L
        var chunkCount = 0
        var totalDataBlocks = 0L

        try {
            SparseSplitter.streamSplitAndConsume(
                context = context,
                resolver = context.contentResolver,
                sourceUri = Uri.fromFile(sparseFile),
                sourceSize = sparseFile.length(),
                maxDownloadSize = maxDownloadSize,
                token = CancellationToken()
            ) { sub ->
                assertTrue("Chunk ${sub.chunkIndex} exceeded maxDownloadSize", sub.byteSize <= maxDownloadSize)
                chunkCount++
                totalDataBlocks += sub.writtenOutputBlocks
            }
            assertTrue("Expected >= 2 sparse sub-images", chunkCount >= 2)
            assertEquals((rawBlocks + fillBlocks).toLong(), totalDataBlocks)
        } finally {
            sparseFile.delete()
        }
    }
}
