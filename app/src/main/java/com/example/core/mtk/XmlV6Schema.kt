package com.example.core.mtk

import com.example.core.model.toHex32
import org.json.JSONObject

/**
 * User-configurable XML V6 command schema.
 * Only frame magic (`0xFEEEEEEF`) is pre-seeded; all XML command templates and dataType
 * identifiers default to `null` ("UNSET") so zero unverified XML requests are ever fabricated.
 */
data class XmlV6Schema(
    val magic: Int = XFlashCommandMap.MAGIC_LE_VERIFIED,
    val dataTypeProtocol: Int? = null,
    val dataTypeData: Int? = null,
    val commands: Map<String, String?> = defaultEmptyCommands()
) {
    fun templateFor(key: String): String? = commands[key]?.takeIf { it.isNotBlank() && !it.equals("UNSET", ignoreCase = true) }

    fun missingCommands(): List<String> {
        val missing = mutableListOf<String>()
        if (dataTypeProtocol == null) missing.add("DATA_TYPE_PROTOCOL")
        if (dataTypeData == null) missing.add("DATA_TYPE_DATA")
        REQUIRED_KEYS.forEach { key ->
            if (templateFor(key) == null) missing.add(key)
        }
        return missing
    }

    fun configuredEntries(): List<Pair<String, String>> = buildList {
        add("MAGIC" to magic.toHex32())
        add("DATA_TYPE_PROTOCOL" to (dataTypeProtocol?.toHex32() ?: "UNSET"))
        add("DATA_TYPE_DATA" to (dataTypeData?.toHex32() ?: "UNSET"))
        REQUIRED_KEYS.forEach { key ->
            val v = templateFor(key)
            add(key to if (v != null) "CONFIGURED (${v.length} chars)" else "UNSET")
        }
    }

    fun configuredCount(): Pair<Int, Int> {
        val entries = configuredEntries()
        return entries.count { it.second != "UNSET" } to entries.size
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("MAGIC", magic.toHex32())
        obj.put("DATA_TYPE_PROTOCOL", dataTypeProtocol?.toHex32() ?: JSONObject.NULL)
        obj.put("DATA_TYPE_DATA", dataTypeData?.toHex32() ?: JSONObject.NULL)
        val cmdObj = JSONObject()
        REQUIRED_KEYS.forEach { key ->
            val t = templateFor(key)
            cmdObj.put(key, t ?: JSONObject.NULL)
        }
        obj.put("COMMANDS", cmdObj)
        return obj.toString(2)
    }

    companion object {
        const val MAX_JSON_BYTES = 1024 * 1024

        val REQUIRED_KEYS: List<String> = listOf(
            "notifyInitHw",
            "setHostInfo",
            "getSysProperty",
            "getHwInfo",
            "setEmi",
            "bootTo",
            "readPartition",
            "writePartition",
            "erasePartition",
            "readFlash",
            "writeFlash",
            "slaStart",
            "slaResponse",
            "reboot",
            "shutdown"
        )

        fun defaultEmptyCommands(): Map<String, String?> =
            REQUIRED_KEYS.associateWith { null }

        fun fromJson(json: String): Result<XmlV6Schema> = try {
            if (json.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
                return Result.failure(IllegalArgumentException("xml_v6_schema.json exceeds 1 MiB safety cap."))
            }
            val obj = JSONObject(json)
            fun optInt(key: String): Int? {
                if (!obj.has(key) || obj.isNull(key)) return null
                return when (val raw = obj.get(key)) {
                    is Number -> raw.toInt()
                    is String -> {
                        val s = raw.trim()
                        if (s.isEmpty() || s.equals("UNSET", ignoreCase = true)) null
                        else if (s.startsWith("0x", ignoreCase = true)) {
                            java.lang.Long.parseUnsignedLong(s.substring(2), 16).toInt()
                        } else s.toInt()
                    }
                    else -> null
                }
            }

            val cmdsObj = obj.optJSONObject("COMMANDS")
            val parsedCmds = linkedMapOf<String, String?>()
            REQUIRED_KEYS.forEach { key ->
                val raw = if (cmdsObj != null && cmdsObj.has(key) && !cmdsObj.isNull(key)) {
                    cmdsObj.optString(key, "").trim().ifEmpty { null }
                } else if (obj.has(key) && !obj.isNull(key)) {
                    obj.optString(key, "").trim().ifEmpty { null }
                } else null
                parsedCmds[key] = raw?.takeUnless { it.equals("UNSET", ignoreCase = true) }
            }

            Result.success(
                XmlV6Schema(
                    magic = optInt("MAGIC") ?: XFlashCommandMap.MAGIC_LE_VERIFIED,
                    dataTypeProtocol = optInt("DATA_TYPE_PROTOCOL"),
                    dataTypeData = optInt("DATA_TYPE_DATA"),
                    commands = parsedCmds
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }

        fun renderTemplate(template: String, params: Map<String, String>): String {
            var out = template
            params.forEach { (k, v) ->
                val escaped = v
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&apos;")
                out = out.replace("{{$k}}", escaped)
            }
            return out
        }
    }
}
