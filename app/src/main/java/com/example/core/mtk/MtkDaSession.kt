package com.example.core.mtk

import com.example.core.model.CancellationToken
import com.example.core.transfer.TransferProgressSnapshot
import java.io.File
import java.util.Locale

enum class DaProtocolType(val label: String) {
    V5_XFLASH("V5 XFlash"),
    V6_XML("V6 XML"),
    LEGACY_MTK("Legacy MTK")
}

data class DaDeviceStorageInfo(
    val storageType: String = "Unknown",
    val sectorSizeBytes: Long = 0L,
    val totalCapacityBytes: Long = 0L,
    val packetLengthBytes: Long = 0L,
    val ramSizeBytes: Long = 0L,
    val daVersion: String = "Unknown",
    val chipIdHex: String = "",
    val rawSummary: String = "",
    val storageInfo: MtkStorageInfo? = null
)

data class DaSessionCapabilities(
    val protocolType: DaProtocolType,
    val missingCommands: List<String>,
    val supportsRead: Boolean,
    val supportsWrite: Boolean,
    val supportsErase: Boolean,
    val supportsBootTo: Boolean,
    val supportsSla: Boolean,
    val supportsEmiInit: Boolean
)

/**
 * Shared Data-Safe Guard for all DA partition operations (V5 XFlash & V6 XML).
 * Hard-locked partitions require explicit typed-name confirmation in UI.
 */
object DaSafetyGuard {
    val HARD_LOCKED_PARTITIONS: Set<String> = setOf(
        "userdata",
        "metadata",
        "preloader",
        "preloader_a",
        "preloader_b",
        "preloader_raw",
        "persist",
        "md_udc",
        "nvram",
        "nvdata",
        "seccfg"
    )

    fun isProtected(partition: String): Boolean {
        val norm = partition.trim().lowercase(Locale.US)
        return norm in HARD_LOCKED_PARTITIONS || norm.startsWith("preloader")
    }
}

/**
 * Unified DA session contract implemented by both [XFlashV5Engine] and [XmlV6Engine].
 * Callers must execute mutating methods inside the shared `activeJob` mutex.
 */
interface MtkDaSession {
    val protocolType: DaProtocolType
    val capabilities: DaSessionCapabilities

    suspend fun sync(token: CancellationToken): MtkResult<Unit>

    suspend fun queryDeviceInfo(token: CancellationToken): MtkResult<DaDeviceStorageInfo>

    suspend fun sendEmi(emiBytes: ByteArray, token: CancellationToken): MtkResult<Unit>

    suspend fun readPartition(
        partition: String,
        outputFile: File,
        expectedBytes: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit = {}
    ): MtkResult<Long>

    suspend fun writePartition(
        partition: String,
        inputFile: File,
        inputBytes: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit = {}
    ): MtkResult<Unit>

    suspend fun erasePartition(
        partition: String,
        token: CancellationToken
    ): MtkResult<Unit>

    suspend fun readBootControl(token: CancellationToken): MtkResult<String>

    suspend fun rebootOrShutdown(
        reboot: Boolean,
        token: CancellationToken
    ): MtkResult<Unit>

    suspend fun closeSession()
}
