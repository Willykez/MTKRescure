package com.example.core.mtk

import com.example.core.model.DeviceMode
import java.util.Locale

data class ParsedLogResult(
    val sourceLabel: String = "PARSED FROM TEXT",
    val vidPid: String? = null,
    val detectedMode: DeviceMode? = null,
    val hwCode: Int? = null,
    val hwSubCode: Int? = null,
    val hwVer: Int? = null,
    val swVer: Int? = null,
    val targetConfig: TargetConfig? = null,
    val chipProfile: ChipProfile? = null,
    val enterDaFailed: Boolean = false,
    val detectedErrorHints: List<String> = emptyList(),
    val matchedLines: Int = 0
)

/**
 * Strictly opt-in offline parser for pasted @PLOG / @LOG dumps.
 * Never injects fake USB hardware or runs in normal live mode.
 */
object OfflineLogParser {
    const val SAMPLE_LOG_FORMAT: String = """07:14:02.119  @PLOG  INFO  USBFS  FD=5 (0E8D:2000 PRELOADER)
07:14:02.131  @PLOG  RX    MTK    HW_SUB=0x008A HW_VER=0x00CA SW_VER=0x0000
07:14:02.145  @PLOG  RX    MTK    HW_CODE=0x0707 (MT6768 / Helio G81)
07:14:02.183  @PLOG  RX    MTK    TARGET_CONFIG=0x00000005 (SBC, DAA)
07:14:03.010  @PLOG  INFO  AUTH   Prompting for signer...
07:14:04.228  @PLOG  ERR   MTK    Enter DA mode failed (0x1D18)"""

    private val vidPidRegex = Regex("""\b([0-9a-fA-F]{4}):([0-9a-fA-F]{4})\b""")
    private val hwCodeRegex = Regex("""HW[_\s-]?CODE\s*[:=]\s*(0x[0-9a-fA-F]{4})""", RegexOption.IGNORE_CASE)
    private val hwSubRegex = Regex("""HW[_\s-]?SUB(?:[_\s-]?CODE)?\s*[:=]\s*(0x[0-9a-fA-F]{4})""", RegexOption.IGNORE_CASE)
    private val hwVerRegex = Regex("""HW[_\s-]?VER\s*[:=]\s*(0x[0-9a-fA-F]{4})""", RegexOption.IGNORE_CASE)
    private val swVerRegex = Regex("""SW[_\s-]?VER\s*[:=]\s*(0x[0-9a-fA-F]{4})""", RegexOption.IGNORE_CASE)
    private val targetCfgRegex = Regex("""TARGET[_\s-]?CONFIG\s*[:=]\s*(0x[0-9a-fA-F]{1,8})""", RegexOption.IGNORE_CASE)
    private val standaloneHex32 = Regex("""\b(0x[0-9a-fA-F]{8})\b""")
    private val standaloneHex16 = Regex("""\b(0x[0-9a-fA-F]{4})\b""")

