package com.example.core.state

import com.example.core.model.DeviceMode

/**
 * High-level actions gated by [OpGate].
 * Keeps button enablement and blocked-reason hints consistent across every screen.
 */
enum class OpAction {
    WAIT_AUTO_HANDSHAKE,
    PROBE_PRELOADER,
    SEND_DA,
    JUMP_DA,
    SEND_AUTH,
    SEND_CERT,
    UPLOAD_PAYLOAD,
    FLASH_SINGLE_PARTITION,
    BOOT_IMAGE,
    READ_FASTBOOT_VARS,
    REBOOT_FASTBOOTD,
    SCATTER_REVIEW_FLASH,
    SET_SLOT_ACTIVE,
    REVIEW_GSI_PLAN,
    REVIEW_ROM_FOLDER_PLAN,
    EXECUTE_TERMINAL_CMD,
    ERASE_PARTITION,
    ADB_SHELL,
    ADB_FILES,
    ADB_SIDELOAD,
    ADB_REBOOT,
    DA_QUERY_INFO,
    DA_READ_PARTITION,
    DA_WRITE_PARTITION,
    DA_ERASE_PARTITION
}

sealed interface GateResult {
    data object Allowed : GateResult
    data class Blocked(
        val reasonShort: String,
        val actionHint: String = ""
    ) : GateResult

    val isAllowed: Boolean get() = this is Allowed
    val reasonOrNull: String? get() = (this as? Blocked)?.reasonShort
}

/**
 * Single source of truth for action safety and disabled-button messaging.
 */
object OpGate {

    fun evaluate(
        action: OpAction,
        deviceMode: DeviceMode,
        isBusy: Boolean,
        unlocked: Boolean? = null,
        hasRequiredFile: Boolean = true,
        dataSafeMode: Boolean = true,
        targetIsProtected: Boolean = false
    ): GateResult {
        // Only WAIT_AUTO_HANDSHAKE can run without an attached device; everything else respects busy state.
        if (isBusy) {
            return GateResult.Blocked(
                reasonShort = "Busy: Cancel active transfer first",
                actionHint = "Tap Stop / Cancel before starting another action."
            )
        }

        // Honest guidance for detected-only USB modes.
        if (deviceMode.isDetectedOnly && deviceMode != DeviceMode.UNKNOWN_USB) {
            val modeHint = when (deviceMode) {
                DeviceMode.QUALCOMM_EDL -> "Qualcomm EDL detected only — needs external EDL tool"
                else -> "${deviceMode.label} is detected-only"
            }
            if (action != OpAction.WAIT_AUTO_HANDSHAKE && action != OpAction.EXECUTE_TERMINAL_CMD) {
                return GateResult.Blocked(
                    reasonShort = modeHint,
                    actionHint = deviceMode.detailHint
                )
            }
        }

        return when (action) {
            OpAction.WAIT_AUTO_HANDSHAKE -> GateResult.Allowed

            OpAction.PROBE_PRELOADER -> when {
                deviceMode != DeviceMode.PRELOADER -> GateResult.Blocked(
                    reasonShort = "Connect phone in MTK Preloader mode",
                    actionHint = "Attach 0E8D:2000 or use Wait & Auto-Handshake."
                )
                else -> GateResult.Allowed
            }

            OpAction.SEND_DA, OpAction.JUMP_DA -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode",
                    actionHint = "Requires 0E8D:0003 or 0E8D:2000."
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a valid DA binary (.bin) first",
                    actionHint = "Choose your MediaTek Download Agent file."
                )
                else -> GateResult.Allowed
            }

