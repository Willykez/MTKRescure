package com.example.core.rom

import android.net.Uri
import com.example.core.fastboot.SparseSplitter
import com.example.core.model.formatByteSize
import com.example.core.state.JobForegroundRegistry

enum class InstallStepStatus {
    PENDING,
    RUNNING,
    DONE,
    SKIPPED,
    FAILED,
    CANCELLED
}

sealed interface InstallStepAction {
    data class PreflightCheck(val summary: String) : InstallStepAction
    data class PatchVbmeta(
        val targetPartition: String,
        val sourceUri: Uri,
        val sourceName: String,
        val sourceSizeBytes: Long,
        val disableVerity: Boolean,
        val disableVerification: Boolean
    ) : InstallStepAction

    data object RebootFastbootd : InstallStepAction
    data class DeleteLogicalPartition(val name: String) : InstallStepAction
    data class ResizeLogicalPartition(val name: String, val sizeBytes: Long) : InstallStepAction
    data class FlashImageChunked(
        val partition: String,
        val sourceUri: Uri,
        val sourceName: String,
        val sourceSizeBytes: Long,
        val estimatedChunks: Int
    ) : InstallStepAction

    data object WipeUserdataAndMetadata : InstallStepAction
    data class SummaryNote(val message: String) : InstallStepAction
}

data class InstallPlanStep(
    val id: String,
    val title: String,
    val commandPreview: String,
    val action: InstallStepAction,
    val warningNote: String? = null,
    val status: InstallStepStatus = InstallStepStatus.PENDING,
    val statusDetail: String? = null
)

data class InstallPlan(
    val title: String,
    val subtitle: String,
    val targetSlot: String,
    val totalEstimatedChunks: Int,
    val maxDownloadSizeBytes: Long,
    val cleanFlashWipe: Boolean,
    val untouchedCritical: List<String> = listOf("userdata", "metadata", "preloader", "persist", "nvram", "nvdata"),
    val steps: List<InstallPlanStep>
)

data class LogicalPartitionResizeOption(
    val name: String,
    val newSizeBytes: Long,
    val deleteInsteadOfResize: Boolean = false
)

/**
 * Deterministic, inspectable install plan builder for GSI and extracted Fastboot ROM folders.
 * Never mutates device state during build; every command is visible before execution.
 */
object InstallPlanEngine {

