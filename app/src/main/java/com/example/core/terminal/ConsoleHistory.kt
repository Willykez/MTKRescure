package com.example.core.terminal

import android.content.Context
import org.json.JSONArray

/**
 * Persists the latest [MAX_ENTRIES] unique Terminal commands in SharedPreferences
 * using built-in [JSONArray] (zero external library dependencies).
 */
class ConsoleHistory(context: Context) {
    companion object {
        private const val PREFS_NAME = "mtkrescue_console_history"
        private const val KEY_COMMANDS = "commands_json"
        const val MAX_ENTRIES = 50
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<String> {
        val raw = prefs.getString(KEY_COMMANDS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }.takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    /**
     * Appends [command] as the newest entry, de-duplicating any prior identical occurrence
     * while preserving chronological order (oldest -> newest).
     */
    fun record(command: String, current: List<String> = load()): List<String> {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return current
        val updated = (current.filterNot { it == trimmed } + trimmed).takeLast(MAX_ENTRIES)
        save(updated)
        return updated
    }

    fun clear() {
        prefs.edit().remove(KEY_COMMANDS).apply()
    }

    private fun save(commands: List<String>) {
        val arr = JSONArray()
        commands.takeLast(MAX_ENTRIES).forEach { arr.put(it) }
        prefs.edit().putString(KEY_COMMANDS, arr.toString()).apply()
    }
}
