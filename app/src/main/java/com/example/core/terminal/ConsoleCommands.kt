package com.example.core.terminal

/**
 * Mode requirement shown in Terminal help metadata.
 */
enum class CommandModeReq(val label: String) {
    ANY("Local / Any"),
    FASTBOOT("Fastboot / fastbootd"),
    FASTBOOTD("fastbootd (userspace)"),
    ADB("ADB / Recovery / Sideload"),
    MTK_DA("MTK DA (V5 / V6)")
}

/**
 * Single source of truth for a Terminal command's documentation, mode constraint,
 * TAB autocomplete hints, and quick-chip grouping.
 */
data class ConsoleCommandSpec(
    val name: String,
    val syntax: String,
    val shortHelp: String,
    val requiresMode: CommandModeReq,
    val autocompleteHints: List<String> = emptyList(),
    val isQuickReadChip: Boolean = false,
    val isQuickActionChip: Boolean = false,
    val quickChipText: String? = null
)

object ConsoleCommands {
    val ALL: List<ConsoleCommandSpec> = listOf(
        ConsoleCommandSpec(
            name = "getvar",
            syntax = "getvar all | getvar <name>",
            shortHelp = "Read bootloader/fastbootd variables",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf(
                "getvar all",
                "getvar product",
                "getvar unlocked",
                "getvar current-slot",
                "getvar is-userspace",
                "getvar max-download-size",
                "getvar secure",
                "getvar slot-count"
            ),
            isQuickReadChip = true,
            quickChipText = "getvar all"
        ),
        ConsoleCommandSpec(
            name = "boot",
            syntax = "boot <file.img>",
            shortHelp = "Temporarily RAM-boot a boot/recovery image",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("boot "),
            isQuickActionChip = true,
            quickChipText = "boot "
        ),
        ConsoleCommandSpec(
            name = "flash",
            syntax = "flash [--disable-verity] [--disable-verification] <partition> <file.img>",
            shortHelp = "Upload & flash partition image (auto-splits sparse)",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf(
                "flash boot ",
                "flash vendor_boot ",
                "flash recovery ",
                "flash vbmeta ",
                "flash --disable-verity --disable-verification vbmeta "
            ),
            isQuickActionChip = true,
            quickChipText = "flash vendor_boot "
        ),
        ConsoleCommandSpec(
            name = "erase",
            syntax = "erase <partition>",
            shortHelp = "Erase a target partition (protected partitions guarded)",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("erase ")
        ),
        ConsoleCommandSpec(
            name = "set_active",
            syntax = "set_active a | b",
            shortHelp = "Switch active A/B boot slot",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("set_active a", "set_active b"),
            isQuickActionChip = true,
            quickChipText = "set_active a"
        ),
        ConsoleCommandSpec(
            name = "continue",
            syntax = "continue",
            shortHelp = "Resume normal boot sequence",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("continue")
        ),
        ConsoleCommandSpec(
            name = "reboot",
            syntax = "reboot [bootloader | fastboot | recovery]",
            shortHelp = "Reboot device into system, bootloader, fastbootd, or recovery",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf(
                "reboot",
                "reboot bootloader",
                "reboot fastboot",
                "reboot recovery"
            ),
            isQuickActionChip = true,
            quickChipText = "reboot fastboot"
        ),
        ConsoleCommandSpec(
            name = "powerdown",
            syntax = "powerdown",
            shortHelp = "Power off connected device",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("powerdown")
        ),
        ConsoleCommandSpec(
            name = "oem",
            syntax = "oem <args>",
            shortHelp = "Send vendor OEM command",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("oem ")
        ),
        ConsoleCommandSpec(
            name = "snapshot-update",
            syntax = "snapshot-update cancel | merge",
            shortHelp = "Manage Virtual A/B snapshot updates",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf("snapshot-update cancel", "snapshot-update merge")
        ),
        ConsoleCommandSpec(
            name = "create-logical-partition",
            syntax = "create-logical-partition <name> <size>",
            shortHelp = "Create dynamic logical partition inside super",
            requiresMode = CommandModeReq.FASTBOOTD,
            autocompleteHints = listOf("create-logical-partition ")
        ),
        ConsoleCommandSpec(
            name = "delete-logical-partition",
            syntax = "delete-logical-partition <name>",
            shortHelp = "Delete dynamic logical partition inside super",
            requiresMode = CommandModeReq.FASTBOOTD,
            autocompleteHints = listOf("delete-logical-partition ")
        ),
        ConsoleCommandSpec(
            name = "resize-logical-partition",
            syntax = "resize-logical-partition <name> <size>",
            shortHelp = "Resize dynamic logical partition inside super",
            requiresMode = CommandModeReq.FASTBOOTD,
            autocompleteHints = listOf("resize-logical-partition ")
        ),
        ConsoleCommandSpec(
            name = "flashing",
            syntax = "flashing get_unlock_ability | unlock | unlock_critical | lock",
            shortHelp = "Query or change bootloader lock state",
            requiresMode = CommandModeReq.FASTBOOT,
            autocompleteHints = listOf(
                "flashing get_unlock_ability",
                "flashing unlock",
                "flashing unlock_critical",
                "flashing lock"
            )
        ),
        ConsoleCommandSpec(
            name = "ls",
            syntax = "ls [dir]",
            shortHelp = "List files in current directory",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("ls"),
            isQuickActionChip = true,
            quickChipText = "ls"
        ),
        ConsoleCommandSpec(
            name = "cd",
            syntax = "cd [dir | sd | ..]",
            shortHelp = "Change directory (supports internal, microSD & USB)",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("cd ", "cd sd")
        ),
        ConsoleCommandSpec(
            name = "pwd",
            syntax = "pwd",
            shortHelp = "Show current directory",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("pwd")
        ),
        ConsoleCommandSpec(
            name = "drives",
            syntax = "drives",
            shortHelp = "List mounted internal & external storage volumes",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("drives")
        ),
        ConsoleCommandSpec(
            name = "inspect",
            syntax = "inspect <file>",
            shortHelp = "Inspect header magic & byte size",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("inspect ")
        ),
        ConsoleCommandSpec(
            name = "hash",
            syntax = "hash <file>",
            shortHelp = "Compute streaming SHA-256 digest",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("hash ")
        ),
        ConsoleCommandSpec(
            name = "attach",
            syntax = "attach",
            shortHelp = "Open in-app file browser",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("attach")
        ),
        ConsoleCommandSpec(
            name = "devices",
            syntax = "devices",
            shortHelp = "Show connected USB target & mode",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("devices"),
            isQuickActionChip = true,
            quickChipText = "devices"
        ),
        ConsoleCommandSpec(
            name = "history",
            syntax = "history",
            shortHelp = "Show persisted command history (last 50)",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("history")
        ),
        ConsoleCommandSpec(
            name = "clear",
            syntax = "clear",
            shortHelp = "Clear terminal output buffer",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("clear")
        ),
        ConsoleCommandSpec(
            name = "help",
            syntax = "help",
            shortHelp = "Show command reference",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("help")
        ),
        ConsoleCommandSpec(
            name = "adb devices",
            syntax = "adb devices",
            shortHelp = "Inspect attached USB ADB / Recovery / Sideload target",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb devices")
        ),
        ConsoleCommandSpec(
            name = "adb shell",
            syntax = "adb shell <cmd>",
            shortHelp = "Run remote shell command via USB ADB",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb shell ", "adb shell getprop ro.build.fingerprint", "adb shell ls /sdcard")
        ),
        ConsoleCommandSpec(
            name = "adb ls",
            syntax = "adb ls [remoteDir]",
            shortHelp = "List remote directory over ADB Sync",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb ls /sdcard", "adb ls /tmp")
        ),
        ConsoleCommandSpec(
            name = "adb pull",
            syntax = "adb pull <remotePath>",
            shortHelp = "Pull remote file to Downloads/MtkRescue/pulled",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb pull /tmp/recovery.log")
        ),
        ConsoleCommandSpec(
            name = "adb push",
            syntax = "adb push <local> <remoteDir>",
            shortHelp = "Push attached local file over ADB Sync",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb push ")
        ),
        ConsoleCommandSpec(
            name = "adb sideload",
            syntax = "adb sideload <file.zip>",
            shortHelp = "Stream OTA/ROM .zip via sideload-host",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb sideload ")
        ),
        ConsoleCommandSpec(
            name = "adb reboot",
            syntax = "adb reboot [bootloader | recovery | fastboot | sideload]",
            shortHelp = "Reboot target via ADB",
            requiresMode = CommandModeReq.ADB,
            autocompleteHints = listOf("adb reboot bootloader", "adb reboot recovery", "adb reboot fastboot", "adb reboot sideload")
        ),
        ConsoleCommandSpec(
            name = "da info",
            syntax = "da info",
            shortHelp = "Query active DA protocol, capabilities & storage info",
            requiresMode = CommandModeReq.MTK_DA,
            autocompleteHints = listOf("da info")
        ),
        ConsoleCommandSpec(
            name = "da schema",
            syntax = "da schema",
            shortHelp = "Show V5 XFlash / V6 XML configured vs unset command slots",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("da schema")
        ),
        ConsoleCommandSpec(
            name = "da read",
            syntax = "da read <partition> [bytes]",
            shortHelp = "Read partition back via active DA session to Downloads/MtkRescue/pulled",
            requiresMode = CommandModeReq.MTK_DA,
            autocompleteHints = listOf("da read boot", "da read vbmeta")
        ),
        ConsoleCommandSpec(
            name = "da write",
            syntax = "da write <partition> <file.img>",
            shortHelp = "Write partition image via active DA session (Data-Safe Guard enforced)",
            requiresMode = CommandModeReq.MTK_DA,
            autocompleteHints = listOf("da write ")
        ),
        ConsoleCommandSpec(
            name = "auth status",
            syntax = "auth status",
            shortHelp = "Show TARGET_CONFIG SBC/SLA/DAA flags & loaded credential summary",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("auth status")
        ),
        ConsoleCommandSpec(
            name = "gpt",
            syntax = "gpt <file>",
            shortHelp = "Parse GPT / MBR / EBR / PMT partition table (read-only)",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("gpt ")
        ),
        ConsoleCommandSpec(
            name = "seccfg",
            syntax = "seccfg <file>",
            shortHelp = "Inspect MediaTek seccfg header & lock state (read-only)",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("seccfg ")
        ),
        ConsoleCommandSpec(
            name = "emi match",
            syntax = "emi match",
            shortHelp = "Rank indexed Preloader/EMI candidates for active HW_CODE",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("emi match")
        ),
        ConsoleCommandSpec(
            name = "mtkerr",
            syntax = "mtkerr <code>",
            shortHelp = "Lookup MediaTek status code in built-in + imported mtk_errors.json",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("mtkerr 0x1D18", "mtkerr 0xC0020053")
        ),
        ConsoleCommandSpec(
            name = "da legacy",
            syntax = "da legacy",
            shortHelp = "Show Legacy MTK DA map readiness & switch active session engine",
            requiresMode = CommandModeReq.ANY,
            autocompleteHints = listOf("da legacy")
        )
    )

