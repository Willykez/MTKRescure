package com.example.core.fastboot

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.core.storage.TempCacheManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AvbHeaderInfo(
    val isValidAvb0: Boolean,
    val majorVersion: Int = 0,
    val minorVersion: Int = 0,
    val flags: Long = 0L,
    val disableVeritySet: Boolean = false,
    val disableVerificationSet: Boolean = false,
    val note: String = ""
)

data class AvbPatchResult(
    val patchedFile: File,
    val sizeBytes: Long,
    val originalFlags: Long,
    val newFlags: Long
)

/**
 * Pure Kotlin AVB0 header inspector and temporary-copy flags patcher.
 *
 * AVB0 header layout (big-endian):
 * - Offset 0..3   (0x00..0x03): magic "AVB0"
 * - Offset 4..7   (0x04..0x07): required_libavb_version_major (uint32 BE)
 * - Offset 8..11  (0x08..0x0B): required_libavb_version_minor (uint32 BE)
 * - Offset 120..123 (0x78..0x7B): flags (uint32 BE)
 *     - bit 0 (0x01): AVB_VBMETA_IMAGE_FLAGS_HASHTREE_DISABLED (--disable-verity)
 *     - bit 1 (0x02): AVB_VBMETA_IMAGE_FLAGS_VERIFICATION_DISABLED (--disable-verification)
 *
 * NEVER modifies the source file on storage; always writes to `cacheDir/mtkrescue_tmp`.
 */
object AvbPatcher {
    const val AVB_MAGIC = "AVB0"
    const val FLAGS_OFFSET = 120 // 0x78..0x7B (low byte at 0x7B / index 123)
    const val MIN_HEADER_SIZE = 124
    const val FLAG_DISABLE_VERITY = 0x01L
    const val FLAG_DISABLE_VERIFICATION = 0x02L

    fun inspect(resolver: ContentResolver, uri: Uri): Result<AvbHeaderInfo> = try {
        val header = ByteArray(MIN_HEADER_SIZE)
        val read = resolver.openInputStream(uri)?.use { stream ->
            var got = 0
            while (got < MIN_HEADER_SIZE) {
                val n = stream.read(header, got, MIN_HEADER_SIZE - got)
                if (n < 0) break
                got += n
            }
            got
        } ?: throw IOException("Unable to open vbmeta image URI.")

        if (read < MIN_HEADER_SIZE) {
            Result.success(
                AvbHeaderInfo(
                    isValidAvb0 = false,
                    note = "File too small ($read B < $MIN_HEADER_SIZE B required for AVB0 flags)."
                )
            )
        } else {
            val magic = String(header, 0, 4, Charsets.US_ASCII)
            if (magic != AVB_MAGIC) {
                Result.success(
                    AvbHeaderInfo(
                        isValidAvb0 = false,
                        note = "Missing AVB0 header magic (found '$magic')."
                    )
                )
            } else {
                val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                val major = bb.getInt(4)
                val minor = bb.getInt(8)
                val flags = bb.getInt(FLAGS_OFFSET).toLong() and 0xFFFFFFFFL
                Result.success(
                    AvbHeaderInfo(
                        isValidAvb0 = true,
                        majorVersion = major,
                        minorVersion = minor,
                        flags = flags,
                        disableVeritySet = (flags and FLAG_DISABLE_VERITY) != 0L,
                        disableVerificationSet = (flags and FLAG_DISABLE_VERIFICATION) != 0L,
                        note = "AVB0 v$major.$minor • flags=0x%02X".format(flags)
                    )
                )
            }
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * Copies [sourceUri] into `cacheDir/mtkrescue_tmp` and patches the big-endian uint32 flags field
     * at offset 120..123 (`0x78..0x7B`) on the temporary copy ONLY.
     */
    fun createPatchedTempCopy(
        context: Context,
        resolver: ContentResolver,
        sourceUri: Uri,
        sourceFileName: String,
        sourceSizeBytes: Long,
        disableVerity: Boolean,
        disableVerification: Boolean
    ): Result<AvbPatchResult> {
        val needed = maxOf(sourceSizeBytes, 65536L)
        if (!TempCacheManager.hasSpaceFor(context, needed, reserveBytes = 16L * 1024L * 1024L)) {
            return Result.failure(IOException("Insufficient cache space to write temporary vbmeta copy."))
        }

        val tempFile = TempCacheManager.createTempFile(
            context = context,
            prefix = "avb_patched_${sourceFileName.substringBeforeLast('.')}",
            suffix = ".img"
        )
        return try {
            val stream = resolver.openInputStream(sourceUri)
                ?: throw IOException("Unable to open source vbmeta URI.")
            var totalWritten = 0L
            var originalFlags = 0L
            var newFlags = 0L

            stream.use { input ->
                val header = ByteArray(MIN_HEADER_SIZE)
                var got = 0
                while (got < MIN_HEADER_SIZE) {
                    val n = input.read(header, got, MIN_HEADER_SIZE - got)
                    if (n < 0) break
                    got += n
                }
                if (got < MIN_HEADER_SIZE) {
                    throw IOException("vbmeta image too small ($got B < $MIN_HEADER_SIZE B).")
                }
                val magic = String(header, 0, 4, Charsets.US_ASCII)
                if (magic != AVB_MAGIC) {
                    throw IOException("Source file is not a valid AVB0 vbmeta image (magic='$magic').")
                }

                val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
                originalFlags = bb.getInt(FLAGS_OFFSET).toLong() and 0xFFFFFFFFL
                newFlags = originalFlags
                if (disableVerity) newFlags = newFlags or FLAG_DISABLE_VERITY
                if (disableVerification) newFlags = newFlags or FLAG_DISABLE_VERIFICATION
                bb.putInt(FLAGS_OFFSET, (newFlags and 0xFFFFFFFFL).toInt())

                FileOutputStream(tempFile).use { out ->
                    out.write(header, 0, got)
                    totalWritten += got
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) {
                            out.write(buf, 0, n)
                            totalWritten += n
                        }
                    }
                    out.flush()
                }
            }

            Result.success(
                AvbPatchResult(
                    patchedFile = tempFile,
                    sizeBytes = totalWritten,
                    originalFlags = originalFlags,
                    newFlags = newFlags
                )
            )
        } catch (e: Exception) {
            TempCacheManager.safeDelete(tempFile)
            Result.failure(e)
        }
    }
}
