package com.example.core.mtk

import android.content.ContentResolver
import android.net.Uri
import com.example.core.model.formatHexDump
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class DaFormat(val label: String) {
    V5("MTK V5 (MTK_DOWNLOAD_AGENT)"),
    V6("MTK V6 (MTK_DA_v6)"),
    UNKNOWN("UNKNOWN / CUSTOM");

    val recommendedProtocol: DaProtocolType?
        get() = when (this) {
            V5 -> DaProtocolType.V5_XFLASH
            V6 -> DaProtocolType.V6_XML
            UNKNOWN -> null
        }
}

data class DaRegionMetadata(
    val stageName: String,
    val offset: Long,
    val length: Long,
    val loadAddress: Long,
    val sigLength: Long,
    val flags: Int = 0
)

data class DaEntryInfo(
    val index: Int,
    val hwCode: Int,
    val hwSubCode: Int,
    val hwVer: Int,
    val swVer: Int,
    val regionOffset: Long,
    val regionLength: Long,
    val loadAddress: Long,
    val sigOffset: Long,
    val sigLength: Long,
    val valid: Boolean,
    val note: String = "",
    val da2Offset: Long = 0L,
    val da2Length: Long = 0L,
    val da2LoadAddress: Long = 0L,
    val da2SigLength: Long = 0L
)

data class DaInspectionResult(
    val uri: Uri,
    val fileName: String,
    val fileSize: Long,
    val format: DaFormat,
    val magicString: String,
    val headerVersion: Int,
    val entryCount: Int,
    val headerHexPreview: String,
    val entries: List<DaEntryInfo>,
    val warning: String? = null,
    val v6Regions: List<DaRegionMetadata> = emptyList()
) {
    val recommendedProtocol: DaProtocolType?
        get() = format.recommendedProtocol

    fun findEntryForHwCode(hwCode: Int?): DaEntryInfo? {
        if (hwCode == null) return null
        val masked = hwCode and 0xFFFF
        return entries.firstOrNull { (it.hwCode and 0xFFFF) == masked && it.valid }
            ?: entries.firstOrNull { (it.hwCode and 0xFFFF) == masked }
    }

    /**
     * Exact/compatible match against (hwCode, hwSubCode, hwVer, swVer), mirroring daconfig.py rules:
     * matches strictly on header fields parsed from magic bytes (never filenames).
     */
    fun findEntry(
        hwCode: Int?,
        hwSubCode: Int? = null,
        hwVer: Int? = null,
        swVer: Int? = null
    ): DaEntryInfo? {
        if (hwCode == null) return null
        val maskedHw = hwCode and 0xFFFF
        val candidates = entries.filter { (it.hwCode and 0xFFFF) == maskedHw }
        if (candidates.isEmpty()) return null
        if (hwSubCode != null) {
            val sub = hwSubCode and 0xFFFF
            val exact = candidates.firstOrNull {
                (it.hwSubCode and 0xFFFF) == sub &&
                    (hwVer == null || hwVer == 0 || it.hwVer == (hwVer and 0xFFFF)) &&
                    (swVer == null || swVer == 0 || it.swVer == (swVer and 0xFFFF)) &&
                    it.valid
            }
            if (exact != null) return exact
            val compat = candidates.firstOrNull {
                (it.hwSubCode and 0xFFFF) == sub &&
                    (hwVer == null || hwVer == 0 || it.hwVer <= (hwVer and 0xFFFF)) &&
                    (swVer == null || swVer == 0 || it.swVer <= (swVer and 0xFFFF)) &&
                    it.valid
            }
            if (compat != null) return compat
        }
        return candidates.firstOrNull { it.valid } ?: candidates.firstOrNull()
    }
}

/**
 * Streaming DA container inspector for both MTK V5 (`MTK_DOWNLOAD_AGENT`) and
 * MTK V6 (`MTK_DA_v6`). Never loads full multi-megabyte DA binaries into RAM.
 */
object DaInspector {
    const val HEADER_SIZE = 0x6C
    private const val PREVIEW_BYTES = 256
    private const val MAX_SAFE_ENTRIES = 64
    private const val V5_DA_ENTRY_MAGIC = 0xDADA
    private const val V5_ENTRY_HEADER_SIZE_OLD = 0xD8
    private const val V5_ENTRY_HEADER_SIZE = 0xDC
    private const val V6_ENTRY_HEADER_SIZE = 0x40

