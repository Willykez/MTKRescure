package com.example.core.mtk

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

data class SeccfgReport(
    val sourceLabel: String,
    val fileSizeBytes: Long,
    val magicHex: String,
    val magicValid: Boolean,
    val version: Int?,
    val sizeField: Int?,
    val lockStateRaw: Int?,
    val lockStateLabel: String,
    val criticalLockRaw: Int?,
    val dmVerityRaw: Int?,
    val rawFlagsHex: String,
    val integrityHashHex: String,
    val sha256FileHex: String,
    val appearsEncryptedOrHwBound: Boolean,
    val summary: String,
    val warnings: List<String> = emptyList()
) {
    fun toReadableText(): String = buildString {
        appendLine("Source: $sourceLabel ($fileSizeBytes bytes)")
        appendLine("Magic: $magicHex (${if (magicValid) "0x4D4D4D4D OK" else "UNRECOGNIZED"})")
        appendLine("Version: ${version?.let { "v$it" } ?: "Unknown"}")
        appendLine("Lock state: $lockStateLabel${lockStateRaw?.let { " (raw=$it)" } ?: ""}")
        criticalLockRaw?.let { appendLine("Critical lock (raw): $it") }
        dmVerityRaw?.let { appendLine("dm-verity / SBOOT state (raw): $it") }
        if (rawFlagsHex.isNotBlank()) appendLine("Raw flags: $rawFlagsHex")
        if (integrityHashHex.isNotBlank()) appendLine("Trailing hash preview: $integrityHashHex")
        if (sha256FileHex.isNotBlank()) appendLine("File SHA-256: $sha256FileHex")
        if (appearsEncryptedOrHwBound) {
            appendLine("NOTE: Payload appears SEJ/DXCC hardware-bound or encrypted — offline decoding is intentionally read-only.")
        }
        warnings.forEach { appendLine("WARN: $it") }
        appendLine("Summary: $summary")
    }
}

/**
 * Strictly read-only offline MediaTek `seccfg` partition inspector.
 * Never modifies, re-signs, writes, or flashes `seccfg`.
 */
object SeccfgInspector {
    const val SECCFG_MAGIC = 0x4D4D4D4D
    private const val MAX_INSPECT_BYTES = 16 * 1024 * 1024

    fun inspectFile(file: File): SeccfgReport {
        if (!file.exists() || !file.canRead()) {
            return SeccfgReport(
                sourceLabel = file.name,
                fileSizeBytes = 0L,
                magicHex = "n/a",
                magicValid = false,
                version = null,
                sizeField = null,
                lockStateRaw = null,
                lockStateLabel = "Unreadable",
                criticalLockRaw = null,
                dmVerityRaw = null,
                rawFlagsHex = "",
                integrityHashHex = "",
                sha256FileHex = "",
                appearsEncryptedOrHwBound = false,
                summary = "File does not exist or cannot be read."
            )
        }
        if (file.length() > MAX_INSPECT_BYTES) {
            return SeccfgReport(
                sourceLabel = file.name,
                fileSizeBytes = file.length(),
                magicHex = "n/a",
                magicValid = false,
                version = null,
                sizeField = null,
                lockStateRaw = null,
                lockStateLabel = "Skipped",
                criticalLockRaw = null,
                dmVerityRaw = null,
                rawFlagsHex = "",
                integrityHashHex = "",
                sha256FileHex = "",
                appearsEncryptedOrHwBound = false,
                summary = "File exceeds 16 MiB safety cap for offline seccfg inspection."
            )
        }
        return inspectBytes(file.readBytes(), file.name)
    }

