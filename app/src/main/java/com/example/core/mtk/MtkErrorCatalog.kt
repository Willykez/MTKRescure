package com.example.core.mtk

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class MtkErrorEntry(
    val code: Long,
    val name: String,
    val description: String,
    val nextStep: String = "",
    val builtIn: Boolean = false
) {
    val hexCode: String
        get() = formatCode(code)

    companion object {
        fun formatCode(code: Long): String {
            val u = code and 0xFFFFFFFFL
            return if (u <= 0xFFFFL) String.format(Locale.US, "0x%04X", u)
            else String.format(Locale.US, "0x%08X", u)
        }
    }
}

data class MtkErrorDescription(
    val code: Long,
    val known: Boolean,
    val name: String,
    val description: String,
    val nextStep: String,
    val leHex: String,
    val beHex: String
) {
    val summaryLine: String
        get() = if (known) {
            "${MtkErrorEntry.formatCode(code)} [$name]: $description"
        } else {
            "${MtkErrorEntry.formatCode(code)} [UNKNOWN] (LE=$leHex, BE=$beHex) — $description"
        }
}

/**
 * Extensible MediaTek status/error dictionary backed by `filesDir/mtk_errors.json`.
 * Pre-seeds ONLY verified constants established in this project:
 *   - 0x0000 (STATUS_OK)
 *   - 0x1D18 (Patched Preloader / upload rejected)
 *   - 0xC0020053 (Anti-rollback blocked)
 * All other codes must be imported by the user as verified JSON.
 */
class MtkErrorCatalog(private val storageFile: File) {

    @Volatile
    private var userEntries: Map<Long, MtkErrorEntry> = emptyMap()

    init {
        reload()
    }

    fun reload() {
        if (!storageFile.exists()) {
            userEntries = emptyMap()
            return
        }
        runCatching {
            if (storageFile.length() > MAX_JSON_BYTES) return
            val parsed = parseJson(storageFile.readText(Charsets.UTF_8)).getOrNull() ?: return
            userEntries = parsed
            publishGlobalEntries(parsed)
        }
    }

    fun allEntries(): List<MtkErrorEntry> =
        (BUILT_IN_ENTRIES + userEntries).values.sortedBy { it.code }

    fun userEntryCount(): Int = userEntries.size

    fun builtInCount(): Int = BUILT_IN_ENTRIES.size

    fun describe(code: Long): MtkErrorDescription {
        val unsigned = code and 0xFFFFFFFFL
        val entry = userEntries[unsigned] ?: BUILT_IN_ENTRIES[unsigned]
        return buildDescription(unsigned, entry)
    }

