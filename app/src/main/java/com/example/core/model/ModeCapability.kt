package com.example.core.model

/**
 * Fixed-order reboot targets displayed in the unified Reboot menu across all device modes.
 */
enum class RebootTarget(
    val label: String,
    val testTag: String
) {
    SYSTEM("System", "reboot_target_system"),
    RECOVERY("Recovery", "reboot_target_recovery"),
    BOOTLOADER("Bootloader", "reboot_target_bootloader"),
    FASTBOOTD("Fastbootd", "reboot_target_fastbootd"),
    POWER_OFF("Power Off", "reboot_target_power_off")
}

/**
 * Mode-aware availability and wire-command specification for a single reboot target.
 */
data class RebootActionSpec(
    val target: RebootTarget,
    val label: String,
    val supported: Boolean,
    val disabledTag: String = "",
    val wireCommand: String = "",
    val requiresActiveDaConfirm: Boolean = false
)

/**
 * Single source of truth for device-mode capabilities, short top-bar pill labels,
 * and the 5-target Reboot menu matrix.
 */
object ModeCapability {

    /**
     * Evaluates all 5 reboot targets in fixed order for [mode].
     * Unsupported targets stay visible, dimmed, with a concise muted tag.
     */
    fun evaluateRebootTargets(
        mode: DeviceMode,
        hasActiveDaSession: Boolean = false,
        adbShellWired: Boolean = false
    ): List<RebootActionSpec> = when (mode) {
        DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD -> listOf(
            RebootActionSpec(
                target = RebootTarget.SYSTEM,
                label = RebootTarget.SYSTEM.label,
                supported = true,
                wireCommand = "reboot"
            ),
            RebootActionSpec(
                target = RebootTarget.RECOVERY,
                label = RebootTarget.RECOVERY.label,
                supported = true,
                wireCommand = "reboot-recovery"
            ),
            RebootActionSpec(
                target = RebootTarget.BOOTLOADER,
                label = RebootTarget.BOOTLOADER.label,
                supported = true,
                wireCommand = "reboot-bootloader"
            ),
            RebootActionSpec(
                target = RebootTarget.FASTBOOTD,
                label = RebootTarget.FASTBOOTD.label,
                supported = true,
                wireCommand = "reboot-fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.POWER_OFF,
                label = RebootTarget.POWER_OFF.label,
                supported = false,
                disabledTag = "Not in Fastboot"
            )
        )

        DeviceMode.PRELOADER, DeviceMode.BROM -> listOf(
            RebootActionSpec(
                target = RebootTarget.SYSTEM,
                label = RebootTarget.SYSTEM.label,
                supported = hasActiveDaSession,
                disabledTag = if (hasActiveDaSession) "" else "Needs DA",
                wireCommand = if (hasActiveDaSession) "da_reboot" else "wdt_reset"
            ),
            RebootActionSpec(
                target = RebootTarget.RECOVERY,
                label = RebootTarget.RECOVERY.label,
                supported = false,
                disabledTag = "Needs OS/Fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.BOOTLOADER,
                label = RebootTarget.BOOTLOADER.label,
                supported = false,
                disabledTag = "Needs OS/Fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.FASTBOOTD,
                label = RebootTarget.FASTBOOTD.label,
                supported = false,
                disabledTag = "Needs OS/Fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.POWER_OFF,
                label = RebootTarget.POWER_OFF.label,
                supported = hasActiveDaSession,
                disabledTag = if (hasActiveDaSession) "" else "Needs DA",
                wireCommand = "da_shutdown",
                requiresActiveDaConfirm = true
            )
        )

        DeviceMode.ADB, DeviceMode.ADB_RECOVERY -> listOf(
            RebootActionSpec(
                target = RebootTarget.SYSTEM,
                label = RebootTarget.SYSTEM.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = ""
            ),
            RebootActionSpec(
                target = RebootTarget.RECOVERY,
                label = RebootTarget.RECOVERY.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "recovery"
            ),
            RebootActionSpec(
                target = RebootTarget.BOOTLOADER,
                label = RebootTarget.BOOTLOADER.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "bootloader"
            ),
            RebootActionSpec(
                target = RebootTarget.FASTBOOTD,
                label = RebootTarget.FASTBOOTD.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.POWER_OFF,
                label = RebootTarget.POWER_OFF.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "shell_poweroff"
            )
        )

        DeviceMode.ADB_SIDELOAD -> listOf(
            RebootActionSpec(
                target = RebootTarget.SYSTEM,
                label = RebootTarget.SYSTEM.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = ""
            ),
            RebootActionSpec(
                target = RebootTarget.RECOVERY,
                label = RebootTarget.RECOVERY.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "recovery"
            ),
            RebootActionSpec(
                target = RebootTarget.BOOTLOADER,
                label = RebootTarget.BOOTLOADER.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "bootloader"
            ),
            RebootActionSpec(
                target = RebootTarget.FASTBOOTD,
                label = RebootTarget.FASTBOOTD.label,
                supported = adbShellWired,
                disabledTag = if (adbShellWired) "" else "Pending ADB",
                wireCommand = "fastboot"
            ),
            RebootActionSpec(
                target = RebootTarget.POWER_OFF,
                label = RebootTarget.POWER_OFF.label,
                supported = false,
                disabledTag = "Not in Sideload"
            )
        )

        DeviceMode.QUALCOMM_EDL, DeviceMode.UNKNOWN_USB -> RebootTarget.entries.map {
            RebootActionSpec(
                target = it,
                label = it.label,
                supported = false,
                disabledTag = "Unsupported"
            )
        }

        DeviceMode.DISCONNECTED -> RebootTarget.entries.map {
            RebootActionSpec(
                target = it,
                label = it.label,
                supported = false,
                disabledTag = "No Device"
            )
        }
    }

    /**
     * Concise display name for a USB device mode in the top-bar status pill and device sheet.
     */
    fun shortModeName(mode: DeviceMode): String = when (mode) {
        DeviceMode.DISCONNECTED -> "No Device"
        DeviceMode.FASTBOOT -> "Fastboot"
        DeviceMode.FASTBOOTD -> "Fastbootd"
        DeviceMode.PRELOADER -> "Preloader"
        DeviceMode.BROM -> "BROM"
        DeviceMode.ADB -> "ADB"
        DeviceMode.ADB_RECOVERY -> "Recovery"
        DeviceMode.ADB_SIDELOAD -> "Sideload"
        DeviceMode.QUALCOMM_EDL -> "EDL"
        DeviceMode.UNKNOWN_USB -> "USB"
    }

    /**
     * Formats the compact top-bar status pill label:
     * - 0 devices: `"No Device"`
     * - 1 device: `"Fastboot"`, `"Preloader"`, `"BROM"`, `"ADB"`, etc.
     * - 2+ devices: `"Fastboot · 2"`
     */
    fun topBarPillLabel(mode: DeviceMode, deviceCount: Int): String {
        if (deviceCount <= 0 || mode == DeviceMode.DISCONNECTED) return "No Device"
        val base = shortModeName(mode)
        return if (deviceCount > 1) "$base · $deviceCount" else base
    }
}