    val COMPLETION_VOCABULARY: List<String> = ALL
        .flatMap { it.autocompleteHints.ifEmpty { listOf(it.name) } }
        .distinct()

    val READ_INFO_CHIPS: List<String> = listOf(
        "getvar all",
        "getvar product",
        "getvar unlocked",
        "getvar current-slot",
        "getvar is-userspace",
        "getvar max-download-size",
        "getvar secure",
        "flashing get_unlock_ability"
    )

    val ACTION_CHIPS: List<String> = listOf(
        "boot ",
        "flash vendor_boot ",
        "flash boot ",
        "flash recovery ",
        "flash vbmeta ",
        "set_active a",
        "set_active b",
        "reboot bootloader",
        "reboot fastboot",
        "reboot recovery",
        "ls",
        "devices"
    )

    val ADB_READ_CHIPS: List<String> = listOf(
        "adb devices",
        "adb ls /sdcard",
        "adb ls /tmp",
        "adb pull /tmp/recovery.log",
        "adb shell getprop ro.product.device"
    )

    val ADB_ACTION_CHIPS: List<String> = listOf(
        "adb shell ",
        "adb push ",
        "adb sideload ",
        "adb reboot bootloader",
        "adb reboot fastboot",
        "adb reboot recovery",
        "adb reboot sideload"
    )

