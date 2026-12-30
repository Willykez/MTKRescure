package com.example.core.mtk

import android.content.SharedPreferences
import com.example.core.model.formatHexDump
import com.example.core.model.toHex32
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AuthFileInspection(
    val fileName: String,
    val sizeBytes: Int,
    val sha256Hex: String,
    val hexPreview: String,
    val formatHint: String
)

data class AuthHistoryEntry(
    val timestampText: String,
    val stage: String,
    val fileName: String,
    val sha256Prefix: String,
    val statusHex: String,
    val success: Boolean,
    val note: String = ""
)

data class AuthReadinessReport(
    val sbcRequired: Boolean,
    val slaRequired: Boolean,
    val daaRequired: Boolean,
    val hasAuthFile: Boolean,
    val hasCertFile: Boolean,
    val hasSlaSigner: Boolean,
    val recommendations: List<String>
) {
    val summaryLabel: String
        get() = when {
            !sbcRequired && !slaRequired && !daaRequired -> "Unsecured / Standard DA"
            daaRequired && !hasAuthFile && !hasCertFile -> "DAA Active (Auth/Signed DA Needed)"
            slaRequired -> "SLA Active (Live Signer Needed)"
            else -> "SBC/Auth Check Ready"
        }
}

/**
 * Authorized MediaTek AUTH/CERT inspector, pre-flight readiness checker, and
 * diagnostics history store. NEVER persists raw signed SLA tokens or private keys.
 */
class AuthManager(
    private val prefs: SharedPreferences
) {
    companion object {
        private const val PREF_HISTORY = "mtk_auth_history_v1"
        private const val MAX_HISTORY = 25
    }

    fun inspectCredential(fileName: String, bytes: ByteArray): Result<AuthFileInspection> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("$fileName is empty."))
        }
        val sha = sha256Hex(bytes)
        val preview = formatHexDump(bytes.copyOfRange(0, minOf(bytes.size, 128)), 0L)
        val ascii = bytes.copyOfRange(0, minOf(bytes.size, 32))
            .takeWhile { it.toInt() in 0x20..0x7E }
            .toByteArray()
            .toString(Charsets.US_ASCII)
        val hint = when {
            ascii.startsWith("MTK_CERT", ignoreCase = true) -> "MediaTek CERT container"
            ascii.startsWith("MMM", ignoreCase = true) -> "MediaTek SV5/Header-tagged credential"
            fileName.endsWith(".auth", ignoreCase = true) -> "External .auth bundle (${bytes.size}B)"
            fileName.endsWith(".cert", ignoreCase = true) || fileName.endsWith(".bin", ignoreCase = true) ->
                "External certificate binary (${bytes.size}B)"
            else -> "Binary credential (${bytes.size}B)"
        }
        return Result.success(
            AuthFileInspection(
                fileName = fileName,
                sizeBytes = bytes.size,
                sha256Hex = sha,
                hexPreview = preview,
                formatHint = hint
            )
        )
    }

    fun evaluateReadiness(
        targetConfig: Int?,
        hasAuthFile: Boolean,
        hasCertFile: Boolean,
        hasSlaSigner: Boolean
    ): AuthReadinessReport {
        val cfg = targetConfig ?: 0
        val sbc = (cfg and 0x01) != 0
        val sla = (cfg and 0x02) != 0
        val daa = (cfg and 0x04) != 0
        val recs = mutableListOf<String>()
        if (targetConfig == null) {
            recs.add("Connect in BROM/Preloader and run Handshake to read TARGET_CONFIG.")
        } else {
            if (sbc) recs.add("SBC (0x01) enabled — target verifies bootloader/DA signatures.")
            if (daa) {
                recs.add(
                    if (hasAuthFile || hasCertFile) "DAA (0x04) active — authorized credential loaded for pre-flight."
                    else "DAA (0x04) active — supply an OEM-signed DA, .auth, or .cert file."
                )
            }
            if (sla) {
                recs.add(
                    if (hasSlaSigner) "SLA (0x02) active — manual/pluggable SLA challenge prompt armed."
                    else "SLA (0x02) active — live challenge-response signing will be requested."
                )
            }
            if (!sbc && !sla && !daa) {
                recs.add("No SBC/SLA/DAA flags reported in TARGET_CONFIG.")
            }
        }
        return AuthReadinessReport(sbc, sla, daa, hasAuthFile, hasCertFile, hasSlaSigner, recs)
    }

    fun loadHistory(): List<AuthHistoryEntry> {
        val raw = prefs.getString(PREF_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AuthHistoryEntry(
                            timestampText = o.optString("ts", ""),
                            stage = o.optString("stage", ""),
                            fileName = o.optString("file", ""),
                            sha256Prefix = o.optString("sha", ""),
                            statusHex = o.optString("status", ""),
                            success = o.optBoolean("ok", false),
                            note = o.optString("note", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordAttempt(
        stage: String,
        fileName: String,
        sha256Hex: String,
        statusCode: Long?,
        success: Boolean,
        note: String = ""
    ): List<AuthHistoryEntry> {
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        val entry = AuthHistoryEntry(
            timestampText = fmt.format(Date()),
            stage = stage,
            fileName = fileName,
            sha256Prefix = sha256Hex.take(16),
            statusHex = statusCode?.toHex32() ?: if (success) "0x0000" else "ERR",
            success = success,
            note = note
        )
        val updated = (listOf(entry) + loadHistory()).take(MAX_HISTORY)
        val arr = JSONArray()
        updated.forEach { e ->
            arr.put(
                JSONObject()
                    .put("ts", e.timestampText)
                    .put("stage", e.stage)
                    .put("file", e.fileName)
                    .put("sha", e.sha256Prefix)
                    .put("status", e.statusHex)
                    .put("ok", e.success)
                    .put("note", e.note)
            )
        }
        prefs.edit().putString(PREF_HISTORY, arr.toString()).apply()
        return updated
    }

    fun clearHistory() {
        prefs.edit().remove(PREF_HISTORY).apply()
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
