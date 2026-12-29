package com.example.core.fastboot

import java.util.Locale

sealed interface ParsedTerminalCommand {
    data class Boot(val fileRef: String) : ParsedTerminalCommand
    data class Flash(
        val partition: String,
        val fileRef: String,
        val disableVerity: Boolean = false,
        val disableVerification: Boolean = false
    ) : ParsedTerminalCommand

    data class Erase(val partition: String) : ParsedTerminalCommand
    data class GetVar(val name: String) : ParsedTerminalCommand
    data class SetActive(val slot: String) : ParsedTerminalCommand
    data object ContinueBoot : ParsedTerminalCommand
    data class Reboot(val target: String?) : ParsedTerminalCommand
    data object PowerDown : ParsedTerminalCommand
    data class Oem(val args: String) : ParsedTerminalCommand
    data class SnapshotUpdate(val action: String) : ParsedTerminalCommand
    data class CreateLogicalPartition(val name: String, val size: String) : ParsedTerminalCommand
    data class DeleteLogicalPartition(val name: String) : ParsedTerminalCommand
    data class ResizeLogicalPartition(val name: String, val size: String) : ParsedTerminalCommand
    data class Flashing(val subcommand: String) : ParsedTerminalCommand

    data object Help : ParsedTerminalCommand
    data object Clear : ParsedTerminalCommand
    data object History : ParsedTerminalCommand
    data object Devices : ParsedTerminalCommand
    data object Pwd : ParsedTerminalCommand
    data object Drives : ParsedTerminalCommand
    data class Cd(val path: String?) : ParsedTerminalCommand
    data class Ls(val path: String?) : ParsedTerminalCommand
    data class Inspect(val fileRef: String) : ParsedTerminalCommand
    data class Hash(val fileRef: String) : ParsedTerminalCommand
    data object Attach : ParsedTerminalCommand
    data object AdbUnsupported : ParsedTerminalCommand
    data class Unknown(val raw: String, val message: String) : ParsedTerminalCommand
}

object FastbootCommandParser {
    val HELP_TEXT: String = """
        USB FASTBOOT COMMANDS
          getvar all | getvar <name>
          boot <file.img>
          flash [--disable-verity] [--disable-verification] <partition> <file.img>
          erase <partition>
          set_active a | b
          continue
          reboot [bootloader | fastboot | recovery]
          powerdown
          oem <args>
          snapshot-update cancel | merge
          create-logical-partition <name> <size>
          delete-logical-partition <name>
          resize-logical-partition <name> <size>
          flashing get_unlock_ability | unlock | unlock_critical | lock

        LOCAL FILE & UTILITY COMMANDS
          ls [dir]            List files in current directory
          cd [dir | sd | ..]  Change directory (supports microSD/USB)
          pwd                 Show current directory
          drives              List mounted internal & microSD/USB drives
          inspect <file>      Inspect header magic & size
          hash <file>         Compute streaming SHA-256
          attach              Open in-app file browser
          devices             Show connected USB target
          history             Show recent command history
          clear               Clear terminal output
          help                Show this reference

        Tip: Leading 'fastboot' is optional. Oversized images auto-split via SparseSplitter when max-download-size is known.
    """.trimIndent()

    val COMPLETION_VOCABULARY: List<String> = listOf(
        "getvar all",
        "getvar product",
        "getvar unlocked",
        "getvar current-slot",
        "getvar is-userspace",
        "getvar max-download-size",
        "getvar secure",
        "getvar slot-count",
        "boot ",
        "flash boot ",
        "flash vendor_boot ",
        "flash recovery ",
        "flash vbmeta ",
        "flash --disable-verity --disable-verification vbmeta ",
        "erase ",
        "set_active a",
        "set_active b",
        "continue",
        "reboot",
        "reboot bootloader",
        "reboot fastboot",
        "reboot recovery",
        "powerdown",
        "oem ",
        "snapshot-update cancel",
        "snapshot-update merge",
        "create-logical-partition ",
        "delete-logical-partition ",
        "resize-logical-partition ",
        "flashing get_unlock_ability",
        "flashing unlock",
        "flashing unlock_critical",
        "flashing lock",
        "ls",
        "cd ",
        "cd sd",
        "pwd",
        "drives",
        "inspect ",
        "hash ",
        "attach",
        "devices",
        "history",
        "clear",
        "help"
    )

