package com.example.core.mtk

import android.util.Base64
import com.example.core.mtk.sla.SlaKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Locale

enum class SlaKeyType { RSA_MOD_EXP, DER_PRIVATE }

data class SlaKeyringEntry(
    val label: String,
    val vendorHint: String,
    val hwCodes: List<Int>,
    val keyType: SlaKeyType,
    val slaKey: SlaKey
) {
    val fingerprint: String get() = slaKey.fingerprintSha256
    val bitLength: Int get() = slaKey.modulusBitLength
}

/**
 * App-private offline SLA keyring backed strictly by `filesDir/sla_keys.json` (1 MiB cap).
 * ZERO keys are bundled in app source — users import their own authorized keys via JSON.
 * Never logs or exposes private exponents (`d`).
 */
class SlaKeyring(private val storageFile: File) {

    @Volatile
    private var entries: List<SlaKeyringEntry> = emptyList()

    init {
        reload()
    }

    fun getEntries(): List<SlaKeyringEntry> = entries

    fun count(): Int = entries.size

    fun findByCode(hwCode: Int): List<SlaKeyringEntry> {
        val masked = hwCode and 0xFFFF
        return entries.filter { e -> e.hwCodes.any { (it and 0xFFFF) == masked } }
    }

    fun findByVendor(vendor: String): List<SlaKeyringEntry> {
        val norm = vendor.trim().lowercase(Locale.US)
        if (norm.isEmpty()) return emptyList()
        return entries.filter { it.vendorHint.lowercase(Locale.US).contains(norm) }
    }

    fun reload() {
        if (!storageFile.exists()) {
            entries = emptyList()
            return
        }
        runCatching {
            if (storageFile.length() > MAX_JSON_BYTES) return
            entries = parseJson(storageFile.readText(Charsets.UTF_8)).getOrNull() ?: emptyList()
        }
    }

    fun importJson(jsonText: String): Result<Int> {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_JSON_BYTES) {
            return Result.failure(IllegalArgumentException("sla_keys.json exceeds 1 MiB safety limit."))
        }
        return parseJson(jsonText).mapCatching { parsed ->
            storageFile.parentFile?.mkdirs()
            storageFile.writeText(jsonText, Charsets.UTF_8)
            entries = parsed
            parsed.size
        }
    }

    fun clear() {
        if (storageFile.exists()) runCatching { storageFile.delete() }
        entries = emptyList()
    }

    companion object {
        const val FILE_NAME = "sla_keys.json"
        const val MAX_JSON_BYTES = 1024 * 1024
        private const val MAX_KEYS = 128

        fun templateJson(): String = JSONObject()
            .put("schema", "mtkrescue-sla-keyring-v1")
            .put("note", "Import ONLY authorized RSA keys here. App bundles ZERO vendor private keys.")
            .put(
                "keys",
                JSONArray().put(
                    JSONObject()
                        .put("label", "Authorized OEM Key")
                        .put("vendorHint", "Vendor")
                        .put("hwCodes", JSONArray())
                        .put("keyType", "RSA_MOD_EXP")
                        .put("modulusHex", "")
                        .put("exponentHex", "010001")
                        .put("dHex", "")
                )
            )
            .toString(2)

        fun parseJson(jsonText: String): Result<List<SlaKeyringEntry>> = runCatching {
            val trimmed = jsonText.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("keys") ?: error("JSON must contain a 'keys' array.")
            }
            require(arr.length() <= MAX_KEYS) { "Keyring exceeds max safe count ($MAX_KEYS)." }
            val out = mutableListOf<SlaKeyringEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val label = obj.optString("label", "Key #${i + 1}").trim().ifEmpty { "Key #${i + 1}" }
                val vendor = obj.optString("vendorHint", obj.optString("vendor", "Custom")).trim()
                val hwCodes = parseHwCodes(obj.optJSONArray("hwCodes"))
                val typeStr = obj.optString("keyType", "RSA_MOD_EXP").trim().uppercase(Locale.US)
                val keyType = when (typeStr) {
                    "DER_PRIVATE" -> SlaKeyType.DER_PRIVATE
                    else -> SlaKeyType.RSA_MOD_EXP
                }

                val slaKey = when (keyType) {
                    SlaKeyType.RSA_MOD_EXP -> {
                        val nHex = obj.optString("modulusHex", obj.optString("nHex", "")).trim()
                        val eHex = obj.optString("exponentHex", obj.optString("eHex", "010001")).trim()
                        val dHex = obj.optString("dHex", "").trim()
                        val n = parseHexBigInt(nHex) ?: throw IllegalArgumentException("Entry '$label' missing valid modulusHex.")
                        val e = parseHexBigInt(eHex) ?: BigInteger.valueOf(65537L)
                        val d = if (dHex.isNotEmpty()) parseHexBigInt(dHex) else null
                        SlaKey(vendor = vendor, daCodes = hwCodes, name = label, n = n, e = e, d = d)
                    }
                    SlaKeyType.DER_PRIVATE -> {
                        val b64 = obj.optString("pkcs8Base64", "").trim()
                        require(b64.isNotEmpty()) { "Entry '$label' missing pkcs8Base64." }
                        val der = Base64.decode(b64, Base64.DEFAULT)
                        val priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
                        val rsaCrt = priv as? RSAPrivateCrtKey
                        val rsaPriv = priv as? java.security.interfaces.RSAPrivateKey
                            ?: throw IllegalArgumentException("Entry '$label' is not an RSA PKCS#8 private key.")
                        val fallbackE = parseHexBigInt(obj.optString("exponentHex", "010001")) ?: BigInteger.valueOf(65537L)
                        SlaKey(
                            vendor = vendor,
                            daCodes = hwCodes,
                            name = label,
                            n = rsaPriv.modulus,
                            e = rsaCrt?.publicExponent ?: fallbackE,
                            d = rsaPriv.privateExponent
                        )
                    }
                }
                out.add(SlaKeyringEntry(label, vendor, hwCodes, keyType, slaKey))
            }
            out
        }

        private fun parseHwCodes(arr: JSONArray?): List<Int> {
            if (arr == null) return emptyList()
            val out = mutableListOf<Int>()
            for (i in 0 until arr.length()) {
                val raw = arr.opt(i) ?: continue
                val code = when (raw) {
                    is Number -> raw.toInt() and 0xFFFF
                    is String -> {
                        val clean = raw.trim()
                        runCatching {
                            if (clean.startsWith("0x", true)) clean.substring(2).toInt(16) and 0xFFFF
                            else clean.toInt() and 0xFFFF
                        }.getOrNull()
                    }
                    else -> null
                }
                if (code != null) out.add(code)
            }
            return out
        }

        private fun parseHexBigInt(hex: String): BigInteger? {
            val clean = hex.trim().replace(" ", "").removePrefix("0x").removePrefix("0X")
            if (clean.isEmpty()) return null
            return runCatching { BigInteger(clean, 16) }.getOrNull()?.takeIf { it.signum() > 0 }
        }
    }
}