    fun importJson(jsonText: String): Result<Int> {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_JSON_BYTES) {
            return Result.failure(IllegalArgumentException("mtk_errors.json exceeds 1 MiB safety limit."))
        }
        return parseJson(jsonText).mapCatching { entries ->
            storageFile.parentFile?.mkdirs()
            val serialized = exportEntriesJson(entries.values.sortedBy { it.code })
            storageFile.writeText(serialized, Charsets.UTF_8)
            userEntries = entries
            publishGlobalEntries(entries)
            entries.size
        }
    }

    fun exportJson(): String = exportEntriesJson(allEntries())

    fun clearUserEntries() {
        if (storageFile.exists()) {
            runCatching { storageFile.delete() }
        }
        userEntries = emptyMap()
        publishGlobalEntries(emptyMap())
    }

    companion object {
        const val FILE_NAME = "mtk_errors.json"
        const val MAX_JSON_BYTES = 1024 * 1024
        const val MAX_ENTRIES = 4096

        val BUILT_IN_ENTRIES: Map<Long, MtkErrorEntry> = linkedMapOf(
            0x0000L to MtkErrorEntry(
                code = 0x0000L,
                name = "STATUS_OK",
                description = "Operation succeeded.",
                nextStep = "Continue normally.",
                builtIn = true
            ),
            0x1D18L to MtkErrorEntry(
                code = 0x1D18L,
                name = "PRELOADER_PATCHED",
                description = "Patched Preloader / upload rejected (0x1D18) — firmware security blocked unauthenticated DA upload.",
                nextStep = "Check Fastboot/fastbootd access or supply an OEM-signed DA/.auth bundle.",
                builtIn = true
            ),
            0xC0020053L to MtkErrorEntry(
                code = 0xC0020053L,
                name = "ANTI_ROLLBACK",
                description = "DA blocked by anti-rollback (0xC0020053).",
                nextStep = "Use a newer DA or signed package matching or exceeding the device anti-rollback index.",
                builtIn = true
            )
        )

        private val globalUserEntries = ConcurrentHashMap<Long, MtkErrorEntry>()

        private fun publishGlobalEntries(entries: Map<Long, MtkErrorEntry>) {
            globalUserEntries.clear()
            globalUserEntries.putAll(entries)
        }

        /** Static lookup usable from protocol engines and `MtkError` without passing Context. */
        fun describe(code: Long): MtkErrorDescription {
            val unsigned = code and 0xFFFFFFFFL
            val entry = globalUserEntries[unsigned] ?: BUILT_IN_ENTRIES[unsigned]
            return buildDescription(unsigned, entry)
        }

        fun parseCodeToken(token: String): Long? {
            val clean = token.trim()
            if (clean.isEmpty()) return null
            return try {
                when {
                    clean.startsWith("0x", ignoreCase = true) ->
                        java.lang.Long.parseUnsignedLong(clean.substring(2), 16) and 0xFFFFFFFFL
                    clean.all { it.isDigit() } ->
                        java.lang.Long.parseUnsignedLong(clean, 10) and 0xFFFFFFFFL
                    clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } ->
                        java.lang.Long.parseUnsignedLong(clean, 16) and 0xFFFFFFFFL
                    else -> null
                }
            } catch (_: NumberFormatException) {
                null
            }
        }

        fun templateJson(): String {
            val root = JSONObject()
            root.put("schema", "mtkrescue-error-catalog-v1")
            root.put("note", "Add verified MediaTek status codes (hex strings or integers). Unknown codes display raw LE/BE hex.")
            val arr = JSONArray()
            BUILT_IN_ENTRIES.values.forEach { entry ->
                arr.put(
                    JSONObject()
                        .put("code", entry.hexCode)
                        .put("name", entry.name)
                        .put("description", entry.description)
                        .put("nextStep", entry.nextStep)
                )
            }
            root.put("entries", arr)
            return root.toString(2)
        }

        private fun buildDescription(unsigned: Long, entry: MtkErrorEntry?): MtkErrorDescription {
            val leBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(unsigned.toInt()).array()
            val beInt = ByteBuffer.wrap(leBuf).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val leHex = String.format(Locale.US, "0x%08X", unsigned)
            val beHex = String.format(Locale.US, "0x%08X", beInt)
            return if (entry != null) {
                MtkErrorDescription(
                    code = unsigned,
                    known = true,
                    name = entry.name,
                    description = entry.description,
                    nextStep = entry.nextStep.ifBlank { "Inspect Logs for surrounding TX/RX frames." },
                    leHex = leHex,
                    beHex = beHex
                )
            } else {
                MtkErrorDescription(
                    code = unsigned,
                    known = false,
                    name = "UNKNOWN",
                    description = "Not in error catalog. Import a verified mtk_errors.json in Settings.",
                    nextStep = "Check Settings -> Protocol & Reference Maps -> mtk_errors.json to import verified codes.",
                    leHex = leHex,
                    beHex = beHex
                )
            }
        }

        fun parseJson(jsonText: String): Result<Map<Long, MtkErrorEntry>> = runCatching {
            val trimmed = jsonText.trim()
            val out = linkedMapOf<Long, MtkErrorEntry>()
            if (trimmed.startsWith("[")) {
                parseEntryArray(JSONArray(trimmed), out)
            } else {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("entries")
                if (arr != null) {
                    parseEntryArray(arr, out)
                } else {
                    val mapObj = root.optJSONObject("codes") ?: root
                    val keys = mapObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (key == "schema" || key == "note") continue
                        val code = parseCodeToken(key) ?: continue
                        val rawVal = mapObj.opt(key)
                        val entry = when (rawVal) {
                            is JSONObject -> MtkErrorEntry(
                                code = code,
                                name = rawVal.optString("name", "ERR_${MtkErrorEntry.formatCode(code)}"),
                                description = rawVal.optString("description", rawVal.optString("message", "")),
                                nextStep = rawVal.optString("nextStep", "")
                            )
                            is String -> MtkErrorEntry(
                                code = code,
                                name = "CODE_${MtkErrorEntry.formatCode(code)}",
                                description = rawVal
                            )
                            null -> continue
                            else -> continue
                        }
                        if (out.size >= MAX_ENTRIES) {
                            throw IllegalArgumentException("Catalog exceeds maximum entry limit ($MAX_ENTRIES).")
                        }
                        out[code] = entry
                    }
                }
            }
            if (out.isEmpty()) {
                throw IllegalArgumentException("No valid error code entries found in JSON.")
            }
            out
        }

        private fun parseEntryArray(arr: JSONArray, out: MutableMap<Long, MtkErrorEntry>) {
            require(arr.length() <= MAX_ENTRIES) { "Catalog exceeds maximum entry limit ($MAX_ENTRIES)." }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val codeAny = obj.opt("code") ?: continue
                val code = when (codeAny) {
                    is Number -> codeAny.toLong() and 0xFFFFFFFFL
                    is String -> parseCodeToken(codeAny)
                    else -> null
                } ?: continue
                val desc = obj.optString("description", obj.optString("message", "")).trim()
                val name = obj.optString("name", "ERR_${MtkErrorEntry.formatCode(code)}").trim()
                val nextStep = obj.optString("nextStep", "").trim()
                out[code] = MtkErrorEntry(
                    code = code,
                    name = name.ifEmpty { "ERR_${MtkErrorEntry.formatCode(code)}" },
                    description = desc.ifEmpty { name },
                    nextStep = nextStep
                )
            }
        }

        private fun exportEntriesJson(entries: List<MtkErrorEntry>): String {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("code", e.hexCode)
                        .put("name", e.name)
                        .put("description", e.description)
                        .put("nextStep", e.nextStep)
                )
            }
            return JSONObject()
                .put("schema", "mtkrescue-error-catalog-v1")
                .put("entries", arr)
                .toString(2)
        }
    }
}
