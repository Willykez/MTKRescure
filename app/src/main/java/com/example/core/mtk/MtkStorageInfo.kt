package com.example.core.mtk

import java.util.Locale

/**
 * Unified MediaTek storage classification mirroring `storage.py` constants.
 */
enum class MtkStorageKind(val label: String, val hwCode: Int) {
    NOR("NOR", 0),
    NAND("NAND", 1),
    EMMC("eMMC", 2),
    SDMMC("SD/MMC", 3),
    UFS("UFS", 4),
    UNKNOWN("Unknown", -1);

    companion object {
        fun fromHwStorageType(code: Int): MtkStorageKind = entries.firstOrNull { it.hwCode == code } ?: UNKNOWN

        fun fromDaStorageCode(code: Int): MtkStorageKind = when (code) {
            0x01 -> EMMC
            0x02 -> SDMMC
            in 0x10..0x15 -> NAND
            in 0x20..0x22 -> NOR
            0x30 -> UFS
            else -> UNKNOWN
        }

        fun fromName(name: String?): MtkStorageKind {
            val norm = name?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                norm.contains("ufs") -> UFS
                norm.contains("emmc") -> EMMC
                norm.contains("nand") -> NAND
                norm.contains("nor") -> NOR
                norm.contains("sd") -> SDMMC
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Shared storage geometry report used by V5 XFlash, V6 XML, and Legacy DA sessions.
 * All sizes and offsets are strictly `Long` to support >4 GiB UFS/eMMC LUNs safely.
 */
data class MtkStorageInfo(
    val kind: MtkStorageKind = MtkStorageKind.UNKNOWN,
    val blockSizeBytes: Long = 0L,
    val pageSizeBytes: Long = 0L,
    val spareSizeBytes: Long = 0L,
    val boot1SizeBytes: Long = 0L,
    val boot2SizeBytes: Long = 0L,
    val rpmbSizeBytes: Long = 0L,
    val userSizeBytes: Long = 0L,
    val gp1SizeBytes: Long = 0L,
    val gp2SizeBytes: Long = 0L,
    val gp3SizeBytes: Long = 0L,
    val gp4SizeBytes: Long = 0L,
    val lu0SizeBytes: Long = 0L,
    val lu1SizeBytes: Long = 0L,
    val lu2SizeBytes: Long = 0L,
    val lu3SizeBytes: Long = 0L,
    val nandTotalSizeBytes: Long = 0L,
    val nandAvailableSizeBytes: Long = 0L,
    val nandIdHex: String = "",
    val norAvailableSizeBytes: Long = 0L,
    val cidHex: String = "",
    val fwVersion: String = "",
    val serialHex: String = "",
    val rawPayloadBytes: Int = 0
) {
    val primaryCapacityBytes: Long
        get() = when (kind) {
            MtkStorageKind.EMMC, MtkStorageKind.SDMMC ->
                maxOf(userSizeBytes, gp1SizeBytes, gp2SizeBytes, gp3SizeBytes, gp4SizeBytes)
            MtkStorageKind.UFS ->
                maxOf(lu0SizeBytes, lu1SizeBytes, lu2SizeBytes, lu3SizeBytes)
            MtkStorageKind.NAND ->
                if (nandTotalSizeBytes > 0L) nandTotalSizeBytes else nandAvailableSizeBytes
            MtkStorageKind.NOR -> norAvailableSizeBytes
            MtkStorageKind.UNKNOWN ->
                maxOf(userSizeBytes, lu2SizeBytes, lu0SizeBytes, nandTotalSizeBytes, norAvailableSizeBytes)
        }

    fun formatSummary(): String = buildString {
        append(kind.label)
        if (blockSizeBytes > 0L) append(" | sector=${blockSizeBytes}B")
        val cap = primaryCapacityBytes
        if (cap > 0L) append(" | cap=${formatStorageBytes(cap)}")
        if (boot1SizeBytes > 0L || boot2SizeBytes > 0L) {
            append(" | boot1=${formatStorageBytes(boot1SizeBytes)} boot2=${formatStorageBytes(boot2SizeBytes)}")
        }
        if (rpmbSizeBytes > 0L) append(" | rpmb=${formatStorageBytes(rpmbSizeBytes)}")
        if (kind == MtkStorageKind.UFS && (lu0SizeBytes > 0L || lu2SizeBytes > 0L)) {
            append(" | LU0=${formatStorageBytes(lu0SizeBytes)} LU1=${formatStorageBytes(lu1SizeBytes)} LU2=${formatStorageBytes(lu2SizeBytes)} LU3=${formatStorageBytes(lu3SizeBytes)}")
        }
        if (fwVersion.isNotBlank()) append(" | fw=$fwVersion")
    }

    companion object {
        const val EMMC_PART_BOOT1 = 1
        const val EMMC_PART_BOOT2 = 2
        const val EMMC_PART_RPMB = 3
        const val EMMC_PART_GP1 = 4
        const val EMMC_PART_GP2 = 5
        const val EMMC_PART_GP3 = 6
        const val EMMC_PART_GP4 = 7
        const val EMMC_PART_USER = 8

        const val UFS_PART_BOOT1 = 1
        const val UFS_PART_BOOT2 = 2
        const val UFS_PART_USER = 3
        const val UFS_PART_RPMB = 4

        fun resolvePartLabel(kind: MtkStorageKind, partType: String?, xmlMode: Boolean): String {
            val norm = partType?.trim()?.lowercase(Locale.US).orEmpty().ifEmpty { "user" }
            return when (kind) {
                MtkStorageKind.UFS -> if (xmlMode) {
                    when (norm) {
                        "boot1", "lu0" -> "UFS-LUA0"
                        "boot2", "lu1" -> "UFS-LUA1"
                        "user", "lu2" -> "UFS-LUA2"
                        "rpmb", "lu3" -> "UFS-LUA3"
                        else -> norm.uppercase(Locale.US)
                    }
                } else norm.uppercase(Locale.US)
                MtkStorageKind.NAND -> if (xmlMode) "NAND-WHOLE" else "NAND-USER"
                MtkStorageKind.NOR -> if (xmlMode) "NOR-WHOLE" else "NOR-USER"
                else -> if (xmlMode) "EMMC-${norm.uppercase(Locale.US)}" else "EMMC-${norm.uppercase(Locale.US)}"
            }
        }

        private fun formatStorageBytes(bytes: Long): String {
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
}
