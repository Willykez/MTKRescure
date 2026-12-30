package com.example.core.rescue

import com.example.core.model.DeviceMode
import com.example.core.model.toHex16
import com.example.core.mtk.TargetConfig

data class RescuePlaybookItem(
    val title: String,
    val body: String,
    val isWarning: Boolean = false
)

/**
 * Mode-aware, chip- and brand-agnostic safety rescue playbook.
 * Dynamically displays live HW_CODE, TARGET_CONFIG flags, and product/codename when known.
 * Never ships exploit blobs, never fabricates Sahara/Firehose commands, zero network access.
 */
object SafetyRescue {

    fun repairShopChecklistText(): String = buildString {
        appendLine("MtkRescue — Download-Only Repair Checklist")
        appendLine("-----------------------------------------")
        appendLine("1. Use Download-Only mode ONLY (NEVER Format All + Download).")
        appendLine("2. Flash ONLY the needed boot/recovery image (vendor_boot / recovery / boot).")
        appendLine("3. Leave userdata, metadata, nvram, nvdata, proinfo, and preloader UNTOUCHED.")
        appendLine("4. Do NOT relock the bootloader when running custom ROMs, root, or disabled vbmeta.")
        appendLine("5. Keep stock boot/init_boot/vbmeta backups with SHA-256 hashes verified first.")
    }

    fun buildCardsForMode(
        mode: DeviceMode,
        targetConfig: TargetConfig? = null,
        hwCode: Int? = null,
        chipName: String? = null,
        deviceProduct: String? = null
    ): List<RescuePlaybookItem> {
        val list = mutableListOf<RescuePlaybookItem>()
        val socSummary = when {
            hwCode != null && !chipName.isNullOrBlank() -> "Detected SoC: $chipName (${hwCode.toHex16()}). "
            hwCode != null -> "Detected HW_CODE: ${hwCode.toHex16()}. "
            else -> ""
        }
        val productSummary = deviceProduct?.takeIf { it.isNotBlank() }?.let { "Device product: $it. " } ?: ""

        when (mode) {
            DeviceMode.PRELOADER -> {
                val cfgNote = if (targetConfig != null) {
                    "Live TARGET_CONFIG: SBC=${targetConfig.sbcEnabled}, DAA=${targetConfig.daaEnabled}, SLA=${targetConfig.slaEnabled}."
                } else {
                    "Run Handshake in Monitor to read live TARGET_CONFIG (SBC/DAA/SLA) flags."
                }
                list.add(
                    RescuePlaybookItem(
                        title = "MediaTek Preloader (0E8D:2000)",
                        body = "$socSummary$cfgNote An unlocked bootloader alone does NOT bypass OEM Preloader DAA/SLA auth checks. If Preloader rejects unsigned DA loads (e.g. 0x1D18), try powering completely off and holding the device's BootROM key combo while plugging USB to check if BootROM (0E8D:0003) opens."
                    )
                )
                list.add(
                    RescuePlaybookItem(
                        title = "Safe Download-Only Strategy",
                        body = "Only replace the specific broken partition (vendor_boot, recovery, or boot). Keep userdata, metadata, nvram, and preloader untouched — copy the checklist below for shop recovery.",
                        isWarning = true
                    )
                )
            }
            DeviceMode.BROM -> {
                list.add(
                    RescuePlaybookItem(
                        title = "MediaTek BootROM (0E8D:0003)",
                        body = "${socSummary}BootROM window is open. Switch to DA / Files to inspect your matching OEM-signed DA binary (load address read from the DA header), optional .auth file, or external payload (.bin) slot. MtkRescue does NOT bundle exploit payloads or guess unverified chip register addresses."
                    )
                )
            }
            DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD -> {
                list.add(
                    RescuePlaybookItem(
                        title = if (mode == DeviceMode.FASTBOOTD) "Userspace fastbootd Ready" else "Bootloader Fastboot Ready",
                        body = "${productSummary}Works identically on MediaTek, Qualcomm, Unisoc, and all other Android devices with zero MTK dependency. Use Flash -> Single to RAM-boot (fastboot boot) before writing permanently, or switch A/B slots safely. Save getvar:all (.txt) before making changes."
                    )
                )
            }
            DeviceMode.ADB_RECOVERY -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Recovery ADB Active",
                        body = "${productSummary}Universal across MediaTek, Qualcomm, Unisoc, and all Android devices. Pull /tmp/recovery.log directly into TextPreview to diagnose boot/library errors, mount /vendor (confirmed action), or launch ADB Sideload."
                    )
                )
            }
            DeviceMode.ADB_SIDELOAD -> {
                list.add(
                    RescuePlaybookItem(
                        title = "ADB Sideload Active",
                        body = "${productSummary}Recovery is waiting for universal sideload-host streaming. Pick an OTA or ROM .zip in Target Files to stream blocks safely with live progress and Cancel support."
                    )
                )
            }
            DeviceMode.ADB -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Live Android ADB Active",
                        body = "${productSummary}Universal across MediaTek, Qualcomm, Unisoc, and all Android devices. Browse remote files in Target Files, push stock boot/init_boot images for offline root patching, or reboot into bootloader, fastbootd, or recovery."
                    )
                )
            }
            DeviceMode.QUALCOMM_EDL -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Qualcomm EDL (05C6:9008) — Detection + Rescue Guide",
                        body = "MtkRescue detects Qualcomm EDL (9008) honestly but does NOT implement Sahara/Firehose flashing or fabricate EDL commands. Flashing in EDL requires a device-specific signed Firehose programmer (.elf/.mbn) and a dedicated EDL tool such as QFIL or edl. If the device still reaches Fastboot, fastbootd, Recovery, or ADB, MtkRescue supports those modes directly.",
                        isWarning = true
                    )
                )
            }
            DeviceMode.DISCONNECTED, DeviceMode.UNKNOWN_USB -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Waiting for Device Mode",
                        body = "Connect any Android device via USB OTG. MediaTek Preloader (0E8D:2000) and BROM (0E8D:0003) use the MTK engine; Qualcomm, Unisoc, and all other Android devices work directly in FASTBOOT, FASTBOOTD, ADB, ADB_RECOVERY, and ADB_SIDELOAD modes with zero MediaTek dependency."
                    )
                )
            }
        }

        // Universal AVB & Relock safety cards
        list.add(
            RescuePlaybookItem(
                title = "Universal Android Mode Support",
                body = "Qualcomm, Unisoc, Exynos, Tensor, and all other Android devices work directly in FASTBOOT, FASTBOOTD, ADB, ADB_RECOVERY, and ADB_SIDELOAD (including GSI/ROM flashing, payload.bin inspection, and offline root boot verification) with zero MediaTek dependency."
            )
        )
        list.add(
            RescuePlaybookItem(
                title = "DM-Verity / AVB (vbmeta)",
                body = "When flashing unsigned GSI or custom boot images, AvbPatcher only flips verified-boot flags (disable-verity / disable-verification) on verified AVB0 vbmeta images — never on random partitions."
            )
        )
        list.add(
            RescuePlaybookItem(
                title = "Relock Safety Warning",
                body = "NEVER run 'fastboot flashing lock' with a custom ROM, rooted boot/init_boot, or disabled vbmeta. Doing so can cause a verified-boot brick requiring factory firmware.",
                isWarning = true
            )
        )
        return list
    }
}