            OpAction.SEND_AUTH -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select an .auth file first"
                )
                else -> GateResult.Allowed
            }

            OpAction.SEND_CERT -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a certificate file first"
                )
                else -> GateResult.Allowed
            }

            OpAction.UPLOAD_PAYLOAD -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a payload (.bin) file first"
                )
                else -> GateResult.Allowed
            }

            OpAction.FLASH_SINGLE_PARTITION -> when {
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a valid image file",
                    actionHint = "Pick a .img file to flash."
                )
                dataSafeMode && targetIsProtected -> GateResult.Blocked(
                    reasonShort = "Blocked by Data-Safe Mode (protected partition)",
                    actionHint = "Pause Data-Safe Guard only if intentional."
                )
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot/fastbootd first",
                    actionHint = "Boot phone into bootloader or fastbootd."
                )
                unlocked == false -> GateResult.Blocked(
                    reasonShort = "Bootloader locked — unlock required",
                    actionHint = "Unlock bootloader before flashing partitions."
                )
                else -> GateResult.Allowed
            }

            OpAction.BOOT_IMAGE -> when {
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a boot or recovery image first"
                )
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot/fastbootd first"
                )
                else -> GateResult.Allowed
            }

            OpAction.READ_FASTBOOT_VARS -> when {
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot/fastbootd first"
                )
                else -> GateResult.Allowed
            }

            OpAction.REBOOT_FASTBOOTD -> when {
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot first"
                )
                else -> GateResult.Allowed
            }

            OpAction.SCATTER_REVIEW_FLASH -> when {
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select at least one scatter partition"
                )
                unlocked == false -> GateResult.Blocked(
                    reasonShort = "Bootloader locked — unlock required"
                )
                else -> GateResult.Allowed
            }

            OpAction.SET_SLOT_ACTIVE -> when {
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot/fastbootd first"
                )
                unlocked == false -> GateResult.Blocked(
                    reasonShort = "Bootloader locked — unlock required"
                )
                else -> GateResult.Allowed
            }

            OpAction.REVIEW_GSI_PLAN -> when {
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a supported GSI image (.img / .img.gz)"
                )
                else -> GateResult.Allowed
            }

            OpAction.REVIEW_ROM_FOLDER_PLAN -> when {
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select at least one image in the ROM folder"
                )
                else -> GateResult.Allowed
            }

            OpAction.EXECUTE_TERMINAL_CMD -> GateResult.Allowed

            OpAction.ERASE_PARTITION -> when {
                !deviceMode.isFastbootFamily -> GateResult.Blocked(
                    reasonShort = "Connect in Fastboot/fastbootd first"
                )
                unlocked == false -> GateResult.Blocked(
                    reasonShort = "Bootloader locked — unlock required"
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Enter a partition name to erase"
                )
                else -> GateResult.Allowed
            }

            OpAction.ADB_SHELL, OpAction.ADB_FILES -> when {
                deviceMode != DeviceMode.ADB && deviceMode != DeviceMode.ADB_RECOVERY -> GateResult.Blocked(
                    reasonShort = "Connect in ADB or ADB Recovery mode",
                    actionHint = "Enable USB debugging or boot Recovery."
                )
                else -> GateResult.Allowed
            }

            OpAction.ADB_SIDELOAD -> when {
                deviceMode != DeviceMode.ADB_SIDELOAD && deviceMode != DeviceMode.ADB_RECOVERY -> GateResult.Blocked(
                    reasonShort = "Boot target into ADB Sideload / Recovery",
                    actionHint = "Select 'Apply update from ADB' on target."
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a .zip package to sideload"
                )
                else -> GateResult.Allowed
            }

            OpAction.ADB_REBOOT -> when {
                !deviceMode.isAdbFamily -> GateResult.Blocked(
                    reasonShort = "Connect in ADB mode first"
                )
                else -> GateResult.Allowed
            }

            OpAction.DA_QUERY_INFO -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                else -> GateResult.Allowed
            }

            OpAction.DA_READ_PARTITION -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Enter a partition name to read back"
                )
                else -> GateResult.Allowed
            }

            OpAction.DA_WRITE_PARTITION, OpAction.DA_ERASE_PARTITION -> when {
                !deviceMode.isMtkMode -> GateResult.Blocked(
                    reasonShort = "Connect in MTK BROM or Preloader mode"
                )
                dataSafeMode && targetIsProtected -> GateResult.Blocked(
                    reasonShort = "Blocked by Data-Safe Guard (protected partition)",
                    actionHint = "Requires explicit confirmation for hard-locked partitions."
                )
                !hasRequiredFile -> GateResult.Blocked(
                    reasonShort = "Select a valid target partition and image file"
                )
                else -> GateResult.Allowed
            }
        }
    }
}
