package com.example.core.mtk.sla

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-JDK MediaTek SLA cryptographic helpers matching the exact math of `sla.py`:
 * - [customizedSign]: raw PKCS#1 v1.5 type-1 padding + `modPow(e, n)` (NO ASN.1 DigestInfo prefix).
 * - [generateBromSlaChallenge]: byte-pair swap -> [customizedSign] -> byte-pair swap (immutable).
 * - [generateDaSlaSignature]: pure-Kotlin RFC 8017 RSAES-OAEP-ENCRYPT with SHA-256 and MGF1-SHA256
 *   (explicitly avoids JCA's default SHA-1 MGF1 mismatch pitfall).
 *
 * Zero Android dependencies, zero third-party libraries, and zero bundled vendor keys.
 */
object MtkSlaCrypto {
    private const val SHA256_HASH_LEN = 32
    private val defaultRandom = SecureRandom()

    /**
     * Converts a non-negative [BigInteger] to an exact fixed-length big-endian unsigned byte array.
     * Strips any leading sign byte and left-pads with `0x00` bytes.
     */
    fun bigIntToFixedBytes(value: BigInteger, length: Int): ByteArray {
        require(length >= 0) { "Target byte length must be non-negative (got $length)." }
        require(value.signum() >= 0) { "Value must be non-negative." }
        val raw = value.toByteArray()
        val unsigned = if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
        if (unsigned.size > length) {
            throw IllegalArgumentException("Integer needs ${unsigned.size} bytes, exceeding fixed length $length.")
        }
        val out = ByteArray(length)
        System.arraycopy(unsigned, 0, out, length - unsigned.size, unsigned.size)
        return out
    }

    /**
     * Returns a new array with adjacent byte pairs swapped: `[a, b, c, d]` -> `[b, a, d, c]`.
     * Never mutates the input array; rejects odd-length arrays.
     */
    fun swapBytePairs(input: ByteArray): ByteArray {
        require(input.size % 2 == 0) { "Byte-pair swap requires even length (got ${input.size})." }
        val out = ByteArray(input.size)
        var i = 0
        while (i < input.size) {
            out[i] = input[i + 1]
            out[i + 1] = input[i]
            i += 2
        }
        return out
    }

    /**
     * Raw PKCS#1 v1.5 type-1 block padding (`0x00 0x01 FF...FF 0x00 msg`) followed by
     * modular exponentiation `em^exponent mod modulus` — NO ASN.1 DigestInfo prefix.
     */
    fun customizedSign(modulus: BigInteger, exponent: BigInteger, msg: ByteArray): ByteArray {
        require(modulus.signum() > 0 && modulus.bitLength() >= 64) { "RSA modulus must be positive and >= 64 bits." }
        require(exponent.signum() > 0) { "RSA exponent must be positive." }
        val k = (modulus.bitLength() + 7) / 8
        val psLen = k - msg.size - 3
        require(psLen >= 0) { "Message (${msg.size}B) too large for modulus size ($k bytes)." }

        val em = ByteArray(k)
        em[0] = 0x00
        em[1] = 0x01
        for (i in 2 until 2 + psLen) em[i] = 0xFF.toByte()
        em[2 + psLen] = 0x00
        System.arraycopy(msg, 0, em, 3 + psLen, msg.size)

        val emInt = BigInteger(1, em)
        val resultInt = emInt.modPow(exponent, modulus)
        return bigIntToFixedBytes(resultInt, k)
    }

    /**
     * Computes the BROM SLA challenge response without mutating [data]:
     *   1. Swap adjacent byte pairs
     *   2. Apply [customizedSign] with `(modulus, exponent)`
     *   3. Swap adjacent byte pairs on the output
     *
     * Note on Python `sla.py` parameter naming quirk: the upstream signature
     * `generate_brom_sla_challenge(data, d, e)` actually passes `d` into `customized_sign(n, e, msg)`,
     * so `d` in the Python function is the RSA **modulus `n`** and `e` is the **exponent**.
     * This Kotlin API uses explicit `(modulus, exponent)` parameter names to prevent confusion.
     */
    fun generateBromSlaChallenge(
        data: ByteArray,
        modulus: BigInteger,
        exponent: BigInteger
    ): ByteArray {
        val swappedIn = swapBytePairs(data)
        val signed = customizedSign(modulus = modulus, exponent = exponent, msg = swappedIn)
        return swapBytePairs(signed)
    }

    /** Convenience overload using [SlaKey] (`exponent` defaults to `key.d` when present, else `key.e`). */
    fun generateBromSlaChallenge(data: ByteArray, key: SlaKey, usePrivateExponent: Boolean = key.hasPrivateExponent): ByteArray {
        val exp = if (usePrivateExponent) {
            requireNotNull(key.d) { "SlaKey '${key.name}' has no private exponent d." }
        } else {
            key.e
        }
        return generateBromSlaChallenge(data = data, modulus = key.n, exponent = exp)
    }

    /**
     * Pure-Kotlin MGF1 using SHA-256 (RFC 8017 Section B.2.1).
     */
    fun mgf1Sha256(seed: ByteArray, maskLen: Int): ByteArray {
        require(maskLen >= 0) { "maskLen must be non-negative." }
        val md = MessageDigest.getInstance("SHA-256")
        val out = ByteArray(maskLen)
        val counterBytes = ByteArray(4)
        var offset = 0
        var counter = 0
        while (offset < maskLen) {
            counterBytes[0] = ((counter ushr 24) and 0xFF).toByte()
            counterBytes[1] = ((counter ushr 16) and 0xFF).toByte()
            counterBytes[2] = ((counter ushr 8) and 0xFF).toByte()
            counterBytes[3] = (counter and 0xFF).toByte()
            md.reset()
            md.update(seed)
            md.update(counterBytes)
            val block = md.digest()
            val copyLen = minOf(block.size, maskLen - offset)
            System.arraycopy(block, 0, out, offset, copyLen)
            offset += copyLen
            counter++
        }
        return out
    }

    /**
     * Pure-Kotlin RFC 8017 Section 7.1.1 RSAES-OAEP-ENCRYPT with SHA-256 and MGF1-SHA256.
     * Avoids Android/JCA provider discrepancies where `OAEPWithSHA-256AndMGF1Padding` may fall back
     * to MGF1-SHA1 on some runtimes.
     *
     * @param seedOverride Optional 32-byte seed strictly for deterministic unit tests.
     */
    fun generateDaSlaSignature(
        data: ByteArray,
        modulus: BigInteger,
        exponent: BigInteger,
        label: ByteArray = ByteArray(0),
        seedOverride: ByteArray? = null,
        random: SecureRandom = defaultRandom
    ): ByteArray {
        require(modulus.signum() > 0 && modulus.bitLength() >= 64) { "RSA modulus must be positive." }
        require(exponent.signum() > 0) { "RSA exponent must be positive." }
        val k = (modulus.bitLength() + 7) / 8
        val hLen = SHA256_HASH_LEN
        val maxMsgLen = k - 2 * hLen - 2
        require(maxMsgLen >= 0) { "Modulus too small ($k bytes) for OAEP-SHA256." }
        require(data.size <= maxMsgLen) {
            "Message (${data.size}B) exceeds OAEP-SHA256 max length ($maxMsgLen bytes for $k-byte modulus)."
        }

        val lHash = MessageDigest.getInstance("SHA-256").digest(label)
        val dbLen = k - hLen - 1
        val db = ByteArray(dbLen)
        System.arraycopy(lHash, 0, db, 0, hLen)
        // Zero padding occupies [hLen, dbLen - data.size - 1)
        val sepIdx = dbLen - data.size - 1
        db[sepIdx] = 0x01
        System.arraycopy(data, 0, db, sepIdx + 1, data.size)

        val seed = if (seedOverride != null) {
            require(seedOverride.size == hLen) { "OAEP seedOverride must be exactly $hLen bytes." }
            seedOverride.copyOf()
        } else {
            ByteArray(hLen).also(random::nextBytes)
        }

        val dbMask = mgf1Sha256(seed, dbLen)
        val maskedDb = xorBytes(db, dbMask)
        val seedMask = mgf1Sha256(maskedDb, hLen)
        val maskedSeed = xorBytes(seed, seedMask)

        val em = ByteArray(k)
        em[0] = 0x00
        System.arraycopy(maskedSeed, 0, em, 1, hLen)
        System.arraycopy(maskedDb, 0, em, 1 + hLen, dbLen)

        val cInt = BigInteger(1, em).modPow(exponent, modulus)
        return bigIntToFixedBytes(cInt, k)
    }

    /** Convenience overload encrypting with [SlaKey]'s public `(n, e)`. */
    fun generateDaSlaSignature(
        data: ByteArray,
        key: SlaKey,
        label: ByteArray = ByteArray(0),
        seedOverride: ByteArray? = null
    ): ByteArray = generateDaSlaSignature(
        data = data,
        modulus = key.n,
        exponent = key.e,
        label = label,
        seedOverride = seedOverride
    )

    private fun xorBytes(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size == b.size) { "XOR length mismatch (${a.size} vs ${b.size})." }
        return ByteArray(a.size) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }
    }
}
