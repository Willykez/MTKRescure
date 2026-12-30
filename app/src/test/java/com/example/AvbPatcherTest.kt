package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.fastboot.AvbPatcher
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
class AvbPatcherTest {

    @Test
    fun `patches AVB0 flags at big-endian offset 120 to 123 on temp copy only`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "mtkrescue_tmp").apply { mkdirs() }
        ShadowStatFs.registerStats(context.cacheDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        ShadowStatFs.registerStats(tmpDir.absolutePath, 1024 * 1024, 1024 * 1024, 1024 * 1024)
        val sourceFile = File(context.cacheDir, "vbmeta_source_test.img")
        val bytes = ByteArray(256)
        "AVB0".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(4, 1) // major
        bb.putInt(8, 2) // minor
        bb.putInt(AvbPatcher.FLAGS_OFFSET, 0) // original flags = 0
        sourceFile.writeBytes(bytes)

        val res = AvbPatcher.createPatchedTempCopy(
            context = context,
            resolver = context.contentResolver,
            sourceUri = Uri.fromFile(sourceFile),
            sourceFileName = "vbmeta.img",
            sourceSizeBytes = bytes.size.toLong(),
            disableVerity = true,
            disableVerification = true
        )
        assertTrue(res.isSuccess)
        val patched = res.getOrThrow()
        try {
            assertEquals(0L, patched.originalFlags)
            assertEquals(3L, patched.newFlags)

            // Verify patched temp copy bytes at 120..123 BE
            val patchedBytes = patched.patchedFile.readBytes()
            val patchedFlags = ByteBuffer.wrap(patchedBytes).order(ByteOrder.BIG_ENDIAN)
                .getInt(AvbPatcher.FLAGS_OFFSET).toLong() and 0xFFFFFFFFL
            assertEquals(3L, patchedFlags)

            // Original source file MUST remain completely untouched
            val origBytes = sourceFile.readBytes()
            val origFlags = ByteBuffer.wrap(origBytes).order(ByteOrder.BIG_ENDIAN)
                .getInt(AvbPatcher.FLAGS_OFFSET).toLong() and 0xFFFFFFFFL
            assertEquals(0L, origFlags)
        } finally {
            patched.patchedFile.delete()
            sourceFile.delete()
        }
    }

    @Test
    fun `rejects non-AVB0 image files safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val badFile = File(context.cacheDir, "not_vbmeta.img")
        badFile.writeBytes(ByteArray(256) { 0x41 })
        try {
            val res = AvbPatcher.createPatchedTempCopy(
                context = context,
                resolver = context.contentResolver,
                sourceUri = Uri.fromFile(badFile),
                sourceFileName = "not_vbmeta.img",
                sourceSizeBytes = 256L,
                disableVerity = true,
                disableVerification = false
            )
            assertTrue(res.isFailure)
        } finally {
            badFile.delete()
        }
    }
}