    fun tokenize(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaping = false
        var hasToken = false

        for (ch in input) {
            when {
                escaping -> {
                    current.append(ch)
                    escaping = false
                    hasToken = true
                }
                ch == '\\' && !inSingle -> {
                    escaping = true
                    hasToken = true
                }
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    hasToken = true
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    hasToken = true
                }
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (hasToken) {
                        tokens.add(current.toString())
                        current.setLength(0)
                        hasToken = false
                    }
                }
                else -> {
                    current.append(ch)
                    hasToken = true
                }
            }
        }
        if (escaping) current.append('\\')
        if (hasToken) tokens.add(current.toString())
        return tokens
    }

    fun parse(rawInput: String): ParsedTerminalCommand {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ParsedTerminalCommand.Unknown("", "Empty command.")

        val rawTokens = tokenize(trimmed)
        if (rawTokens.isEmpty()) return ParsedTerminalCommand.Unknown(trimmed, "Empty command.")

        val firstLower = rawTokens[0].lowercase(Locale.US)
        if (firstLower == "adb") {
            return ParsedTerminalCommand.AdbUnsupported
        }

        val tokens = if (firstLower == "fastboot") rawTokens.drop(1) else rawTokens
        if (tokens.isEmpty()) return ParsedTerminalCommand.Help

        val verb = tokens[0].lowercase(Locale.US)
        val rest = tokens.drop(1)

        // Support raw wire colon syntax too (e.g. getvar:all, set_active:a, reboot-bootloader)
        if (verb.startsWith("getvar:")) {
            val name = tokens[0].substringAfter(':').ifBlank { rest.joinToString(" ") }
            return if (name.isBlank()) {
                ParsedTerminalCommand.Unknown(trimmed, "Usage: getvar <name|all>")
            } else {
                ParsedTerminalCommand.GetVar(name)
            }
        }
        if (verb.startsWith("set_active:")) {
            val slot = tokens[0].substringAfter(':').trim().lowercase(Locale.US).removePrefix("_")
            return ParsedTerminalCommand.SetActive(slot)
        }
        if (verb == "reboot-bootloader") return ParsedTerminalCommand.Reboot("bootloader")
        if (verb == "reboot-fastboot") return ParsedTerminalCommand.Reboot("fastboot")
        if (verb == "reboot-recovery") return ParsedTerminalCommand.Reboot("recovery")
        if (verb.startsWith("erase:")) {
            val part = tokens[0].substringAfter(':').trim()
            return if (part.isEmpty()) {
                ParsedTerminalCommand.Unknown(trimmed, "Usage: erase <partition>")
            } else {
                ParsedTerminalCommand.Erase(part)
            }
        }

        return when (verb) {
            "help", "?" -> ParsedTerminalCommand.Help
            "clear", "cls" -> ParsedTerminalCommand.Clear
            "history" -> ParsedTerminalCommand.History
            "devices" -> ParsedTerminalCommand.Devices
            "pwd" -> ParsedTerminalCommand.Pwd
            "drives", "volumes", "sdcard", "sd" -> ParsedTerminalCommand.Drives
            "cd" -> ParsedTerminalCommand.Cd(rest.joinToString(" ").ifBlank { null })
            "ls", "dir" -> ParsedTerminalCommand.Ls(rest.joinToString(" ").ifBlank { null })
            "attach" -> ParsedTerminalCommand.Attach
            "inspect", "magic" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: inspect <file>")
                } else {
                    ParsedTerminalCommand.Inspect(rest.joinToString(" "))
                }
            }
            "hash", "sha256", "sha256sum" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: hash <file>")
                } else {
                    ParsedTerminalCommand.Hash(rest.joinToString(" "))
                }
            }
            "getvar" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: getvar <name|all>")
                } else {
                    ParsedTerminalCommand.GetVar(rest.joinToString(" "))
                }
            }
            "boot" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: boot <file.img>  (Tap FILE to attach)")
                } else {
                    ParsedTerminalCommand.Boot(rest.joinToString(" "))
                }
            }
            "flash" -> {
                var disableVerity = false
                var disableVerification = false
                val positional = mutableListOf<String>()
                for (t in rest) {
                    when (t.lowercase(Locale.US)) {
                        "--disable-verity" -> disableVerity = true
                        "--disable-verification" -> disableVerification = true
                        else -> positional.add(t)
                    }
                }
                if (positional.size < 2) {
                    ParsedTerminalCommand.Unknown(
                        trimmed,
                        "Usage: flash [--disable-verity] [--disable-verification] <partition> <file.img>"
                    )
                } else {
                    ParsedTerminalCommand.Flash(
                        partition = positional[0],
                        fileRef = positional.drop(1).joinToString(" "),
                        disableVerity = disableVerity,
                        disableVerification = disableVerification
                    )
                }
            }
            "erase" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: erase <partition>")
                } else {
                    ParsedTerminalCommand.Erase(rest[0])
                }
            }
            "set_active" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: set_active <a|b>")
                } else {
                    ParsedTerminalCommand.SetActive(rest[0].lowercase(Locale.US).removePrefix("_"))
                }
            }
            "continue" -> ParsedTerminalCommand.ContinueBoot
            "reboot" -> ParsedTerminalCommand.Reboot(rest.firstOrNull()?.lowercase(Locale.US))
            "powerdown", "poweroff" -> ParsedTerminalCommand.PowerDown
            "oem" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: oem <args>")
                } else {
                    ParsedTerminalCommand.Oem(rest.joinToString(" "))
                }
            }
            "snapshot-update" -> {
                val action = rest.firstOrNull()?.lowercase(Locale.US).orEmpty()
                if (action == "cancel" || action == "merge") {
                    ParsedTerminalCommand.SnapshotUpdate(action)
                } else {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: snapshot-update <cancel|merge>")
                }
            }
            "create-logical-partition" -> {
                if (rest.size < 2) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: create-logical-partition <name> <size>")
                } else {
                    ParsedTerminalCommand.CreateLogicalPartition(rest[0], rest[1])
                }
            }
            "delete-logical-partition" -> {
                if (rest.isEmpty()) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: delete-logical-partition <name>")
                } else {
                    ParsedTerminalCommand.DeleteLogicalPartition(rest[0])
                }
            }
            "resize-logical-partition" -> {
                if (rest.size < 2) {
                    ParsedTerminalCommand.Unknown(trimmed, "Usage: resize-logical-partition <name> <size>")
                } else {
                    ParsedTerminalCommand.ResizeLogicalPartition(rest[0], rest[1])
                }
            }
            "flashing" -> {
                val sub = rest.firstOrNull()?.lowercase(Locale.US).orEmpty()
                if (sub in setOf("get_unlock_ability", "unlock", "unlock_critical", "lock")) {
                    ParsedTerminalCommand.Flashing(sub)
                } else {
                    ParsedTerminalCommand.Unknown(
                        trimmed,
                        "Usage: flashing <get_unlock_ability|unlock|unlock_critical|lock>"
                    )
                }
            }
            else -> ParsedTerminalCommand.Unknown(
                trimmed,
                "Unknown command '${tokens[0]}'. Type 'help' for supported commands."
            )
        }
    }

    fun quoteIfNeeded(value: String): String {
        return if (value.any { it.isWhitespace() || it == '\'' || it == '"' }) {
            "'${value.replace("'", "")}'"
        } else {
            value
        }
    }
}
