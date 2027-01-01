package com.example.core.terminal

import android.content.Context
import com.example.core.model.DeviceMode
import java.util.Locale
import java.util.UUID

enum class SnippetMode(val label: String) {
    FASTBOOT("Fastboot"),
    ADB("ADB"),
    MTK("MTK"),
    ANY("Any");

    fun matches(deviceMode: DeviceMode): Boolean = when (this) {
        ANY -> true
        FASTBOOT -> deviceMode.isFastbootFamily
        ADB -> deviceMode.isAdbFamily
        MTK -> deviceMode.isMtkMode
    }
}

data class QuickSnippet(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val command: String,
    val mode: SnippetMode = SnippetMode.ANY
)

/**
 * Pure-Kotlin codec, mode filter, and destructive-command guard for Console Quick Snippets.
 */
object QuickSnippets {

    private val DESTRUCTIVE_PATTERNS: List<Regex> = listOf(
        Regex("""\berase\b""", RegexOption.IGNORE_CASE),
        Regex("""\bformat\b""", RegexOption.IGNORE_CASE),
        Regex("""\boem\s+unlock\b""", RegexOption.IGNORE_CASE),
        Regex("""\bflashing\s+unlock\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdd\b""", RegexOption.IGNORE_CASE),
        Regex("""\brm\s+-rf\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwipe\b""", RegexOption.IGNORE_CASE)
    )

    fun defaultStarters(): List<QuickSnippet> = listOf(
        QuickSnippet(id = "starter_fb_getvar_all", label = "getvar all", command = "getvar all", mode = SnippetMode.FASTBOOT),
        QuickSnippet(id = "starter_fb_slot", label = "current-slot", command = "getvar current-slot", mode = SnippetMode.FASTBOOT),
        QuickSnippet(id = "starter_fb_unlocked", label = "unlocked", command = "getvar unlocked", mode = SnippetMode.FASTBOOT),
        QuickSnippet(id = "starter_adb_model", label = "model", command = "adb shell getprop ro.product.model", mode = SnippetMode.ADB),
        QuickSnippet(id = "starter_adb_slot", label = "slot_suffix", command = "adb shell getprop ro.boot.slot_suffix", mode = SnippetMode.ADB),
        QuickSnippet(id = "starter_mtk_da_info", label = "da info", command = "da info", mode = SnippetMode.MTK),
        QuickSnippet(id = "starter_mtk_auth", label = "auth status", command = "auth status", mode = SnippetMode.MTK),
        QuickSnippet(id = "starter_any_devices", label = "devices", command = "devices", mode = SnippetMode.ANY)
    )

    /**
     * Returns `(matchingFirst, dimmedOthers)` so active-mode and `ANY` snippets stay at the front.
     */
    fun partitionForMode(
        snippets: List<QuickSnippet>,
        deviceMode: DeviceMode
    ): Pair<List<QuickSnippet>, List<QuickSnippet>> {
        val matching = ArrayList<QuickSnippet>(snippets.size)
        val others = ArrayList<QuickSnippet>()
        for (snippet in snippets) {
            if (snippet.mode.matches(deviceMode)) {
                matching.add(snippet)
            } else {
                others.add(snippet)
            }
        }
        // Keep exact mode chips ahead of ANY chips inside matching
        val sortedMatching = matching.sortedBy { if (it.mode == SnippetMode.ANY) 1 else 0 }
        return sortedMatching to others
    }

    /**
     * Detects potentially destructive commands requiring user confirmation before execution.
     */
    fun isDestructiveCommand(command: String): Boolean {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return false
        return DESTRUCTIVE_PATTERNS.any { it.containsMatchIn(trimmed) }
    }

    fun encodeJson(snippets: List<QuickSnippet>): String = buildString {
        append('[')
        snippets.forEachIndexed { idx, s ->
            if (idx > 0) append(',')
            append('{')
            append("\"id\":\"").append(escapeJson(s.id)).append("\",")
            append("\"label\":\"").append(escapeJson(s.label)).append("\",")
            append("\"command\":\"").append(escapeJson(s.command)).append("\",")
            append("\"mode\":\"").append(escapeJson(s.mode.name)).append("\"")
            append('}')
        }
        append(']')
    }

