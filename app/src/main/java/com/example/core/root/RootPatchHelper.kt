package com.example.core.root

import android.content.Context
import com.example.core.model.CancellationToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class BootImageInfo(
    val file: File,
    val fileName: String,
    val sizeBytes: Long,
    val hasAndroidMagic: Boolean,
    val headerVersion: Int?,
    val sha256Hex: String,
    val guessedPartition: String
)

data class PatchedVerificationResult(
    val matches: Boolean,
    val headerMatches: Boolean,
    val sizeMatches: Boolean,
    val summary: String,
    val warnings: List<String>
)

data class SavedStockSnapshot(
    val fileName: String,
    val sizeBytes: Long,
    val headerVersion: Int?,
    val sha256Hex: String,
    val partition: String
)

/**
 * Pure-Kotlin helper that inspects stock and patched Android boot/init_boot images,
 * verifies `ANDROID!` magic + header version + exact byte size match, and persists
 * the last stock backup snapshot locally in app-private SharedPreferences.
 */
object RootPatchHelper {
    private const val PREFS_NAME = "mtkrescue_root_snapshot"
    private const val KEY_NAME = "stock_name"
    private const val KEY_SIZE = "stock_size"
    private const val KEY_HDR_VER = "stock_hdr_ver"
    private const val KEY_SHA256 = "stock_sha256"
    private const val KEY_PART = "stock_part"

    private val ANDROID_MAGIC = "ANDROID!".toByteArray(Charsets.US_ASCII)

    suspend fun inspectBootImage(
        file: File,
        token: CancellationToken = CancellationToken()
    ): Result<BootImageInfo> = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.canRead()) {
            return@withContext Result.failure(IOException("Cannot read image: ${file.name}"))
        }
        try {
            val sizeBytes = file.length()
            val hdr = ByteArray(64)
            var readLen = 0
            FileInputStream(file).use { fis ->
                while (readLen < hdr.size) {
                    val n = fis.read(hdr, readLen, hdr.size - readLen)
                    if (n <= 0) break
                    readLen += n
                }
            }
            val hasMagic = readLen >= 8 && hdr.copyOfRange(0, 8).contentEquals(ANDROID_MAGIC)
            val headerVersion: Int? = if (hasMagic && readLen >= 44) {
                val bb = ByteBuffer.wrap(hdr, 0, readLen).order(ByteOrder.LITTLE_ENDIAN)
                val v = bb.getInt(40)
                if (v in 0..4) v else v
            } else {
                null
            }
            val sha = computeSha256(file, token)
            val lower = file.name.lowercase()
            val guessedPartition = when {
                lower.contains("init_boot") -> "init_boot"
                lower.contains("vendor_boot") -> "vendor_boot"
                else -> "boot"
            }
            Result.success(
                BootImageInfo(
                    file = file,
                    fileName = file.name,
                    sizeBytes = sizeBytes,
                    hasAndroidMagic = hasMagic,
                    headerVersion = headerVersion,
                    sha256Hex = sha,
                    guessedPartition = guessedPartition
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun compareStockAndPatched(
        stock: BootImageInfo,
        patched: BootImageInfo
    ): PatchedVerificationResult {
        val warnings = mutableListOf<String>()
        if (!stock.hasAndroidMagic) warnings.add("Stock file is missing ANDROID! boot header magic.")
        if (!patched.hasAndroidMagic) warnings.add("Patched file is missing ANDROID! boot header magic.")

        val headerMatches = stock.hasAndroidMagic && patched.hasAndroidMagic && stock.headerVersion == patched.headerVersion
        if (stock.hasAndroidMagic && patched.hasAndroidMagic && stock.headerVersion != patched.headerVersion) {
            warnings.add(
                "Header version mismatch: stock v${stock.headerVersion ?: "?"} vs patched v${patched.headerVersion ?: "?"} (possible init_boot vs boot swap or wrong firmware)."
            )
        }

        val sizeMatches = stock.sizeBytes == patched.sizeBytes
        if (!sizeMatches) {
            warnings.add(
                "Byte size mismatch: stock ${stock.sizeBytes} B vs patched ${patched.sizeBytes} B (wrong device/slot or truncated file)."
            )
        }

        val matches = headerMatches && sizeMatches && stock.hasAndroidMagic && patched.hasAndroidMagic
        val summary = when {
            matches -> "Header & Size Match (ANDROID! v${stock.headerVersion ?: "?"} • ${stock.sizeBytes} B)"
            else -> warnings.firstOrNull() ?: "Verification failed"
        }
        return PatchedVerificationResult(
            matches = matches,
            headerMatches = headerMatches,
            sizeMatches = sizeMatches,
            summary = summary,
            warnings = warnings
        )
    }

    fun saveStockSnapshot(context: Context, info: BootImageInfo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_NAME, info.fileName)
            .putLong(KEY_SIZE, info.sizeBytes)
            .putInt(KEY_HDR_VER, info.headerVersion ?: -1)
            .putString(KEY_SHA256, info.sha256Hex)
            .putString(KEY_PART, info.guessedPartition)
            .apply()
    }

    fun loadStockSnapshot(context: Context): SavedStockSnapshot? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_NAME, null) ?: return null
        val sha = prefs.getString(KEY_SHA256, null) ?: return null
        val ver = prefs.getInt(KEY_HDR_VER, -1).takeIf { it >= 0 }
        return SavedStockSnapshot(
            fileName = name,
            sizeBytes = prefs.getLong(KEY_SIZE, 0L),
            headerVersion = ver,
            sha256Hex = sha,
            partition = prefs.getString(KEY_PART, "boot") ?: "boot"
        )
    }

    private fun computeSha256(file: File, token: CancellationToken): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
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
}