    fun buildGsiPlan(
        gsiUri: Uri,
        gsiName: String,
        gsiFileSize: Long,
        gsiExpandedSize: Long,
        targetSlot: String, // "a" or "b"
        maxDownloadSize: Long,
        isUserspaceFastbootd: Boolean,
        needsLogicalResize: Boolean,
        vbmetaSourceUri: Uri?,
        vbmetaSourceName: String?,
        vbmetaSourceSize: Long,
        disableVerity: Boolean,
        disableVerification: Boolean,
        logicalActions: List<LogicalPartitionResizeOption>,
        cleanFlashWipe: Boolean
    ): InstallPlan {
        val cleanSlot = targetSlot.trim().removePrefix("_").ifBlank { "a" }
        val systemTarget = "system_$cleanSlot"
        val vbmetaTarget = "vbmeta_$cleanSlot"
        val steps = mutableListOf<InstallPlanStep>()

        val gsiChunks = SparseSplitter.estimateChunkCount(gsiFileSize, maxDownloadSize)
        var totalChunks = gsiChunks

        steps.add(
            InstallPlanStep(
                id = "preflight",
                title = "Pre-Flight Check",
                commandPreview = "verify unlocked, slot=_$cleanSlot, max-dl=${formatByteSize(maxDownloadSize)}",
                action = InstallStepAction.PreflightCheck("Verify bootloader unlock and live Fastboot connection")
            )
        )

        if (vbmetaSourceUri != null && vbmetaSourceName != null && (disableVerity || disableVerification)) {
            totalChunks += 1
            val flags = buildList {
                if (disableVerity) add("--disable-verity (0x01)")
                if (disableVerification) add("--disable-verification (0x02)")
            }.joinToString(" ")
            steps.add(
                InstallPlanStep(
                    id = "patch_vbmeta",
                    title = "Patch Temp vbmeta Copy & Flash",
                    commandPreview = "avb_patch $vbmetaSourceName $flags -> flash:$vbmetaTarget",
                    action = InstallStepAction.PatchVbmeta(
                        targetPartition = vbmetaTarget,
                        sourceUri = vbmetaSourceUri,
                        sourceName = vbmetaSourceName,
                        sourceSizeBytes = vbmetaSourceSize,
                        disableVerity = disableVerity,
                        disableVerification = disableVerification
                    ),
                    warningNote = "Patches a temp copy in cacheDir/mtkrescue_tmp only; original file untouched."
                )
            )
        }

        if ((needsLogicalResize || logicalActions.isNotEmpty()) && !isUserspaceFastbootd) {
            steps.add(
                InstallPlanStep(
                    id = "reboot_fastbootd",
                    title = "Reboot to Userspace fastbootd",
                    commandPreview = "reboot fastboot",
                    action = InstallStepAction.RebootFastbootd,
                    warningNote = "Wait for device to reconnect in fastbootd, then resume logical resize steps."
                )
            )
        }

        for ((idx, act) in logicalActions.withIndex()) {
            if (act.deleteInsteadOfResize) {
                steps.add(
                    InstallPlanStep(
                        id = "logical_del_$idx",
                        title = "Delete Logical Partition ${act.name}",
                        commandPreview = "delete-logical-partition ${act.name}",
                        action = InstallStepAction.DeleteLogicalPartition(act.name),
                        warningNote = "Removes OEM overlay partition ${act.name}. Stock super/firmware restores it."
                    )
                )
            } else {
                steps.add(
                    InstallPlanStep(
                        id = "logical_res_$idx",
                        title = "Resize ${act.name} -> ${formatByteSize(act.newSizeBytes)}",
                        commandPreview = "resize-logical-partition ${act.name} ${act.newSizeBytes}",
                        action = InstallStepAction.ResizeLogicalPartition(act.name, act.newSizeBytes),
                        warningNote = if (act.newSizeBytes == 0L) "Frees ${act.name} space inside super partition." else null
                    )
                )
            }
        }

        if (needsLogicalResize && logicalActions.none { it.name == systemTarget }) {
            val targetBytes = maxOf(gsiExpandedSize, gsiFileSize)
            steps.add(
                InstallPlanStep(
                    id = "resize_system",
                    title = "Resize $systemTarget -> ${formatByteSize(targetBytes)}",
                    commandPreview = "resize-logical-partition $systemTarget $targetBytes",
                    action = InstallStepAction.ResizeLogicalPartition(systemTarget, targetBytes)
                )
            )
        }

        val chunkBudget = SparseSplitter.computeEffectiveBudget(maxDownloadSize)
        steps.add(
            InstallPlanStep(
                id = "flash_gsi",
                title = "Flash GSI -> $systemTarget",
                commandPreview = if (gsiChunks > 1) {
                    "sparse-split (~$gsiChunks chunks @ ${formatByteSize(chunkBudget)}) -> flash:$systemTarget"
                } else {
                    "download:${formatByteSize(gsiFileSize)} -> flash:$systemTarget"
                },
                action = InstallStepAction.FlashImageChunked(
                    partition = systemTarget,
                    sourceUri = gsiUri,
                    sourceName = gsiName,
                    sourceSizeBytes = gsiFileSize,
                    estimatedChunks = gsiChunks
                )
            )
        )

        if (cleanFlashWipe) {
            steps.add(
                InstallPlanStep(
                    id = "clean_wipe",
                    title = "Clean Flash Wipe (userdata & metadata)",
                    commandPreview = "erase:userdata && erase:metadata",
                    action = InstallStepAction.WipeUserdataAndMetadata,
                    warningNote = "DESTRUCTIVE: permanently erases all apps, files, and encryption keys."
                )
            )
        }

        steps.add(
            InstallPlanStep(
                id = "summary",
                title = "Complete & Ready to Reboot",
                commandPreview = if (cleanFlashWipe) "ready -> reboot system" else "ready -> reboot (or wipe in Recovery if bootlooping)",
                action = InstallStepAction.SummaryNote(
                    if (cleanFlashWipe) "Clean GSI install finished."
                    else "Dirty GSI install finished. First-time stock->GSI switches may require Factory Reset in Recovery."
                )
            )
        )

        val untouched = if (cleanFlashWipe) {
            listOf("preloader", "persist", "nvram", "nvdata")
        } else {
            listOf("userdata", "metadata", "preloader", "persist", "nvram", "nvdata")
        }

        return InstallPlan(
            title = "GSI Install Plan -> $systemTarget",
            subtitle = "$gsiName • ${formatByteSize(gsiFileSize)} (expanded ${formatByteSize(maxOf(gsiExpandedSize, gsiFileSize))})",
            targetSlot = cleanSlot,
            totalEstimatedChunks = totalChunks,
            maxDownloadSizeBytes = maxDownloadSize,
            cleanFlashWipe = cleanFlashWipe,
            untouchedCritical = untouched,
            steps = steps
        )
    }