    fun inspect(
        resolver: ContentResolver,
        uri: Uri,
        fileName: String,
        fileSize: Long
    ): Result<DaInspectionResult> = try {
        val result = resolver.openInputStream(uri)?.use { stream ->
            val previewBuf = readUpTo(stream, PREVIEW_BYTES)
            if (previewBuf.size < 0x20) {
                throw IOException("File too small to be a MediaTek DA (${previewBuf.size} bytes).")
            }

            val headerSlice = if (previewBuf.size >= HEADER_SIZE) {
                previewBuf.copyOfRange(0, HEADER_SIZE)
            } else {
                previewBuf
            }

            val asciiPrefix = headerSlice.copyOfRange(0, minOf(headerSlice.size, 0x40))
                .takeWhile { it.toInt() in 0x20..0x7E }
                .toByteArray()
                .toString(Charsets.US_ASCII)

            val format = when {
                asciiPrefix.startsWith("MTK_DOWNLOAD_AGENT", ignoreCase = true) -> DaFormat.V5
                asciiPrefix.startsWith("MTK_DA_v6", ignoreCase = true) -> DaFormat.V6
                else -> DaFormat.UNKNOWN
            }

            val bb = ByteBuffer.wrap(headerSlice).order(ByteOrder.LITTLE_ENDIAN)
            val headerVersion = if (headerSlice.size >= 0x64) bb.getInt(0x60) else 0
            val rawCount = if (headerSlice.size >= HEADER_SIZE) bb.getInt(0x68) else 0
            val entryCount = if (rawCount in 0..MAX_SAFE_ENTRIES) rawCount else 0

            val parsedEntries = mutableListOf<DaEntryInfo>()
            val parsedV6Regions = mutableListOf<DaRegionMetadata>()
            var warning: String? = null

            when (format) {
                DaFormat.V5 -> if (entryCount > 0 && headerSlice.size >= HEADER_SIZE) {
                    val entryParseFailed = parseV5Entries(resolver, uri, fileSize, entryCount, parsedEntries)
                    if (entryParseFailed) {
                        warning = "Vendor-custom V5 padding encountered; manual DA1 offset/address override active."
                    }
                } else if (rawCount !in 0..MAX_SAFE_ENTRIES) {
                    warning = "Header entry count ($rawCount) looks vendor-custom; manual override recommended."
                }

                DaFormat.V6 -> {
                    val v6Warning = parseV6HeaderRegions(resolver, uri, fileSize, previewBuf, parsedV6Regions)
                    warning = v6Warning ?: "MTK_DA_v6 detected — auto-selecting XML V6 engine. Verify xml_v6_schema.json before sending DA commands."
                }

                DaFormat.UNKNOWN -> {
                    warning = "Unrecognized DA magic string. Confirm file is a real MediaTek DA before uploading."
                }
            }

            DaInspectionResult(
                uri = uri,
                fileName = fileName,
                fileSize = fileSize,
                format = format,
                magicString = asciiPrefix.ifEmpty { "(binary)" },
                headerVersion = headerVersion,
                entryCount = entryCount,
                headerHexPreview = formatHexDump(previewBuf, baseOffset = 0L),
                entries = parsedEntries,
                warning = warning,
                v6Regions = parsedV6Regions
            )
        } ?: throw IOException("Unable to open input stream for selected DA file.")
        Result.success(result)
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    }

