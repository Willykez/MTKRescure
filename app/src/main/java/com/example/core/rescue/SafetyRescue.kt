package com.example.core.rescue

import com.example.core.model.DeviceMode
import com.example.core.mtk.TargetConfig

data class RescuePlaybookItem(
    val title: String,
    val body: String,
    val isWarning: Boolean = false
)

/**
 * Mode-aware safety rescue playbook content tailored dynamically to the active [DeviceMode].
 * Never ships exploit blobs, never performs unverified writes, zero network access.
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
        targetConfig: TargetConfig? = null
    ): List<RescuePlaybookItem> {
        val list = mutableListOf<RescuePlaybookItem>()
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
                        body = "$cfgNote An unlocked bootloader alone does NOT bypass Preloader DAA/SLA auth checks. If Preloader rejects unsigned DA loads, try powering completely off and holding Vol Up + Vol Down (or vendor BROM combo) while plugging USB to check if BootROM (0E8D:0003) opens."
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
                        body = "BootROM window is open. Switch to DA / Files to inspect your signed DA binary, optional .auth file, or external mt6768_payload.bin slot. MtkRescue does NOT bundle exploit payloads."
                    )
                )
            }
            DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD -> {
                list.add(
                    RescuePlaybookItem(
                        title = if (mode == DeviceMode.FASTBOOTD) "Userspace fastbootd Ready" else "Bootloader Fastboot Ready",
                        body = "Use Flash -> Single to temporarily RAM-boot (fastboot boot) before writing permanently, or switch A/B slots safely if the other slot still boots. Save getvar:all (.txt) before making changes."
                    )
                )
            }
            DeviceMode.ADB_RECOVERY -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Recovery ADB Active",
                        body = "You can pull /tmp/recovery.log directly into TextPreview to diagnose black-screen or missing-library errors, mount /vendor (confirmed action), or launch ADB Sideload."
                    )
                )
            }
            DeviceMode.ADB_SIDELOAD -> {
                list.add(
                    RescuePlaybookItem(
                        title = "ADB Sideload Active",
                        body = "Recovery is waiting for sideload-host streaming. Pick an OTA or ROM .zip in Target Files to stream blocks safely with live progress and Cancel support."
                    )
                )
            }
            DeviceMode.ADB -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Live Android ADB Active",
                        body = "Browse remote files in Target Files, push stock boot/init_boot images to /sdcard/Download for root patching, or reboot directly into bootloader, fastbootd, or recovery."
                    )
                )
            }
            DeviceMode.QUALCOMM_EDL -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Qualcomm EDL (05C6:9008) — Detected Only",
                        body = "MtkRescue detects Qualcomm EDL mode honestly but does not implement Sahara/Firehose flashing. Use a dedicated EDL tool with a matching signed Firehose programmer.",
                        isWarning = true
                    )
                )
            }
            DeviceMode.DISCONNECTED, DeviceMode.UNKNOWN_USB -> {
                list.add(
                    RescuePlaybookItem(
                        title = "Waiting for Device Mode",
                        body = "Connect a phone via USB OTG in Preloader, BROM, Fastboot, fastbootd, ADB, Recovery, or Sideload mode for tailored rescue actions."
                    )
                )
            }
        }

        // Universal AVB & Relock safety cards
        list.add(
            RescuePlaybookItem(
                title = "DM-Verity / AVB (vbmeta)",
                body = "When flashing unsigned GSI or custom boot images, AvbPatcher only flips the verified-boot flags (disable-verity / disable-verification) on verified AVB0 vbmeta images — never on random partitions."
            )
        )
        list.add(
            RescuePlaybookItem(
                title = "Relock Safety Warning",
                body = "NEVER run 'fastboot flashing lock' with a custom ROM, rooted boot/init_boot, or disabled vbmeta. Doing so causes a red-state hard brick requiring factory firmware.",
                isWarning = true
            )
        )
        return list
    }
}
