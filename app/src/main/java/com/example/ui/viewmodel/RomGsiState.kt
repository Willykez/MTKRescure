package com.example.ui.viewmodel

import android.net.Uri
import com.example.core.fastboot.AvbHeaderInfo
import com.example.core.fastboot.SparseImageInfo
import com.example.core.fastboot.TransferProgress
import com.example.core.rom.GsiVariantInfo
import com.example.core.rom.InstallPlan
import com.example.core.rom.LogicalPartitionResizeOption
import com.example.core.rom.RomFolderInspection
import com.example.core.rom.RomZipInspection

enum class FitCheckLevel {
    UNKNOWN,
    FITS_DIRECT,
    NEEDS_RESIZE,
    BLOCKED
}

data class GsiPreflightInfo(
    val checkedAtText: String = "",
    val product: String = "—",
    val unlocked: String = "—",
    val currentSlot: String = "—",
    val isUserspace: Boolean = false,
    val maxDownloadSizeBytes: Long = 0L,
    val superPartitionName: String = "super",
    val isSystemLogical: Boolean = false,
    val systemPartitionSizeBytes: Long = 0L,
    val productPartitionSizeBytes: Long = 0L,
    val vbmetaPartitionSizeBytes: Long = 0L,
    val fitLevel: FitCheckLevel = FitCheckLevel.UNKNOWN,
    val fitMessage: String = "Run Pre-Flight Check while connected in Fastboot/fastbootd.",
    val needsLogicalResize: Boolean = false,
    val shortfallBytes: Long = 0L
)

data class RomGsiUiState(
    val gsiFile: PickedFile? = null,
    val gsiVariant: GsiVariantInfo? = null,
    val gsiSparseInfo: SparseImageInfo? = null,
    val gsiExpandedSizeBytes: Long = 0L,
    val gsiSha256: String? = null,
    val gsiHashing: Boolean = false,
    val gsiDecompressing: Boolean = false,
    val gsiDecompressStatus: String? = null,
    val gsiDecompressedTempPath: String? = null,
    val targetSlot: String = "a",
    val preflight: GsiPreflightInfo = GsiPreflightInfo(),
    val preflightRunning: Boolean = false,
    val vbmetaFile: PickedFile? = null,
    val vbmetaAvbInfo: AvbHeaderInfo? = null,
    val disableVerity: Boolean = true,
    val disableVerification: Boolean = true,
    val logicalActions: List<LogicalPartitionResizeOption> = emptyList(),
    val cleanFlashWipe: Boolean = false,
    val romFolderInspection: RomFolderInspection? = null,
    val romFolderLoading: Boolean = false,
    val romFolderSelectedNames: Set<String> = emptySet(),
    val unlockRedFolderImages: Boolean = false,
    val romZipInspection: RomZipInspection? = null,
    val romZipUri: Uri? = null,
    val romZipLoading: Boolean = false,
    val reviewPlan: InstallPlan? = null,
    val executingPlan: InstallPlan? = null,
    val activePlanProgress: TransferProgress? = null,
    val errorNote: String? = null
)
