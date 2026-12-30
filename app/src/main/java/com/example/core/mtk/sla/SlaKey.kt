package com.example.core.mtk.sla

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure-JDK immutable RSA key record for MediaTek SLA cryptographic helpers.
 * Zero Android dependencies and strictly redacted `toString()` — never prints `d` or full `n`.
 */
data class SlaKey(
    val vendor: String,
    val daCodes: List<Int>,
    val name: String,
    val n: BigInteger,
    val e: BigInteger,
    val d: BigInteger? = null
) {
    val modulusBitLength: Int
        get() = n.bitLength()

    val modulusByteLength: Int
        get() = (modulusBitLength + 7) / 8

    val fingerprintSha256: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256").digest(n.toByteArray())
        digest.take(8).joinToString("") { "%02X".format(it) }
    }

    val hasPrivateExponent: Boolean
        get() = d != null && d > BigInteger.ZERO

    val daCodesSummary: String
        get() = if (daCodes.isEmpty()) "any" else daCodes.joinToString(", ") {
            String.format(Locale.US, "0x%04X", it and 0xFFFF)
        }

    override fun toString(): String =
        "SlaKey(vendor='$vendor', name='$name', bits=$modulusBitLength, daCodes=[$daCodesSummary], hasD=$hasPrivateExponent, fp=$fingerprintSha256)"
}
