package com.example

import com.example.core.fastboot.FastbootGetvarParser
import com.example.core.model.DeviceMode
import com.example.core.model.ModeCapability
import com.example.core.model.RebootTarget
import com.example.core.settings.AppPreferences
import com.example.core.settings.VisualSkin
import com.example.core.terminal.QuickSnippet
import com.example.core.terminal.QuickSnippets
import com.example.core.terminal.SnippetMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Concise Pass 1 verification tests covering:
 * 1. Legacy skin fallback migration
 * 2. Fastboot getvar:all parser (is-userspace, missing fields, partition extraction)
 * 3. ModeCapability 5-target Reboot matrix & short top-bar pill labels
 * 4. Quick Snippets JSON persistence, mode filtering, and destructive-verb detection
 */
class Pass1CoreTest {

    // --- 1. Legacy Skin / Preference Fallback Migration ---

    @Test
    fun migrateSkin_handlesLegacyAndUnknownIds() {
        assertEquals(VisualSkin.IOS_LIQUID_GLASS, AppPreferences.migrateSkin("IOS_LIQUID_GLASS"))
        assertEquals(VisualSkin.IOS_LIQUID_GLASS, AppPreferences.migrateSkin("TRANSLUCENT_GLASS"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("ONE_UI_LIQUID"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("CRISP"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("COMPACT"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin("ONE_UI_SPACIOUS"))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin(null))
        assertEquals(VisualSkin.ONE_UI_LIQUID, AppPreferences.migrateSkin(""))
    }

    // --- 2. Fastboot getvar:all Parser ---

    @Test
    fun getvarParser_detectsUserspaceAndExtractsPartitions() {
        val lines = listOf(
            "(bootloader) is-userspace: yes",
            "current-slot: a",
            "unlocked: yes",
            "max-download-size: 0x08000000",
            "partition-size:vendor_boot_a: 0x04000000",
            "partition-size:boot_a: 0x02000000",
            "partition-type:vbmeta_a: raw",
            "partition-size:userdata: 0x40000000",
            "has-slot:recovery: yes"
        )
        val parsed = FastbootGetvarParser.parse(lines)

        assertTrue(parsed.isUserspace)
        assertEquals("_a", parsed.slot)
        assertEquals("yes", parsed.unlocked)
        assertEquals(0x08000000L, parsed.maxDownloadSizeBytes)
        assertTrue(parsed.discoveredPartitions.contains("vendor_boot_a"))
        assertTrue(parsed.discoveredPartitions.contains("boot_a"))
        assertTrue(parsed.discoveredPartitions.contains("vbmeta_a"))
        assertTrue(parsed.discoveredPartitions.contains("recovery"))
        // Skips userdata so users don't accidentally target it from quick chips
        assertFalse(parsed.discoveredPartitions.contains("userdata"))
        // Preferred rescue order keeps vendor_boot ahead of vbmeta
        assertTrue(
            parsed.discoveredPartitions.indexOf("vendor_boot_a") <
                parsed.discoveredPartitions.indexOf("vbmeta_a")
        )
    }

    @Test
    fun getvarParser_missingFieldsFallbackSafely() {
        val parsed = FastbootGetvarParser.parse(listOf("product: mt6895", "malformed_line_no_colon"))
        assertFalse(parsed.isUserspace)
        assertEquals("-", parsed.slot)
        assertEquals("-", parsed.unlocked)
        assertNull(parsed.maxDownloadSizeBytes)
        assertTrue(parsed.discoveredPartitions.isEmpty())
    }

    // --- 3. ModeCapability Matrix (5 Reboot Targets x Modes) ---

    @Test
    fun modeCapability_rebootMatrixMatchesPass1Spec() {
        val fixedOrder = listOf(
            RebootTarget.SYSTEM,
            RebootTarget.RECOVERY,
            RebootTarget.BOOTLOADER,
            RebootTarget.FASTBOOTD,
            RebootTarget.POWER_OFF
        )

        // Fastboot / Fastbootd
        for (fbMode in listOf(DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD)) {
            val specs = ModeCapability.evaluateRebootTargets(fbMode)
            assertEquals(fixedOrder, specs.map { it.target })
            assertTrue(specs[0].supported) // System
            assertTrue(specs[1].supported) // Recovery
            assertTrue(specs[2].supported) // Bootloader
            assertTrue(specs[3].supported) // Fastbootd
            assertFalse(specs[4].supported) // Power Off dimmed
            assertEquals("Not in Fastboot", specs[4].disabledTag)
        }

        // Preloader / BROM without DA
        for (mtkMode in listOf(DeviceMode.PRELOADER, DeviceMode.BROM)) {
            val noDa = ModeCapability.evaluateRebootTargets(mtkMode, hasActiveDaSession = false)
            assertEquals(fixedOrder, noDa.map { it.target })
            assertFalse(noDa[0].supported)
            assertFalse(noDa[1].supported)
            assertEquals("Needs OS/Fastboot", noDa[1].disabledTag)
            assertFalse(noDa[4].supported)
            assertEquals("Needs DA", noDa[4].disabledTag)

            // With active DA session
            val withDa = ModeCapability.evaluateRebootTargets(mtkMode, hasActiveDaSession = true)
            assertTrue(withDa[0].supported)
            assertTrue(withDa[4].supported)
            assertTrue(withDa[4].requiresActiveDaConfirm)
        }

        // ADB unwired vs sideload
        val adbUnwired = ModeCapability.evaluateRebootTargets(DeviceMode.ADB, adbShellWired = false)
        assertTrue(adbUnwired.all { !it.supported && it.disabledTag == "Pending ADB" })

        val sideloadWired = ModeCapability.evaluateRebootTargets(DeviceMode.ADB_SIDELOAD, adbShellWired = true)
        assertTrue(sideloadWired[0].supported)
        assertFalse(sideloadWired[4].supported)
        assertEquals("Not in Sideload", sideloadWired[4].disabledTag)

        // Disconnected
        val disc = ModeCapability.evaluateRebootTargets(DeviceMode.DISCONNECTED)
        assertTrue(disc.all { !it.supported && it.disabledTag == "No Device" })
    }

    @Test
    fun modeCapability_topBarPillLabelsFormatCountsCorrectly() {
        assertEquals("No Device", ModeCapability.topBarPillLabel(DeviceMode.DISCONNECTED, 0))
        assertEquals("Fastboot", ModeCapability.topBarPillLabel(DeviceMode.FASTBOOT, 1))
        assertEquals("Fastbootd", ModeCapability.topBarPillLabel(DeviceMode.FASTBOOTD, 1))
        assertEquals("Preloader · 2", ModeCapability.topBarPillLabel(DeviceMode.PRELOADER, 2))
        assertEquals("Sideload · 3", ModeCapability.topBarPillLabel(DeviceMode.ADB_SIDELOAD, 3))
    }

    // --- 4. Quick Snippets JSON, Filtering, & Destructive-Verb Detection ---

    @Test
    fun quickSnippets_jsonRoundTripAndCorruptFallback() {
        val sample = listOf(
            QuickSnippet(id = "s1", label = "Slot", command = "getvar current-slot", mode = SnippetMode.FASTBOOT),
            QuickSnippet(id = "s2", label = "Devices", command = "devices", mode = SnippetMode.ANY)
        )
        val encoded = QuickSnippets.encodeJson(sample)
        val decoded = QuickSnippets.decodeJson(encoded)
        assertEquals(sample, decoded)

        // Corrupt or empty JSON falls back to safe starters
        val fallback = QuickSnippets.decodeJson("{not-valid-json")
        assertTrue(fallback.isNotEmpty())
        assertEquals(QuickSnippets.defaultStarters().size, fallback.size)
    }

    @Test
    fun quickSnippets_partitionForModeOrdersExactThenAnyThenOthers() {
        val snippets = listOf(
            QuickSnippet("1", "any", "devices", SnippetMode.ANY),
            QuickSnippet("2", "adb", "adb shell getprop", SnippetMode.ADB),
            QuickSnippet("3", "fb", "getvar all", SnippetMode.FASTBOOT),
            QuickSnippet("4", "mtk", "da info", SnippetMode.MTK)
        )
        val (matching, others) = QuickSnippets.partitionForMode(snippets, DeviceMode.FASTBOOT)
        assertEquals(listOf("3", "1"), matching.map { it.id })
        assertEquals(listOf("2", "4"), others.map { it.id })
    }

    @Test
    fun quickSnippets_detectsDestructiveVerbsAccurately() {
        assertTrue(QuickSnippets.isDestructiveCommand("erase userdata"))
        assertTrue(QuickSnippets.isDestructiveCommand("fastboot flashing unlock"))
        assertTrue(QuickSnippets.isDestructiveCommand("oem unlock"))
        assertTrue(QuickSnippets.isDestructiveCommand("format data"))
        assertTrue(QuickSnippets.isDestructiveCommand("adb shell rm -rf /tmp/test"))
        assertTrue(QuickSnippets.isDestructiveCommand("dd if=/dev/zero of=/dev/block/x"))
        assertTrue(QuickSnippets.isDestructiveCommand("wipe cache"))

        // Safe read-only commands must NOT trigger destructive confirmation
        assertFalse(QuickSnippets.isDestructiveCommand("getvar all"))
        assertFalse(QuickSnippets.isDestructiveCommand("getvar current-slot"))
        assertFalse(QuickSnippets.isDestructiveCommand("adb shell getprop ro.product.model"))
        assertFalse(QuickSnippets.isDestructiveCommand("da info"))
        assertFalse(QuickSnippets.isDestructiveCommand("devices"))
    }
}
