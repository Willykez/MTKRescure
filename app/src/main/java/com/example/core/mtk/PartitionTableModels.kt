package com.example.core.mtk

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class PartitionTableFormat(val label: String) {
    GPT("GPT (GUID Partition Table)"),
    MBR("MBR (Master Boot Record)"),
    MBR_EBR("MBR + EBR Chain"),
    PMT("MediaTek PMT"),
    BPI("MediaTek BPI (Stub)"),
    UNKNOWN("Unknown / Unsupported")
}

enum class PartitionRiskTier(val label: String) {
    GREEN("Standard"),
    YELLOW("Caution"),
    RED("Hard-Locked")
}

data class ParsedPartitionEntry(
    val index: Int,
    val name: String,
    val startLba: Long,
    val endLba: Long,
    val sectorSizeBytes: Long,
    val typeGuidOrId: String = "",
    val uniqueGuid: String = "",
    val attributes: Long = 0L,
    val isLogical: Boolean = false,
    val riskTier: PartitionRiskTier = PartitionRiskTier.GREEN,
    val sourceTable: String = ""
) {
    val sectorCount: Long
        get() = if (endLba >= startLba) (endLba - startLba + 1L) else 0L

    val byteOffset: Long
        get() = if (startLba >= 0L && sectorSizeBytes > 0L) startLba * sectorSizeBytes else 0L

    val byteLength: Long
        get() = if (sectorCount > 0L && sectorSizeBytes > 0L) sectorCount * sectorSizeBytes else 0L
}

data class PartitionTableReport(
    val sourceLabel: String,
    val format: PartitionTableFormat,
    val sectorSizeBytes: Long,
    val headerCrcValid: Boolean? = null,
    val entriesCrcValid: Boolean? = null,
    val diskGuid: String = "",
    val partitions: List<ParsedPartitionEntry> = emptyList(),
    val warnings: List<String> = emptyList(),
    val unsupportedReason: String? = null
) {
    val redCount: Int get() = partitions.count { it.riskTier == PartitionRiskTier.RED }
    val yellowCount: Int get() = partitions.count { it.riskTier == PartitionRiskTier.YELLOW }

    fun toCsv(): String = buildString {
        appendLine("index,name,start_lba,end_lba,size_bytes,risk_tier,type_id,unique_guid,logical,source")
        partitions.forEach { p ->
            appendLine(
                listOf(
                    p.index.toString(),
                    csvEscape(p.name),
                    p.startLba.toString(),
                    p.endLba.toString(),
                    p.byteLength.toString(),
                    p.riskTier.name,
                    csvEscape(p.typeGuidOrId),
                    csvEscape(p.uniqueGuid),
                    p.isLogical.toString(),
                    csvEscape(p.sourceTable)
                ).joinToString(",")
            )
        }
    }

    fun toJson(): String {
        val arr = JSONArray()
        partitions.forEach { p ->
            arr.put(
                JSONObject()
                    .put("index", p.index)
                    .put("name", p.name)
                    .put("startLba", p.startLba)
                    .put("endLba", p.endLba)
                    .put("sectorSizeBytes", p.sectorSizeBytes)
                    .put("byteOffset", p.byteOffset)
                    .put("byteLength", p.byteLength)
                    .put("riskTier", p.riskTier.name)
                    .put("typeGuidOrId", p.typeGuidOrId)
                    .put("uniqueGuid", p.uniqueGuid)
                    .put("attributes", String.format(Locale.US, "0x%016X", p.attributes))
                    .put("isLogical", p.isLogical)
                    .put("sourceTable", p.sourceTable)
            )
        }
        return JSONObject()
            .put("source", sourceLabel)
            .put("format", format.name)
            .put("sectorSizeBytes", sectorSizeBytes)
            .put("headerCrcValid", headerCrcValid ?: JSONObject.NULL)
            .put("entriesCrcValid", entriesCrcValid ?: JSONObject.NULL)
            .put("diskGuid", diskGuid)
            .put("warnings", JSONArray(warnings))
            .put("unsupportedReason", unsupportedReason ?: JSONObject.NULL)
            .put("partitions", arr)
            .toString(2)
    }

    fun toReadableText(): String = buildString {
        appendLine("Format: ${format.label} (sector=${sectorSizeBytes}B)")
        appendLine("Source: $sourceLabel")
        if (diskGuid.isNotBlank()) appendLine("Disk GUID: $diskGuid")
        if (headerCrcValid != null || entriesCrcValid != null) {
            appendLine("CRC32: header=${headerCrcValid ?: "n/a"}, entries=${entriesCrcValid ?: "n/a"}")
        }
        unsupportedReason?.let { appendLine("Note: $it") }
        warnings.forEach { appendLine("WARN: $it") }
        appendLine("Partitions (${partitions.size}, hard-locked=${redCount}):")
        partitions.forEach { p ->
            appendLine(
                String.format(
                    Locale.US,
                    "  #%02d %-20s LBA %d..%d (%s) [%s]",
                    p.index,
                    p.name,
                    p.startLba,
                    p.endLba,
                    formatBytes(p.byteLength),
                    p.riskTier.label
                )
            )
        }
    }

    private fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' }) "\"${value.replace("\"", "\"\"")}\"" else value

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kib = 1024.0
        val mib = kib * 1024.0
        val gib = mib * 1024.0
        return when {
            bytes >= gib -> String.format(Locale.US, "%.2f GiB", bytes / gib)
            bytes >= mib -> String.format(Locale.US, "%.1f MiB", bytes / mib)
            bytes >= kib -> String.format(Locale.US, "%.1f KiB", bytes / kib)
            else -> "$bytes B"
        }
    }
}

data class PmtLayoutConfig(
    val signatureHex: String = "50547633", // "PTv3"
    val entrySizeBytes: Int = 96,
    val nameLengthBytes: Int = 64,
    val startOffsetFieldOffset: Int = 64,
    val sizeFieldOffset: Int = 72,
    val maxEntries: Int = 128
)