    fun inspectBytes(data: ByteArray, sourceLabel: String = "seccfg"): SeccfgReport {
        val sha256 = sha256Hex(data)
        if (data.size < 0x10) {
            return SeccfgReport(
                sourceLabel = sourceLabel,
                fileSizeBytes = data.size.toLong(),
                magicHex = data.joinToString("") { "%02X".format(it) }.ifEmpty { "(empty)" },
                magicValid = false,
                version = null,
                sizeField = null,
                lockStateRaw = null,
                lockStateLabel = "Too small",
                criticalLockRaw = null,
                dmVerityRaw = null,
                rawFlagsHex = "",
                integrityHashHex = "",
                sha256FileHex = sha256,
                appearsEncryptedOrHwBound = false,
                summary = "Image too small (${data.size} bytes) to contain a valid seccfg header."
            )
        }

        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.getInt(0x00)
        val magicHex = String.format(Locale.US, "0x%08X", magic)
        val magicValid = magic == SECCFG_MAGIC
        val warnings = mutableListOf<String>()

        if (!magicValid) {
            val nonZero = data.take(256).count { it != 0.toByte() }
            val entropyHigh = nonZero > 200
            if (entropyHigh) {
                warnings.add("Header magic does not match 0x4D4D4D4D and byte entropy is high — likely SEJ/DXCC hardware-bound or encrypted.")
            } else {
                warnings.add("Expected magic 0x4D4D4D4D at offset 0x00 (got $magicHex).")
            }
            return SeccfgReport(
                sourceLabel = sourceLabel,
                fileSizeBytes = data.size.toLong(),
                magicHex = magicHex,
                magicValid = false,
                version = null,
                sizeField = null,
                lockStateRaw = null,
                lockStateLabel = if (entropyHigh) "Encrypted / HW-Bound" else "Unknown format",
                criticalLockRaw = null,
                dmVerityRaw = null,
                rawFlagsHex = "",
                integrityHashHex = tailHashHex(data),
                sha256FileHex = sha256,
                appearsEncryptedOrHwBound = entropyHigh,
                summary = if (entropyHigh) {
                    "Unrecognized high-entropy seccfg blob (likely SEJ/DXCC encrypted)."
                } else {
                    "No plaintext MediaTek seccfg header found."
                },
                warnings = warnings
            )
        }

        val version = bb.getInt(0x04)
        val sizeField = bb.getInt(0x08)
        val lockStateRaw = if (data.size >= 0x10) bb.getInt(0x0C) else null
        val criticalRaw = if (version == 4 && data.size >= 0x14) bb.getInt(0x10) else null
        val dmVerityRaw = if (version == 4 && data.size >= 0x18) bb.getInt(0x14) else if (version == 3 && data.size >= 0x14) bb.getInt(0x10) else null
        val rawFlagsHex = if (data.size >= 0x1C) {
            String.format(Locale.US, "0x%08X", bb.getInt(0x18))
        } else ""

        val lockLabel = when (lockStateRaw) {
            0 -> "DEFAULT (0)"
            1 -> "LOCKED (1)"
            2 -> "UNLOCK_FAILED / SPECIAL (2)"
            3 -> "UNLOCKED (3)"
            else -> "RAW (${lockStateRaw ?: "n/a"})"
        }

        val trailingStart = if (sizeField in 0x20..(data.size - 32)) sizeField - 32 else maxOf(0, data.size - 32)
        val hashSlice = if (data.size >= 32) data.copyOfRange(trailingStart, minOf(trailingStart + 32, data.size)) else ByteArray(0)
        val hashHex = hashSlice.joinToString("") { "%02x".format(it) }
        val hwBound = version !in listOf(3, 4) || sizeField <= 0 || sizeField > data.size

        if (version !in listOf(3, 4)) {
            warnings.add("Observed seccfg version=$version (common plaintext versions are v3/v4).")
        }
        if (sizeField <= 0 || sizeField > data.size) {
            warnings.add("Declared header size ($sizeField) is outside file bounds (${data.size}); values may be obfuscated.")
        }

        return SeccfgReport(
            sourceLabel = sourceLabel,
            fileSizeBytes = data.size.toLong(),
            magicHex = magicHex,
            magicValid = true,
            version = version,
            sizeField = sizeField,
            lockStateRaw = lockStateRaw,
            lockStateLabel = lockLabel,
            criticalLockRaw = criticalRaw,
            dmVerityRaw = dmVerityRaw,
            rawFlagsHex = rawFlagsHex,
            integrityHashHex = hashHex,
            sha256FileHex = sha256,
            appearsEncryptedOrHwBound = hwBound,
            summary = "Read-only seccfg v$version inspected: $lockLabel (no modifications performed).",
            warnings = warnings
        )
    }

    private fun tailHashHex(data: ByteArray): String {
        if (data.size < 32) return ""
        return data.copyOfRange(data.size - 32, data.size).joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
