package com.example.core.mtk

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Locale
import java.util.zip.CRC32

/**
 * Pure-Kotlin streaming parser for GPT (512B/4096B + CRC32), MBR/EBR chains (with loop guard),
 * MediaTek PMT (configurable signature/layout), and BPI format detection.
 * Uses `FileChannel` with `Long` offsets so multi-gigabyte images never load into heap.
 */
object PartitionTableParser {
    private const val GPT_SIGNATURE = "EFI PART"
    private const val MAX_EBR_CHAIN_DEPTH = 64
    private const val MAX_GPT_ENTRIES = 1024

    private val YELLOW_PARTITIONS = setOf(
        "boot", "boot_a", "boot_b", "init_boot", "init_boot_a", "init_boot_b",
        "vendor_boot", "vendor_boot_a", "vendor_boot_b", "recovery", "recovery_a", "recovery_b",
        "vbmeta", "vbmeta_a", "vbmeta_b", "vbmeta_system", "vbmeta_vendor",
        "dtbo", "dtbo_a", "dtbo_b", "lk", "lk_a", "lk_b", "super"
    )

    private val PMT_SIGNATURES = listOf(
        byteArrayOf(0x50, 0x54, 0x76, 0x33), // PTv3
        byteArrayOf(0x50, 0x54, 0x76, 0x31), // PTv1
        byteArrayOf(0x4D, 0x50, 0x54, 0x33)  // MPT3
    )

    private val BPI_MAGIC = "MTK_BPI".toByteArray(Charsets.US_ASCII)

    fun parseFile(file: File, pmtConfig: PmtLayoutConfig = PmtLayoutConfig()): PartitionTableReport {
        if (!file.exists() || !file.canRead()) {
            return PartitionTableReport(
                sourceLabel = file.name,
                format = PartitionTableFormat.UNKNOWN,
                sectorSizeBytes = 512L,
                unsupportedReason = "File does not exist or cannot be read."
            )
        }
        return RandomAccessFile(file, "r").use { raf ->
            parseChannel(raf.channel, raf.length(), file.name, pmtConfig)
        }
    }

    fun parseChannel(
        channel: FileChannel,
        totalBytes: Long,
        sourceLabel: String,
        pmtConfig: PmtLayoutConfig = PmtLayoutConfig()
    ): PartitionTableReport {
        val warnings = mutableListOf<String>()
        // 1. Try GPT at both 512B and 4096B sector sizes (LBA 1)
        for (sectorSize in listOf(512L, 4096L)) {
            if (totalBytes >= sectorSize * 2L) {
                val hdrBytes = readRange(channel, sectorSize, minOf(sectorSize, 512L).toInt())
                if (hdrBytes.size >= 92 && String(hdrBytes, 0, 8, Charsets.US_ASCII) == GPT_SIGNATURE) {
                    return parseGpt(channel, totalBytes, sourceLabel, sectorSize, hdrBytes, warnings)
                }
            }
        }

        // 2. Check for BPI stub
        val head = readRange(channel, 0L, minOf(totalBytes, 4096L).toInt().coerceAtLeast(0))
        if (containsBytes(head, BPI_MAGIC)) {
            return PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.BPI,
                sectorSizeBytes = 512L,
                unsupportedReason = "MediaTek BPI container detected (stub detector only). Export scatter/GPT table for full partition map."
            )
        }

        // 3. Check for PMT signature
        val pmtHit = findPmtOffset(head, pmtConfig)
        if (pmtHit >= 0) {
            return parsePmt(channel, totalBytes, sourceLabel, pmtHit.toLong(), pmtConfig)
        }

        // 4. Fallback to MBR + chained EBR
        if (head.size >= 512 && isMbrSignature(head)) {
            return parseMbrAndEbr(channel, totalBytes, sourceLabel, head, warnings)
        }

