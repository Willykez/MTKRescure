package com.example.core.mtk

import android.content.Context
import android.content.SharedPreferences
import com.example.core.model.parseFlexibleLong
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Hardware profile for a MediaTek SoC identified by its 16-bit HW_CODE.
 *
 * Register and payload addresses are nullable so that unknown SoCs NEVER
 * receive guessed or unverified watchdog/UART/payload addresses.
 * When [daPayloadAddr] is null, callers must read the load address from the
 * user's loaded DA entry header.
 */
data class ChipProfile(
    val hwCode: Int,
    val name: String,
    val family: String,
    val watchdog: Long? = null,
    val uart: Long? = null,
    val bromPayloadAddr: Long? = null,
    val daPayloadAddr: Long? = null,
    val plPayloadAddr: Long? = null,
    val var1: Int? = null,
    val isVerifiedBuiltIn: Boolean = false,
    val isCustomImported: Boolean = false
) {
    val isGenericUnknown: Boolean
        get() = !isVerifiedBuiltIn && !isCustomImported
}

/**
 * Extensible, universal MediaTek chipset profile registry.
 *
 * Built-in verified entries currently include:
 * - `0x0707`: MT6768 / MT6769 (Helio P65 / G80 / G81 / G85 family)
 *
 * Any other `HW_CODE` resolves cleanly to [unknownMtk] without inventing
 * unverified register addresses. Users can import/export custom JSON profiles
 * (e.g., converted from mtkclient's `brom_config.py`) for any MediaTek SoC.
 */
object ChipProfileRegistry {

    private const val PREFS_NAME = "mtkrescue_chip_profiles"
    private const val KEY_CUSTOM_JSON = "custom_profiles_json"
    private const val MAX_JSON_BYTES = 1024 * 1024 // 1 MiB safety cap
    private const val MAX_PROFILES = 512

    val MT6768 = ChipProfile(
        hwCode = 0x0707,
        name = "MT6768 / MT6769",
        family = "Helio P65 / G80 / G81 / G85",
        watchdog = 0x10007000L,
        uart = 0x11002000L,
        bromPayloadAddr = 0x00100A00L,
        daPayloadAddr = 0x00201000L,
        plPayloadAddr = 0x40001000L,
        var1 = 0x0A,
        isVerifiedBuiltIn = true,
        isCustomImported = false
    )

    private val builtInProfiles: List<ChipProfile> = listOf(MT6768)

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _customProfiles = MutableStateFlow<List<ChipProfile>>(emptyList())
    val customProfiles: StateFlow<List<ChipProfile>> = _customProfiles.asStateFlow()