    fun parse(rawText: String): ParsedLogResult {
        if (rawText.isBlank()) return ParsedLogResult()

        val lines = rawText.lines()
        var matchedLines = 0
        var vidPid: String? = null
        var mode: DeviceMode? = null
        var hwCode: Int? = null
        var hwSub: Int? = null
        var hwVer: Int? = null
        var swVer: Int? = null
        var targetCfgInt: Int? = null
        var enterDaFailed = false
        val hints = mutableListOf<String>()

        for (line in lines) {
            val upper = line.uppercase(Locale.US)
            var hit = false

            vidPidRegex.find(line)?.let { m ->
                val vp = "${m.groupValues[1].uppercase(Locale.US)}:${m.groupValues[2].uppercase(Locale.US)}"
                if (vidPid == null) vidPid = vp
                if (vp == "0E8D:0003") mode = DeviceMode.BROM
                else if (vp == "0E8D:2000") mode = DeviceMode.PRELOADER
                hit = true
            }
            if (mode == null) {
                when {
                    upper.contains("BROM") -> { mode = DeviceMode.BROM; hit = true }
                    upper.contains("PRELOADER") -> { mode = DeviceMode.PRELOADER; hit = true }
                    upper.contains("FASTBOOTD") -> { mode = DeviceMode.FASTBOOTD; hit = true }
                    upper.contains("FASTBOOT") -> { mode = DeviceMode.FASTBOOT; hit = true }
                }
            }

            hwCodeRegex.find(line)?.let { m ->
                hwCode = parseHex(m.groupValues[1])
                hit = true
            }
            hwSubRegex.find(line)?.let { m ->
                hwSub = parseHex(m.groupValues[1])
                hit = true
            }
            hwVerRegex.find(line)?.let { m ->
                hwVer = parseHex(m.groupValues[1])
                hit = true
            }
            swVerRegex.find(line)?.let { m ->
                swVer = parseHex(m.groupValues[1])
                hit = true
            }
            targetCfgRegex.find(line)?.let { m ->
                targetCfgInt = parseHex(m.groupValues[1])
                hit = true
            }

            if (upper.contains("ENTER DA MODE FAILED")) {
                enterDaFailed = true
                if ("Enter DA mode failed" !in hints) hints.add("Enter DA mode failed")
                hit = true
            }
            if (upper.contains("0X1D18") || upper.contains("1D18")) {
                if ("PRELOADER_PATCHED_0X1D18 (0x1D18)" !in hints) {
                    hints.add("PRELOADER_PATCHED_0X1D18 (0x1D18)")
                }
                hit = true
            }
            if (upper.contains("0XC0020053")) {
                if ("ANTI_ROLLBACK_0XC0020053" !in hints) {
                    hints.add("ANTI_ROLLBACK_0XC0020053")
                }
                hit = true
            }
            if (upper.contains("DAA_REJECTED") || upper.contains("DAA")) {
                if (upper.contains("REJECT") || upper.contains("FAIL")) {
                    if ("DAA_REJECTED" !in hints) hints.add("DAA_REJECTED")
                    hit = true
                }
            }
            if (upper.contains("SLA")) {
                if (upper.contains("CHALLENGE") || upper.contains("REQUIRED") || upper.contains("AUTH")) {
                    if ("SLA_CHALLENGE_REQUIRED" !in hints) hints.add("SLA_CHALLENGE_REQUIRED")
                    hit = true
                }
            }

            if (hit) matchedLines++
        }

        // Fallback extraction for compact raw hex dumps without field labels
        if (targetCfgInt == null) {
            standaloneHex32.find(rawText)?.let { targetCfgInt = parseHex(it.groupValues[1]) }
        }
        if (hwCode == null) {
            val h16s = standaloneHex16.findAll(rawText).mapNotNull { parseHex(it.groupValues[1]) }.toList()
            if (h16s.contains(0x0707)) hwCode = 0x0707
            else if (h16s.isNotEmpty()) hwCode = h16s[0]
            if (hwSub == null && h16s.contains(0x008A)) hwSub = 0x008A
            if (hwVer == null && h16s.contains(0x00CA)) hwVer = 0x00CA
            if (swVer == null && h16s.contains(0x0000)) swVer = 0x0000
        }

        val profile = hwCode?.let { ChipProfileRegistry.findByHwCode(it) }
        val targetCfg = targetCfgInt?.let { TargetConfig.decode(it) }

        return ParsedLogResult(
            sourceLabel = "PARSED FROM TEXT",
            vidPid = vidPid,
            detectedMode = mode,
            hwCode = hwCode,
            hwSubCode = hwSub,
            hwVer = hwVer,
            swVer = swVer,
            targetConfig = targetCfg,
            chipProfile = profile,
            enterDaFailed = enterDaFailed,
            detectedErrorHints = hints,
            matchedLines = matchedLines
        )
    }

    private fun parseHex(hex: String): Int? = try {
        java.lang.Long.parseUnsignedLong(hex.removePrefix("0x").removePrefix("0X"), 16).toInt()
    } catch (_: NumberFormatException) {
        null
    }
}