    private fun parseV5Entries(
        resolver: ContentResolver,
        uri: Uri,
        fileSize: Long,
        entryCount: Int,
        outEntries: MutableList<DaEntryInfo>
    ): Boolean = try {
        val detectedStride = detectV5EntryStride(resolver, uri, entryCount)
        val oldLdr = detectedStride == V5_ENTRY_HEADER_SIZE_OLD
        resolver.openInputStream(uri)?.use { s2 ->
            skipExact(s2, HEADER_SIZE.toLong())
            for (i in 0 until entryCount) {
                val rec = readUpTo(s2, detectedStride)
                if (rec.size < 0x38) break
                val rb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
                val magic = rb.getShort(0x00).toInt() and 0xFFFF
                val hwCode = rb.getShort(0x02).toInt() and 0xFFFF
                val hwSub = rb.getShort(0x04).toInt() and 0xFFFF
                val hwVer = rb.getShort(0x06).toInt() and 0xFFFF
                val swVer = if (oldLdr) 0 else rb.getShort(0x08).toInt() and 0xFFFF
                // Region 0 (DA1)
                val regOffset = rb.getInt(0x28).toLong() and 0xFFFFFFFFL
                val regLen = rb.getInt(0x2C).toLong() and 0xFFFFFFFFL
                val loadAddr = rb.getInt(0x30).toLong() and 0xFFFFFFFFL
                val sigOffset = if (rec.size >= 0x38) rb.getInt(0x34).toLong() and 0xFFFFFFFFL else 0L
                val sigLen = if (rec.size >= 0x3C) rb.getInt(0x38).toLong() and 0xFFFFFFFFL else 0L
                // Region 1 (DA2) if present in standard V5 entry table layout
                val da2Offset = if (rec.size >= 0x50) rb.getInt(0x40).toLong() and 0xFFFFFFFFL else 0L
                val da2Len = if (rec.size >= 0x50) rb.getInt(0x44).toLong() and 0xFFFFFFFFL else 0L
                val da2LoadAddr = if (rec.size >= 0x50) rb.getInt(0x48).toLong() and 0xFFFFFFFFL else 0L
                val da2SigLen = if (rec.size >= 0x54) rb.getInt(0x50).toLong() and 0xFFFFFFFFL else 0L

                val boundsOk = fileSize <= 0L || (regOffset > 0L && regLen > 0L && regOffset + regLen <= fileSize)
                val da2Valid = da2Offset > 0L && da2Len > 0L && (fileSize <= 0L || da2Offset + da2Len <= fileSize)
                val magicOk = magic == V5_DA_ENTRY_MAGIC || magic == 0x2266
                outEntries.add(
                    DaEntryInfo(
                        index = i,
                        hwCode = hwCode,
                        hwSubCode = hwSub,
                        hwVer = hwVer,
                        swVer = swVer,
                        regionOffset = regOffset,
                        regionLength = regLen,
                        loadAddress = loadAddr,
                        sigOffset = sigOffset,
                        sigLength = sigLen,
                        valid = boundsOk && magicOk,
                        note = when {
                            !magicOk -> "Vendor header/padding (magic=0x%04X) — verify manually".format(magic)
                            !boundsOk -> "Offset out of file bounds — override manually"
                            da2Valid -> "V5 DA1+DA2 validated"
                            else -> "V5 entry validated"
                        },
                        da2Offset = if (da2Valid) da2Offset else 0L,
                        da2Length = if (da2Valid) da2Len else 0L,
                        da2LoadAddress = if (da2Valid) da2LoadAddr else 0L,
                        da2SigLength = if (da2Valid) da2SigLen else 0L
                    )
                )
            }
        }
        false
    } catch (_: Exception) {
        true
    }

    /** Detects legacy 0xD8 vs standard 0xDC DA entry stride strictly by checking 0xDADA magic bytes. */
    private fun detectV5EntryStride(resolver: ContentResolver, uri: Uri, entryCount: Int): Int {
        if (entryCount < 2) return V5_ENTRY_HEADER_SIZE
        return try {
            resolver.openInputStream(uri)?.use { stream ->
                skipExact(stream, (HEADER_SIZE + V5_ENTRY_HEADER_SIZE_OLD).toLong())
                val probe = readUpTo(stream, 2)
                if (probe.size == 2 && (probe[0].toInt() and 0xFF) == 0xDA && (probe[1].toInt() and 0xFF) == 0xDA) {
                    V5_ENTRY_HEADER_SIZE_OLD
                } else {
                    V5_ENTRY_HEADER_SIZE
                }
            } ?: V5_ENTRY_HEADER_SIZE
        } catch (_: Exception) {
            V5_ENTRY_HEADER_SIZE
        }
    }

    data class ExtractedEmi(val version: Int, val emiBytes: ByteArray)