    fun buildHelpText(): String {
        val sb = StringBuilder()
        sb.appendLine("USB FASTBOOT COMMANDS")
        ALL.filter { it.requiresMode == CommandModeReq.FASTBOOT || it.requiresMode == CommandModeReq.FASTBOOTD }.forEach { spec ->
            val tag = if (spec.requiresMode == CommandModeReq.FASTBOOTD) " [fastbootd]" else ""
            sb.appendLine("  ${spec.syntax}$tag")
        }
        sb.appendLine()
        sb.appendLine("USB ADB / RECOVERY / SIDELOAD COMMANDS")
        ALL.filter { it.requiresMode == CommandModeReq.ADB }.forEach { spec ->
            sb.appendLine("  ${spec.syntax}")
        }
        sb.appendLine()
        sb.appendLine("LOCAL FILE & UTILITY COMMANDS")
        ALL.filter { it.requiresMode == CommandModeReq.ANY }.forEach { spec ->
            sb.appendLine("  ${spec.syntax.padEnd(20)} ${spec.shortHelp}")
        }
        sb.appendLine()
        sb.appendLine("MTK DA & AUTHORIZATION COMMANDS")
        ALL.filter { it.requiresMode == CommandModeReq.MTK_DA || it.name == "da schema" || it.name == "auth status" }.forEach { spec ->
            sb.appendLine("  ${spec.syntax.padEnd(28)} ${spec.shortHelp}")
        }
        sb.appendLine()
        sb.append("Tip: Leading 'fastboot' is optional. History persists across restarts (50 cmds).")
        return sb.toString()
    }
}