    fun buildRomFolderPlan(
        folderName: String,
        selectedImages: List<RomFolderImageItem>,
        targetSlot: String,
        maxDownloadSize: Long,
        cleanFlashWipe: Boolean
    ): InstallPlan {
        val cleanSlot = targetSlot.trim().removePrefix("_").ifBlank { "a" }
        val steps = mutableListOf<InstallPlanStep>()
        var totalChunks = 0

        steps.add(
            InstallPlanStep(
                id = "preflight",
                title = "Pre-Flight Check",
                commandPreview = "verify unlocked, slot=_$cleanSlot, ${selectedImages.size} image(s)",
                action = InstallStepAction.PreflightCheck("Verify live Fastboot session and unlocked bootloader")
            )
        )

        selectedImages.forEachIndexed { idx, img ->
            val chunks = SparseSplitter.estimateChunkCount(img.sizeBytes, maxDownloadSize)
            totalChunks += chunks
            val partTarget = if (img.partitionName.endsWith("_a") || img.partitionName.endsWith("_b") || img.partitionName == "super") {
                img.partitionName
            } else if (img.partitionName in setOf("boot", "init_boot", "vendor_boot", "dtbo", "vbmeta", "system", "product", "system_ext", "vendor", "odm")) {
                "${img.partitionName}_$cleanSlot"
            } else {
                img.partitionName
            }
            steps.add(
                InstallPlanStep(
                    id = "rom_img_$idx",
                    title = "Flash ${img.name} -> $partTarget",
                    commandPreview = if (chunks > 1) {
                        "sparse-split (~$chunks chunks) -> flash:$partTarget"
                    } else {
                        "flash:$partTarget (${formatByteSize(img.sizeBytes)})"
                    },
                    action = InstallStepAction.FlashImageChunked(
                        partition = partTarget,
                        sourceUri = img.uri,
                        sourceName = img.name,
                        sourceSizeBytes = img.sizeBytes,
                        estimatedChunks = chunks
                    )
                )
            )
        }

        if (cleanFlashWipe) {
            steps.add(
                InstallPlanStep(
                    id = "clean_wipe",
                    title = "Clean Flash Wipe (userdata & metadata)",
                    commandPreview = "erase:userdata && erase:metadata",
                    action = InstallStepAction.WipeUserdataAndMetadata,
                    warningNote = "DESTRUCTIVE: permanently erases all user data."
                )
            )
        }

        steps.add(
            InstallPlanStep(
                id = "summary",
                title = "Batch Flash Complete",
                commandPreview = "ready -> reboot",
                action = InstallStepAction.SummaryNote("All selected ROM folder partitions flashed.")
            )
        )

        return InstallPlan(
            title = "ROM Folder Plan: $folderName",
            subtitle = "${selectedImages.size} partition(s) • ~$totalChunks total chunk(s)",
            targetSlot = cleanSlot,
            totalEstimatedChunks = totalChunks,
            maxDownloadSizeBytes = maxDownloadSize,
            cleanFlashWipe = cleanFlashWipe,
            untouchedCritical = if (cleanFlashWipe) listOf("preloader", "persist", "nvram", "nvdata")
            else listOf("userdata", "metadata", "preloader", "persist", "nvram", "nvdata"),
            steps = steps
        )
    }

    fun notifyPlanStarted(jobId: String, plan: InstallPlan, onCancel: () -> Unit) {
        JobForegroundRegistry.current.onJobStarted(
            jobId = jobId,
            title = plan.title,
            detail = "${plan.steps.size} step(s)",
            isUsbJob = true,
            onCancel = onCancel
        )
    }

    fun notifyPlanProgress(jobId: String, plan: InstallPlan, stepIndex: Int, detail: String) {
        JobForegroundRegistry.current.onJobProgress(
            jobId = jobId,
            title = plan.title,
            detail = detail,
            bytesDone = stepIndex.toLong(),
            totalBytes = plan.steps.size.toLong().coerceAtLeast(1L)
        )
    }

    fun notifyPlanFinished(jobId: String, plan: InstallPlan, success: Boolean, message: String) {
        JobForegroundRegistry.current.onJobFinished(jobId, plan.title, success, message)
    }

    fun notifyPlanCancelled(jobId: String, plan: InstallPlan, message: String = "Install plan cancelled.") {
        JobForegroundRegistry.current.onJobCancelled(jobId, plan.title, message)
    }
}