    private val _allProfiles = MutableStateFlow<List<ChipProfile>>(builtInProfiles)
    val allProfiles: StateFlow<List<ChipProfile>> = _allProfiles.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        val saved = prefs?.getString(KEY_CUSTOM_JSON, null)
        if (!saved.isNullOrBlank()) {
            parseProfilesJson(saved).onSuccess { parsed ->
                synchronized(this) {
                    _customProfiles.value = parsed
                    rebuildMergedList()
                }
            }
        }
    }

    fun builtInCount(): Int = builtInProfiles.size

    fun customCount(): Int = _customProfiles.value.size

    /**
     * Looks up a verified built-in or user-imported profile for [hwCode].
     * Custom imported entries take precedence over built-ins so users can update fields.
     */
    fun findByHwCode(hwCode: Int): ChipProfile? {
        val masked = hwCode and 0xFFFF
        return _customProfiles.value.firstOrNull { it.hwCode == masked }
            ?: builtInProfiles.firstOrNull { it.hwCode == masked }
    }

    /**
     * Returns a verified/custom profile if known, or a clean generic [unknownMtk]
     * profile with NO guessed register addresses.
     */
    fun resolveOrGeneric(hwCode: Int): ChipProfile =
        findByHwCode(hwCode) ?: unknownMtk(hwCode)

    /**
     * Generic fallback profile for any MediaTek SoC without a verified entry.
     * Leaves all hardware register/payload addresses strictly null.
     */
    fun unknownMtk(hwCode: Int): ChipProfile {
        val masked = hwCode and 0xFFFF
        return ChipProfile(
            hwCode = masked,
            name = "UNKNOWN_MTK (${masked.toHex16()})",
            family = "Generic MediaTek — DA address read from DA header",
            watchdog = null,
            uart = null,
            bromPayloadAddr = null,
            daPayloadAddr = null,
            plPayloadAddr = null,
            var1 = null,
            isVerifiedBuiltIn = false,
            isCustomImported = false
        )
    }

    /**
     * Safely parses and merges custom profiles from JSON text.
     * Accepted shapes:
     * 1. Array of profile objects: `[ { "hw_code": "0x0816", "name": "...", ... } ]`
     * 2. Object wrapper: `{ "profiles": [ ... ] }`
     * 3. Object keyed by hex HW_CODE: `{ "0x0816": { "name": "...", ... } }`
     *
     * Missing register addresses remain `null` — never invented.
     */
    fun importFromJson(jsonText: String): Result<Int> {
        val parsed = parseProfilesJson(jsonText).getOrElse { return Result.failure(it) }
        if (parsed.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid MediaTek chip profiles found in JSON."))
        }
        synchronized(this) {
            val merged = LinkedHashMap<Int, ChipProfile>()
            _customProfiles.value.forEach { merged[it.hwCode] = it }
            parsed.forEach { merged[it.hwCode] = it }
            if (merged.size > MAX_PROFILES) {
                return Result.failure(IllegalArgumentException("Profile count exceeds safety limit ($MAX_PROFILES)."))
            }
            val list = merged.values.sortedBy { it.hwCode }
            _customProfiles.value = list
            rebuildMergedList()
            persistCustomList(list)
        }
        return Result.success(parsed.size)
    }

    /**
     * Removes all user-imported custom profiles while keeping built-in verified entries.
     */
    fun clearCustomProfiles() {
        synchronized(this) {
            _customProfiles.value = emptyList()
            rebuildMergedList()
            prefs?.edit()?.remove(KEY_CUSTOM_JSON)?.apply()
        }
    }

    /**
     * Exports chip profiles to a readable, portable `chip_profiles.json` string.
     * Null register addresses are omitted so exported files never fabricate addresses.
     */
    fun exportToJson(includeBuiltIn: Boolean = true): String {
        val list = if (includeBuiltIn) _allProfiles.value else _customProfiles.value
        val arr = JSONArray()
        for (p in list) {
            val obj = JSONObject().apply {
                put("hw_code", p.hwCode.toHex16())
                put("name", p.name)
                put("family", p.family)
                p.watchdog?.let { put("watchdog", it.toHex32()) }
                p.uart?.let { put("uart", it.toHex32()) }
                p.bromPayloadAddr?.let { put("brom_payload_addr", it.toHex32()) }
                p.daPayloadAddr?.let { put("da_payload_addr", it.toHex32()) }
                p.plPayloadAddr?.let { put("pl_payload_addr", it.toHex32()) }
                p.var1?.let { put("var1", "0x%02X".format(Locale.US, it and 0xFF)) }
            }
            arr.put(obj)
        }
        return JSONObject().put("profiles", arr).toString(2)
    }

    /**
     * Pure parser exposed for testing and validation without mutating registry state.
     */
    fun parseProfilesJson(rawText: String): Result<List<ChipProfile>> = try {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("JSON input is empty.")
        }
        if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
            throw IllegalArgumentException("chip_profiles.json exceeds 1 MiB safety limit.")
        }

        val out = mutableListOf<ChipProfile>()
        when {
            trimmed.startsWith("[") -> {
                val arr = JSONArray(trimmed)
                if (arr.length() > MAX_PROFILES) {
                    throw IllegalArgumentException("Too many profiles (${arr.length()} > $MAX_PROFILES).")
                }
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                        ?: throw IllegalArgumentException("Entry #$i is not a JSON object.")
                    out.add(parseSingleProfile(obj, fallbackHwCode = null, index = i))
                }
            }
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                val profilesArr = root.optJSONArray("profiles")
                if (profilesArr != null) {
                    if (profilesArr.length() > MAX_PROFILES) {
                        throw IllegalArgumentException("Too many profiles (${profilesArr.length()} > $MAX_PROFILES).")
                    }
                    for (i in 0 until profilesArr.length()) {
                        val obj = profilesArr.optJSONObject(i)
                            ?: throw IllegalArgumentException("Entry #$i is not a JSON object.")
                        out.add(parseSingleProfile(obj, fallbackHwCode = null, index = i))
                    }
                } else {
                    val keys = root.keys()
                    var idx = 0
                    while (keys.hasNext()) {
                        if (idx >= MAX_PROFILES) {
                            throw IllegalArgumentException("Too many profiles (> $MAX_PROFILES).")
                        }
                        val key = keys.next()
                        val keyHw = parseHwCode(key)
                            ?: throw IllegalArgumentException("Invalid HW_CODE key: '$key'")
                        val obj = root.optJSONObject(key)
                            ?: throw IllegalArgumentException("Value for '$key' is not a JSON object.")
                        out.add(parseSingleProfile(obj, fallbackHwCode = keyHw, index = idx))
                        idx++
                    }
                }
            }
            else -> throw IllegalArgumentException("JSON must start with '{' or '['.")
        }
        Result.success(out)
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun parseSingleProfile(
        obj: JSONObject,
        fallbackHwCode: Int?,
        index: Int
    ): ChipProfile {
        val rawHw = readOptionalStringOrLong(obj, "hw_code", "hwCode")
        val hwCode = (if (rawHw != null) parseHwCode(rawHw) else fallbackHwCode)
            ?: throw IllegalArgumentException("Entry #$index missing valid hw_code (0x0001..0xFFFF).")

        val rawName = obj.optString("name", "").trim()
        val name = rawName.ifEmpty { "MTK SoC (${hwCode.toHex16()})" }.take(64)
        val rawFamily = obj.optString("family", "").trim()
        val family = rawFamily.ifEmpty { "Custom JSON profile" }.take(96)

        return ChipProfile(
            hwCode = hwCode,
            name = name,
            family = family,
            watchdog = parseOptionalAddr(obj, "watchdog", "wdt"),
            uart = parseOptionalAddr(obj, "uart"),
            bromPayloadAddr = parseOptionalAddr(obj, "brom_payload_addr", "bromPayloadAddr"),
            daPayloadAddr = parseOptionalAddr(obj, "da_payload_addr", "daPayloadAddr"),
            plPayloadAddr = parseOptionalAddr(obj, "pl_payload_addr", "plPayloadAddr"),
            var1 = parseOptionalByte(obj, "var1"),
            isVerifiedBuiltIn = false,
            isCustomImported = true
        )
    }

    private fun parseHwCode(raw: String): Int? {
        val parsed = parseFlexibleLong(raw.trim()) ?: return null
        return if (parsed in 1L..0xFFFFL) parsed.toInt() else null
    }

    private fun parseOptionalAddr(obj: JSONObject, vararg keys: String): Long? {
        val raw = readOptionalStringOrLong(obj, *keys) ?: return null
        val parsed = parseFlexibleLong(raw) ?: return null
        return if (parsed in 0L..0xFFFFFFFFL) parsed else null
    }

    private fun parseOptionalByte(obj: JSONObject, vararg keys: String): Int? {
        val raw = readOptionalStringOrLong(obj, *keys) ?: return null
        val parsed = parseFlexibleLong(raw) ?: return null
        return if (parsed in 0L..0xFFFFL) parsed.toInt() else null
    }

    private fun readOptionalStringOrLong(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key) ?: continue
            val text = value.toString().trim()
            if (text.isNotEmpty()) return text
        }
        return null
    }

    private fun rebuildMergedList() {
        val merged = LinkedHashMap<Int, ChipProfile>()
        builtInProfiles.forEach { merged[it.hwCode] = it }
        _customProfiles.value.forEach { merged[it.hwCode] = it }
        _allProfiles.value = merged.values.sortedBy { it.hwCode }
    }

    private fun persistCustomList(list: List<ChipProfile>) {
        val arr = JSONArray()
        for (p in list) {
            val obj = JSONObject().apply {
                put("hw_code", p.hwCode.toHex16())
                put("name", p.name)
                put("family", p.family)
                p.watchdog?.let { put("watchdog", it.toHex32()) }
                p.uart?.let { put("uart", it.toHex32()) }
                p.bromPayloadAddr?.let { put("brom_payload_addr", it.toHex32()) }
                p.daPayloadAddr?.let { put("da_payload_addr", it.toHex32()) }
                p.plPayloadAddr?.let { put("pl_payload_addr", it.toHex32()) }
                p.var1?.let { put("var1", "0x%02X".format(Locale.US, it and 0xFF)) }
            }
            arr.put(obj)
        }
        prefs?.edit()?.putString(KEY_CUSTOM_JSON, JSONObject().put("profiles", arr).toString())?.apply()
    }
}
