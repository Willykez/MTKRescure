package com.example.core.fastboot

import com.example.core.model.parseFlexibleLong
import java.util.Locale

/**
 * Structured result parsed from `fastboot getvar all` INFO/TEXT frames.
 */
data class FastbootGetvarResult(
    val vars: Map<String, String>,
    val isUserspace: Boolean,
    val slot: String,
    val unlocked: String,
    val maxDownloadSizeBytes: Long?,
    val discoveredPartitions: List<String>
)

/**
 * Pure-Kotlin parser for `getvar:all` frames.
 * Extracts mode hints (`is-userspace`), key telemetry metrics with safe `-` fallbacks,
 * and deduplicated partition names prioritizing common rescue targets first.
 */
object FastbootGetvarParser {

    private val PREFERRED_ORDER = listOf(
        "vendor_boot",
        "boot",
        "init_boot",
        "recovery",
        "vbmeta",
        "vbmeta_system",
        "vbmeta_vendor",
        "dtbo",
        "super",
        "system"
    )

    private val SKIPPED_PARTITIONS = setOf("userdata", "metadata", "cache", "frp", "misc")

    fun parse(infoLines: List<String>): FastbootGetvarResult {
        val vars = linkedMapOf<String, String>()
        for (rawLine in infoLines) {
            val cleaned = rawLine
                .removePrefix("(bootloader)")
                .trim()
            val idx = cleaned.lastIndexOf(':')
            if (idx > 0) {
                val key = cleaned.substring(0, idx).trim()
                val value = cleaned.substring(idx + 1).trim()
                if (key.isNotEmpty()) {
                    vars[key] = value
                }
            }
        }
        return fromMap(vars)
    }

    fun fromMap(vars: Map<String, String>): FastbootGetvarResult {
        val userspaceRaw = vars["is-userspace"]?.trim()?.lowercase(Locale.US)
        val isUserspace = userspaceRaw == "yes" || userspaceRaw == "true" || userspaceRaw == "1"

        val slotRaw = vars["current-slot"]?.trim()?.removePrefix("_").orEmpty()
        val slot = if (slotRaw.isNotEmpty()) "_$slotRaw" else "-"

        val unlockedRaw = vars["unlocked"]?.trim().orEmpty()
        val unlocked = if (unlockedRaw.isNotEmpty()) unlockedRaw else "-"

        val maxDl = vars["max-download-size"]?.trim()?.let { parseFlexibleLong(it) }

        val discovered = extractPartitions(vars)

        return FastbootGetvarResult(
            vars = vars,
            isUserspace = isUserspace,
            slot = slot,
            unlocked = unlocked,
            maxDownloadSizeBytes = maxDl,
            discoveredPartitions = discovered
        )
    }

    fun extractPartitions(vars: Map<String, String>): List<String> {
        val rawNames = linkedSetOf<String>()
        for (key in vars.keys) {
            val lower = key.lowercase(Locale.US)
            val extracted = when {
                lower.startsWith("partition-size:") -> key.substringAfter(':').trim()
                lower.startsWith("partition-type:") -> key.substringAfter(':').trim()
                lower.startsWith("has-slot:") -> key.substringAfter(':').trim()
                else -> ""
            }
            if (extracted.isNotEmpty()) {
                val base = extracted
                    .lowercase(Locale.US)
                    .removeSuffix("_a")
                    .removeSuffix("_b")
                if (base.isNotEmpty() && base !in SKIPPED_PARTITIONS) {
                    // Keep exact slotted name if reported by partition-size/type, else base
                    rawNames.add(extracted.lowercase(Locale.US))
                }
            }
        }

        if (rawNames.isEmpty()) return emptyList()

        return rawNames.sortedWith(
            compareBy(
                { name ->
                    val base = name.removeSuffix("_a").removeSuffix("_b")
                    val prefIdx = PREFERRED_ORDER.indexOf(base)
                    if (prefIdx >= 0) prefIdx else PREFERRED_ORDER.size
                },
                { it }
            )
        )
    }
}