    fun decodeJson(raw: String?): List<QuickSnippet> {
        if (raw.isNullOrBlank()) return defaultStarters()
        val trimmed = raw.trim()
        if (!trimmed.startsWith('[') || !trimmed.endsWith(']')) return defaultStarters()
        return runCatching {
            val objects = splitTopLevelJsonObjects(trimmed.substring(1, trimmed.length - 1))
            val parsed = objects.mapNotNull { objStr ->
                val fields = parseSimpleJsonObject(objStr) ?: return@mapNotNull null
                val label = fields["label"]?.trim().orEmpty()
                val command = fields["command"]?.trim().orEmpty()
                if (label.isEmpty() || command.isEmpty()) return@mapNotNull null
                val id = fields["id"]?.trim().takeUnless { it.isNullOrEmpty() } ?: UUID.randomUUID().toString()
                val modeRaw = fields["mode"]?.trim()?.uppercase(Locale.US).orEmpty()
                val mode = runCatching { SnippetMode.valueOf(modeRaw) }.getOrDefault(SnippetMode.ANY)
                QuickSnippet(id = id, label = label, command = command, mode = mode)
            }
            if (parsed.isEmpty()) defaultStarters() else parsed
        }.getOrElse { defaultStarters() }
    }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun unescapeJson(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(next)
                }
                i += 2
            } else {
                append(ch)
                i += 1
            }
        }
    }

    private fun splitTopLevelJsonObjects(body: String): List<String> {
        val result = mutableListOf<String>()
        var inString = false
        var escaped = false
        var depth = 0
        var start = -1
        for (i in body.indices) {
            val ch = body[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (inString) continue
            when (ch) {
                '{' -> {
                    if (depth == 0) start = i
                    depth += 1
                }
                '}' -> {
                    depth -= 1
                    if (depth == 0 && start >= 0) {
                        result.add(body.substring(start, i + 1))
                        start = -1
                    }
                }
            }
        }
        return result
    }

    private fun parseSimpleJsonObject(obj: String): Map<String, String>? {
        val t = obj.trim()
        if (!t.startsWith('{') || !t.endsWith('}')) return null
        val content = t.substring(1, t.length - 1)
        val map = LinkedHashMap<String, String>()
        var i = 0
        fun readQuoted(): String? {
            while (i < content.length && content[i].isWhitespace()) i++
            if (i >= content.length || content[i] != '"') return null
            i++
            val sb = StringBuilder()
            var esc = false
            while (i < content.length) {
                val ch = content[i]
                if (esc) {
                    sb.append('\\').append(ch)
                    esc = false
                } else if (ch == '\\') {
                    esc = true
                } else if (ch == '"') {
                    i++
                    return unescapeJson(sb.toString())
                } else {
                    sb.append(ch)
                }
                i++
            }
            return null
        }
        while (i < content.length) {
            while (i < content.length && (content[i].isWhitespace() || content[i] == ',')) i++
            if (i >= content.length) break
            val key = readQuoted() ?: return null
            while (i < content.length && content[i].isWhitespace()) i++
            if (i >= content.length || content[i] != ':') return null
            i++
            val value = readQuoted() ?: return null
            map[key] = value
        }
        return map
    }
}

/**
 * SharedPreferences-backed JSON store for Console Quick Snippets.
 */
class QuickSnippetsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<QuickSnippet> = QuickSnippets.decodeJson(prefs.getString(KEY_SNIPPETS_JSON, null))

    fun save(snippets: List<QuickSnippet>) {
        prefs.edit().putString(KEY_SNIPPETS_JSON, QuickSnippets.encodeJson(snippets)).apply()
    }

    companion object {
        private const val PREFS_NAME = "mtkrescue_quick_snippets"
        private const val KEY_SNIPPETS_JSON = "snippets_json"
    }
}