        return PartitionTableReport(
            sourceLabel = sourceLabel,
            format = PartitionTableFormat.UNKNOWN,
            sectorSizeBytes = 512L,
            unsupportedReason = "No valid GPT ('EFI PART'), MBR/EBR (0x55AA), PMT, or BPI header found."
        )
    }

    fun parseBytes(bytes: ByteArray, sourceLabel: String = "buffer", pmtConfig: PmtLayoutConfig = PmtLayoutConfig()): PartitionTableReport {
        val temp = File.createTempFile("mtkrescue_pt_", ".bin")
        return try {
            temp.writeBytes(bytes)
            parseFile(temp, pmtConfig).copy(sourceLabel = sourceLabel)
        } finally {
            temp.delete()
        }
    }

    fun classifyRisk(partitionName: String): PartitionRiskTier {
        val norm = partitionName.trim().lowercase(Locale.US)
        return when {
            DaSafetyGuard.isProtected(norm) -> PartitionRiskTier.RED
            norm in YELLOW_PARTITIONS -> PartitionRiskTier.YELLOW
            else -> PartitionRiskTier.GREEN
        }
    }

    private fun parseGpt(
        channel: FileChannel,
        totalBytes: Long,
        sourceLabel: String,
        sectorSize: Long,
        hdrBytes: ByteArray,
        warnings: MutableList<String>
    ): PartitionTableReport {
        val bb = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = bb.getInt(12)
        val storedHeaderCrc = bb.getInt(16).toLong() and 0xFFFFFFFFL
        val entriesLba = bb.getLong(72)
        val entryCountRaw = bb.getInt(80)
        val entrySize = bb.getInt(84)
        val storedEntriesCrc = bb.getInt(88).toLong() and 0xFFFFFFFFL
        val diskGuid = formatGuid(hdrBytes, 56)

        val headerCrcValid = if (headerSize in 92..hdrBytes.size) {
            val copy = hdrBytes.copyOfRange(0, headerSize)
            copy[16] = 0; copy[17] = 0; copy[18] = 0; copy[19] = 0
            crc32(copy) == storedHeaderCrc
        } else {
            warnings.add("GPT headerSize ($headerSize) out of bounds; CRC skipped.")
            null
        }
        if (headerCrcValid == false) warnings.add("GPT header CRC32 mismatch.")

        val entryCount = entryCountRaw.coerceIn(0, MAX_GPT_ENTRIES)
        if (entryCountRaw > MAX_GPT_ENTRIES) {
            warnings.add("GPT reports $entryCountRaw entries; capped at $MAX_GPT_ENTRIES.")
        }
        if (entrySize < 128 || entrySize > 1024) {
            return PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.GPT,
                sectorSizeBytes = sectorSize,
                headerCrcValid = headerCrcValid,
                diskGuid = diskGuid,
                warnings = warnings,
                unsupportedReason = "Invalid GPT partition entry size ($entrySize bytes)."
            )
        }

        val tableOffset = if (entriesLba > 0L) entriesLba * sectorSize else 2L * sectorSize
        val tableLenLong = entryCount.toLong() * entrySize.toLong()
        if (tableOffset < 0L || tableOffset >= totalBytes) {
            return PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.GPT,
                sectorSizeBytes = sectorSize,
                headerCrcValid = headerCrcValid,
                diskGuid = diskGuid,
                warnings = warnings,
                unsupportedReason = "GPT entry array LBA ($entriesLba) lies outside file bounds."
            )
        }

        val readableLen = minOf(tableLenLong, totalBytes - tableOffset).toInt()
        val arrayBytes = readRange(channel, tableOffset, readableLen)
        val entriesCrcValid = if (readableLen.toLong() == tableLenLong) {
            crc32(arrayBytes) == storedEntriesCrc
        } else {
            warnings.add("GPT entry array truncated ($readableLen of $tableLenLong bytes).")
            null
        }
        if (entriesCrcValid == false) warnings.add("GPT partition array CRC32 mismatch.")

        val entries = mutableListOf<ParsedPartitionEntry>()
        val countAvailable = arrayBytes.size / entrySize
        for (i in 0 until countAvailable) {
            val base = i * entrySize
            val typeBytes = arrayBytes.copyOfRange(base, base + 16)
            if (typeBytes.all { it == 0.toByte() }) continue
            val eb = ByteBuffer.wrap(arrayBytes, base, entrySize).slice().order(ByteOrder.LITTLE_ENDIAN)
            val startLba = eb.getLong(32)
            val endLba = eb.getLong(40)
            val attrs = eb.getLong(48)
            val rawName = arrayBytes.copyOfRange(base + 56, minOf(base + 128, base + entrySize))
            val name = decodeUtf16LeNullTerminated(rawName).ifBlank { "part_$i" }
            entries.add(
                ParsedPartitionEntry(
                    index = entries.size + 1,
                    name = name,
                    startLba = startLba,
                    endLba = endLba,
                    sectorSizeBytes = sectorSize,
                    typeGuidOrId = formatGuid(arrayBytes, base),
                    uniqueGuid = formatGuid(arrayBytes, base + 16),
                    attributes = attrs,
                    isLogical = false,
                    riskTier = classifyRisk(name),
                    sourceTable = "GPT"
                )
            )
        }

        // Check protective MBR note
        val mbr = readRange(channel, 0L, 512)
        if (mbr.size >= 512 && isMbrSignature(mbr)) {
            val firstType = mbr[446 + 4].toInt() and 0xFF
            if (firstType != 0xEE) {
                warnings.add("MBR slot 0 type is 0x%02X (expected protective 0xEE).".format(Locale.US, firstType))
            }
        }

        return PartitionTableReport(
            sourceLabel = sourceLabel,
            format = PartitionTableFormat.GPT,
            sectorSizeBytes = sectorSize,
            headerCrcValid = headerCrcValid,
            entriesCrcValid = entriesCrcValid,
            diskGuid = diskGuid,
            partitions = entries,
            warnings = warnings
        )
    }

    private fun parseMbrAndEbr(
        channel: FileChannel,
        totalBytes: Long,
        sourceLabel: String,
        mbr: ByteArray,
        warnings: MutableList<String>
    ): PartitionTableReport {
        val entries = mutableListOf<ParsedPartitionEntry>()
        var hasExtended = false
        var extendedBaseLba = 0L

        for (slot in 0 until 4) {
            val off = 446 + slot * 16
            val type = mbr[off + 4].toInt() and 0xFF
            if (type == 0) continue
            val bb = ByteBuffer.wrap(mbr, off, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
            val startLba = bb.getInt(8).toLong() and 0xFFFFFFFFL
            val sectorCount = bb.getInt(12).toLong() and 0xFFFFFFFFL
            if (type == 0x05 || type == 0x0F || type == 0x85) {
                hasExtended = true
                if (extendedBaseLba == 0L) extendedBaseLba = startLba
            }
            if (sectorCount > 0L) {
                val label = if (type == 0x05 || type == 0x0F || type == 0x85) "extended_$slot" else "mbr_p${slot + 1}"
                entries.add(
                    ParsedPartitionEntry(
                        index = entries.size + 1,
                        name = label,
                        startLba = startLba,
                        endLba = startLba + sectorCount - 1L,
                        sectorSizeBytes = 512L,
                        typeGuidOrId = String.format(Locale.US, "0x%02X", type),
                        isLogical = false,
                        riskTier = classifyRisk(label),
                        sourceTable = "MBR"
                    )
                )
            }
        }

        // Follow EBR chain with strict loop guard
        var usedEbr = false
        if (hasExtended && extendedBaseLba > 0L) {
            val visitedOffsets = mutableSetOf<Long>()
            var currentEbrLba = extendedBaseLba
            var depth = 0
            while (currentEbrLba > 0L && depth < MAX_EBR_CHAIN_DEPTH) {
                if (!visitedOffsets.add(currentEbrLba)) {
                    warnings.add("EBR chain loop detected at LBA $currentEbrLba — aborted chain walk safely.")
                    break
                }
                val ebrByteOffset = currentEbrLba * 512L
                if (ebrByteOffset + 512L > totalBytes) {
                    warnings.add("EBR at LBA $currentEbrLba lies outside file bounds.")
                    break
                }
                val ebr = readRange(channel, ebrByteOffset, 512)
                if (ebr.size < 512 || !isMbrSignature(ebr)) break
                usedEbr = true

                // Entry 0: logical partition relative to current EBR
                val e0 = ByteBuffer.wrap(ebr, 446, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
                val type0 = ebr[446 + 4].toInt() and 0xFF
                val relStart0 = e0.getInt(8).toLong() and 0xFFFFFFFFL
                val count0 = e0.getInt(12).toLong() and 0xFFFFFFFFL
                if (type0 != 0 && count0 > 0L) {
                    val absStart = currentEbrLba + relStart0
                    val name = "logical_${depth + 1}"
                    entries.add(
                        ParsedPartitionEntry(
                            index = entries.size + 1,
                            name = name,
                            startLba = absStart,
                            endLba = absStart + count0 - 1L,
                            sectorSizeBytes = 512L,
                            typeGuidOrId = String.format(Locale.US, "0x%02X", type0),
                            isLogical = true,
                            riskTier = classifyRisk(name),
                            sourceTable = "EBR"
                        )
                    )
                }

                // Entry 1: link to next EBR relative to extended partition base
                val e1 = ByteBuffer.wrap(ebr, 446 + 16, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
                val type1 = ebr[446 + 16 + 4].toInt() and 0xFF
                val relNext = e1.getInt(8).toLong() and 0xFFFFFFFFL
                if (type1 == 0 || relNext == 0L) break
                currentEbrLba = extendedBaseLba + relNext
                depth++
            }
            if (depth >= MAX_EBR_CHAIN_DEPTH) {
                warnings.add("EBR chain exceeded max depth ($MAX_EBR_CHAIN_DEPTH); truncated safely.")
            }
        }

        return PartitionTableReport(
            sourceLabel = sourceLabel,
            format = if (usedEbr) PartitionTableFormat.MBR_EBR else PartitionTableFormat.MBR,
            sectorSizeBytes = 512L,
            partitions = entries,
            warnings = warnings
        )
    }

    private fun parsePmt(
        channel: FileChannel,
        totalBytes: Long,
        sourceLabel: String,
        sigOffset: Long,
        config: PmtLayoutConfig
    ): PartitionTableReport {
        val entriesOffset = sigOffset + 8L
        val recordSize = config.entrySizeBytes
        if (recordSize < 32 || config.startOffsetFieldOffset + 8 > recordSize || config.sizeFieldOffset + 8 > recordSize) {
            return PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.PMT,
                sectorSizeBytes = 512L,
                unsupportedReason = "Unsupported PMT variant: invalid PmtLayoutConfig bounds."
            )
        }
        val readable = minOf(totalBytes - entriesOffset, recordSize.toLong() * config.maxEntries.toLong()).toInt()
        if (readable < recordSize) {
            return PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.PMT,
                sectorSizeBytes = 512L,
                unsupportedReason = "Unsupported PMT variant: table truncated or non-standard header."
            )
        }
        val buf = readRange(channel, entriesOffset, readable)
        val entries = mutableListOf<ParsedPartitionEntry>()
        val count = buf.size / recordSize
        for (i in 0 until count) {
            val base = i * recordSize
            val nameBytes = buf.copyOfRange(base, base + minOf(config.nameLengthBytes, recordSize))
            val name = nameBytes.takeWhile { it.toInt() in 0x20..0x7E }.toByteArray().toString(Charsets.US_ASCII).trim()
            if (name.isEmpty()) break
            val eb = ByteBuffer.wrap(buf, base, recordSize).slice().order(ByteOrder.LITTLE_ENDIAN)
            val startOff = eb.getLong(config.startOffsetFieldOffset)
            val partSize = eb.getLong(config.sizeFieldOffset)
            if (partSize <= 0L || startOff < 0L) continue
            val startLba = startOff / 512L
            val endLba = ((startOff + partSize - 1L) / 512L).coerceAtLeast(startLba)
            entries.add(
                ParsedPartitionEntry(
                    index = entries.size + 1,
                    name = name,
                    startLba = startLba,
                    endLba = endLba,
                    sectorSizeBytes = 512L,
                    typeGuidOrId = "PMT",
                    riskTier = classifyRisk(name),
                    sourceTable = "PMT"
                )
            )
        }
        return if (entries.isEmpty()) {
            PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.PMT,
                sectorSizeBytes = 512L,
                unsupportedReason = "Unsupported PMT variant: signature found at offset $sigOffset, but no readable partition entries matched layout."
            )
        } else {
            PartitionTableReport(
                sourceLabel = sourceLabel,
                format = PartitionTableFormat.PMT,
                sectorSizeBytes = 512L,
                partitions = entries,
                warnings = listOf("PMT parsed using configurable layout (${recordSize}B entries).")
            )
        }
    }

    private fun findPmtOffset(head: ByteArray, config: PmtLayoutConfig): Int {
        val customSig = hexToBytesOrNull(config.signatureHex)
        val candidates = buildList {
            if (customSig != null && customSig.isNotEmpty()) add(customSig)
            addAll(PMT_SIGNATURES)
        }
        for (sig in candidates) {
            val idx = indexOfBytes(head, sig)
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun hexToBytesOrNull(hex: String): ByteArray? {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return runCatching {
            ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean = indexOfBytes(haystack, needle) >= 0

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        for (i in 0..haystack.size - needle.size) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
        }
        return -1
    }

    private fun isMbrSignature(sector: ByteArray): Boolean =
        sector.size >= 512 && (sector[510].toInt() and 0xFF) == 0x55 && (sector[511].toInt() and 0xFF) == 0xAA

    private fun readRange(channel: FileChannel, offset: Long, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buf = ByteBuffer.allocate(length)
        var pos = offset
        while (buf.hasRemaining()) {
            val n = channel.read(buf, pos)
            if (n <= 0) break
            pos += n
        }
        return buf.array().copyOf(buf.position())
    }

    private fun crc32(bytes: ByteArray): Long {
        val c = CRC32()
        c.update(bytes)
        return c.value
    }

    private fun decodeUtf16LeNullTerminated(bytes: ByteArray): String {
        val usable = bytes.size - (bytes.size % 2)
        var end = usable
        for (i in 0 until usable step 2) {
            if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) {
                end = i
                break
            }
        }
        return String(bytes, 0, end, Charsets.UTF_16LE).trim()
    }

    private fun formatGuid(data: ByteArray, offset: Int): String {
        if (offset + 16 > data.size) return ""
        val bb = ByteBuffer.wrap(data, offset, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
        val d1 = bb.int
        val d2 = bb.short.toInt() and 0xFFFF
        val d3 = bb.short.toInt() and 0xFFFF
        val tail = data.copyOfRange(offset + 8, offset + 16)
        return String.format(
            Locale.US,
            "%08X-%04X-%04X-%02X%02X-%02X%02X%02X%02X%02X%02X",
            d1, d2, d3,
            tail[0], tail[1], tail[2], tail[3], tail[4], tail[5], tail[6], tail[7]
        )
    }
}