    /**
     * Pure-Kotlin port of `daconfig.py:m_extract_emi`.
     * Extracts EMI version and payload from a full Preloader binary containing `MMM\x01\x38`
     * and `MTK_BLOADER_INFO_v` / `MTK_BIN`. Returns null if structure does not match.
     */
    fun extractEmiFromPreloader(data: ByteArray, xflashDirect: Boolean = true): ExtractedEmi? {
        if (data.size < 0x40) return null
        var slice = data
        val mmmMagic = byteArrayOf(0x4D, 0x4D, 0x4D, 0x01, 0x38, 0x00, 0x00, 0x00)
        val mmmIdx = indexOfBytes(slice, mmmMagic)
        if (mmmIdx >= 0 && slice.size >= mmmIdx + 0x30) {
            slice = slice.copyOfRange(mmmIdx, slice.size)
            val bb = ByteBuffer.wrap(slice).order(ByteOrder.LITTLE_ENDIAN)
            val mlen = bb.getInt(0x20)
            val sigLen = bb.getInt(0x2C)
            val end = mlen - sigLen
            if (end in 8..slice.size) {
                slice = slice.copyOfRange(0, end)
                var dramSize = ByteBuffer.wrap(slice, slice.size - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (dramSize == 0 && slice.size > 0x804) {
                    slice = slice.copyOfRange(0, slice.size - 0x800)
                    dramSize = ByteBuffer.wrap(slice, slice.size - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                }
                if (dramSize in 1 until (slice.size - 4)) {
                    slice = slice.copyOfRange(slice.size - dramSize - 4, slice.size - 4)
                }
            }
        }
        val bldrSig = "MTK_BLOADER_INFO_v".toByteArray(Charsets.US_ASCII)
        val bldrIdx = indexOfBytes(slice, bldrSig)
        if (bldrIdx < 0) return null
        val verStart = bldrIdx + bldrSig.size
        val verEnd = minOf(verStart + 2, slice.size)
        val verDigits = slice.copyOfRange(verStart, verEnd).takeWhile { it in '0'.code.toByte()..'9'.code.toByte() }
            .toByteArray().toString(Charsets.US_ASCII)
        val version = verDigits.toIntOrNull() ?: 0
        if (bldrIdx == 0 && xflashDirect) {
            return ExtractedEmi(version, slice)
        }
        val mtkBinIdx = indexOfBytes(slice, "MTK_BIN".toByteArray(Charsets.US_ASCII))
        if (mtkBinIdx >= 0 && mtkBinIdx + 0x0C < slice.size) {
            return ExtractedEmi(version, slice.copyOfRange(mtkBinIdx + 0x0C, slice.size))
        }
        return null
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        for (i in 0..haystack.size - needle.size) {
            var ok = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return i
        }
        return -1
    }

    private fun parseV6HeaderRegions(
        resolver: ContentResolver,
        uri: Uri,
        fileSize: Long,
        previewBuf: ByteArray,
        outRegions: MutableList<DaRegionMetadata>
    ): String? = try {
        val bb = ByteBuffer.wrap(previewBuf).order(ByteOrder.LITTLE_ENDIAN)
        val regionCount = if (previewBuf.size >= 0x6C) bb.getInt(0x68).coerceIn(0, 8) else 0
        if (regionCount > 0 && fileSize > HEADER_SIZE + V6_ENTRY_HEADER_SIZE) {
            resolver.openInputStream(uri)?.use { stream ->
                skipExact(stream, HEADER_SIZE.toLong())
                for (i in 0 until regionCount) {
                    val rec = readUpTo(stream, V6_ENTRY_HEADER_SIZE)
                    if (rec.size < 0x20) break
                    val rb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
                    val offset = rb.getInt(0x08).toLong() and 0xFFFFFFFFL
                    val len = rb.getInt(0x0C).toLong() and 0xFFFFFFFFL
                    val loadAddr = rb.getInt(0x10).toLong() and 0xFFFFFFFFL
                    val sigLen = rb.getInt(0x14).toLong() and 0xFFFFFFFFL
                    val flags = rb.getInt(0x18)
                    val validBounds = offset > 0L && len > 0L && (fileSize <= 0L || offset + len <= fileSize)
                    if (validBounds) {
                        outRegions.add(
                            DaRegionMetadata(
                                stageName = when (i) {
                                    0 -> "DA1"
                                    1 -> "DA2"
                                    else -> "Region #$i"
                                },
                                offset = offset,
                                length = len,
                                loadAddress = loadAddr,
                                sigLength = sigLen,
                                flags = flags
                            )
                        )
                    }
                }
            }
        }
        null
    } catch (_: Exception) {
        "MTK_DA_v6 header region table looks vendor-custom; verify DA1/DA2 offsets manually."
    }

    fun readSlice(
        resolver: ContentResolver,
        uri: Uri,
        offset: Long,
        length: Int
    ): Result<ByteArray> = try {
        require(offset >= 0L) { "Offset must be >= 0." }
        require(length in 1..64 * 1024 * 1024) { "Slice length out of safe bounds (1B..64MiB)." }
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            skipExact(stream, offset)
            val buf = ByteArray(length)
            var got = 0
            while (got < length) {
                val n = stream.read(buf, got, length - got)
                if (n < 0) break
                got += n
            }
            if (got == 0) throw IOException("No bytes read at offset $offset.")
            if (got < length) buf.copyOf(got) else buf
        } ?: throw IOException("Unable to open DA stream.")
        Result.success(bytes)
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun readAllLimited(
        resolver: ContentResolver,
        uri: Uri,
        maxBytes: Int = 8 * 1024 * 1024
    ): Result<ByteArray> = try {
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val tmp = ByteArray(8192)
            var total = 0
            while (true) {
                val n = stream.read(tmp)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw IOException("File exceeds safe memory limit (${maxBytes / (1024 * 1024)} MiB).")
                }
                out.write(tmp, 0, n)
            }
            out.toByteArray()
        } ?: throw IOException("Unable to open stream.")
        Result.success(bytes)
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun readUpTo(stream: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var got = 0
        while (got < count) {
            val n = stream.read(buf, got, count - got)
            if (n < 0) break
            got += n
        }
        return if (got < count) buf.copyOf(got) else buf
    }

    private fun skipExact(stream: InputStream, bytes: Long) {
        var remaining = bytes
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n < 0) break
                remaining -= n
            }
        }
    }
}
