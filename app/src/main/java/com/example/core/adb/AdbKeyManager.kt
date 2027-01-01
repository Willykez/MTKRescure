package com.example.core.adb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages the app-private RSA-2048 keypair used for USB ADB authentication.
 * Private key bytes are wrapped with an Android Keystore AES-256-GCM key when available,
 * with owner-only POSIX file permissions inside [Context.getFilesDir]/adb_keys/.
 * Never logs or exports private key material.
 */
class AdbKeyManager(context: Context) {

    private val keyDir: File = File(context.filesDir, "adb_keys")
    private val wrappedPrivateKeyFile: File = File(keyDir, "adb_private.pk8.gcm")
    private val legacyPrivateKeyFile: File = File(keyDir, "adb_private.pk8")
    private val publicKeyFile: File = File(keyDir, "adb_public.x509")

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    @Volatile
    private var cachedAdbPubKeyBytes: ByteArray? = null

    companion object {
        const val KEY_SIZE_BITS = 2048
        const val RSANUMWORDS = 64 // 2048 bits / 32 bits
        const val ADB_PUBLIC_KEY_STRUCT_BYTES = 524 // 4 + 4 + 256 + 256 + 4
        const val DEFAULT_KEY_LABEL = "mtkrescue@android"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "mtkrescue_adb_key_wrap_v1"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128

        // DER DigestInfo prefix for SHA-1 (RFC 3447 / adbd verification)
        val SHA1_DIGESTINFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2B, 0x0E,
            0x03, 0x02, 0x1A, 0x05, 0x00, 0x04, 0x14
        )

        private const val BASE64_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        /**
         * Builds the exact RFC 3447 EMSA-PKCS1-v1_5 type-1 padded block for raw RSA signing:
         * `0x00 || 0x01 || 0xFF...0xFF || 0x00 || SHA1_DIGESTINFO_PREFIX || token`.
         */
        fun buildPkcs1v15Sha1PaddedBlock(modulusBytes: Int, token: ByteArray): ByteArray {
            require(token.size == 20) { "ADB AUTH_TOKEN must be 20 bytes (got ${token.size})." }
            val digestInfoLen = SHA1_DIGESTINFO_PREFIX.size + token.size
            val padLen = modulusBytes - digestInfoLen - 3
            require(padLen >= 8) { "RSA modulus too small for PKCS#1 v1.5 SHA-1 block ($modulusBytes bytes)." }

            val block = ByteArray(modulusBytes)
            block[0] = 0x00
            block[1] = 0x01
            for (i in 2 until 2 + padLen) block[i] = 0xFF.toByte()
            block[2 + padLen] = 0x00
            System.arraycopy(SHA1_DIGESTINFO_PREFIX, 0, block, 3 + padLen, SHA1_DIGESTINFO_PREFIX.size)
            System.arraycopy(token, 0, block, 3 + padLen + SHA1_DIGESTINFO_PREFIX.size, token.size)
            return block
        }

        /**
         * Signs a 20-byte ADB AUTH_TOKEN using raw `RSA/ECB/NoPadding` over the explicit
         * PKCS#1 v1.5 SHA-1 DigestInfo block (matches `adbd` verification across JDK/Android).
         */
        fun signAuthTokenWithPrivateKey(privateKey: RSAPrivateKey, token: ByteArray): ByteArray {
            val modulusBytes = (privateKey.modulus.bitLength() + 7) / 8
            val padded = buildPkcs1v15Sha1PaddedBlock(modulusBytes, token)
            val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, privateKey)
            return cipher.doFinal(padded)
        }

        /**
         * Encodes an RSA-2048 public key as the 524-byte little-endian Android `RSAPublicKey` struct:
         * `len (uint32=64)`, `n0inv (uint32)`, `n (64 uint32 LE)`, `rr (64 uint32 LE)`, `exponent (uint32)`.
         */
        fun encodeAdbRsaPublicKeyStruct(pub: RSAPublicKey): ByteArray {
            val r32 = BigInteger.ONE.shiftLeft(32)
            val n = pub.modulus
            val rem = n.remainder(r32)
            val n0inv = r32.subtract(rem.modInverse(r32)).mod(r32).toInt()
            val rr = BigInteger.ONE.shiftLeft(KEY_SIZE_BITS * 2).mod(n)

            val buf = ByteBuffer.allocate(ADB_PUBLIC_KEY_STRUCT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(RSANUMWORDS) // len = 64
            buf.putInt(n0inv)       // n0inv = -(n^-1 mod 2^32) mod 2^32

            val nWords = toLittleEndianWords(n, RSANUMWORDS)
            for (w in nWords) buf.putInt(w)

            val rrWords = toLittleEndianWords(rr, RSANUMWORDS)
            for (w in rrWords) buf.putInt(w)

            buf.putInt(pub.publicExponent.toInt()) // 65537
            return buf.array()
        }

        /**
         * Returns the wire-format `AUTH_RSAPUBLICKEY` payload:
         * Base64(NO_WRAP) of the 524-byte struct + `" <label>\u0000"`.
         */
        fun formatAdbPublicKeyPayload(
            pub: RSAPublicKey,
            label: String = DEFAULT_KEY_LABEL
        ): ByteArray {
            val structBytes = encodeAdbRsaPublicKeyStruct(pub)
            val b64 = encodeBase64NoWrap(structBytes)
            return "$b64 $label\u0000".toByteArray(Charsets.US_ASCII)
        }

        /**
         * Returns a formatted SHA-256 fingerprint of the encoded ADB public key struct.
         */
        fun computePublicKeyFingerprintSha256(pub: RSAPublicKey): String {
            val structBytes = encodeAdbRsaPublicKeyStruct(pub)
            val digest = MessageDigest.getInstance("SHA-256").digest(structBytes)
            return digest.joinToString(":") { "%02X".format(it) }
        }

        /**
         * Dependency-free RFC 4648 Base64 NO_WRAP encoder (API 24+ and pure JVM test safe).
         */
        internal fun encodeBase64NoWrap(input: ByteArray): String {
            if (input.isEmpty()) return ""
            val out = StringBuilder(((input.size + 2) / 3) * 4)
            var i = 0
            while (i < input.size) {
                val b0 = input[i].toInt() and 0xFF
                val has1 = i + 1 < input.size
                val has2 = i + 2 < input.size
                val b1 = if (has1) input[i + 1].toInt() and 0xFF else 0
                val b2 = if (has2) input[i + 2].toInt() and 0xFF else 0

                out.append(BASE64_ALPHABET[(b0 ushr 2) and 0x3F])
                out.append(BASE64_ALPHABET[((b0 shl 4) or (b1 ushr 4)) and 0x3F])
                out.append(if (has1) BASE64_ALPHABET[((b1 shl 2) or (b2 ushr 6)) and 0x3F] else '=')
                out.append(if (has2) BASE64_ALPHABET[b2 and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }

        private fun toLittleEndianWords(value: BigInteger, wordCount: Int): IntArray {
            val mask32 = BigInteger.valueOf(0xFFFFFFFFL)
            val words = IntArray(wordCount)
            var tmp = value
            for (i in 0 until wordCount) {
                words[i] = tmp.and(mask32).toInt()
                tmp = tmp.shiftRight(32)
            }
            return words
        }
    }

    @Synchronized
    fun loadOrCreateKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        keyDir.mkdirs()
        applyOwnerOnlyPermissions(keyDir, isDir = true)

        val loaded = runCatching {
            if (!publicKeyFile.exists()) return@runCatching null
            val kf = KeyFactory.getInstance("RSA")
            val pub = kf.generatePublic(X509EncodedKeySpec(publicKeyFile.readBytes())) as RSAPublicKey

            val privBytes = when {
                wrappedPrivateKeyFile.exists() -> unwrapPrivateKeyBytes(wrappedPrivateKeyFile.readBytes())
                legacyPrivateKeyFile.exists() -> {
                    val raw = legacyPrivateKeyFile.readBytes()
                    // Transparently migrate legacy plaintext file into Keystore-wrapped storage
                    if (persistWrappedPrivateKey(raw)) {
                        runCatching { legacyPrivateKeyFile.delete() }
                    }
                    raw
                }
                else -> null
            } ?: return@runCatching null

            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes)) as RSAPrivateKey
            privBytes.fill(0)
            KeyPair(pub, priv)
        }.getOrNull()

        val pair = loaded ?: generateAndPersist()
        cachedKeyPair = pair
        cachedAdbPubKeyBytes = null
        return pair
    }

    @Synchronized
    fun resetKey(): KeyPair {
        cachedKeyPair = null
        cachedAdbPubKeyBytes = null
        runCatching { if (wrappedPrivateKeyFile.exists()) wrappedPrivateKeyFile.delete() }
        runCatching { if (legacyPrivateKeyFile.exists()) legacyPrivateKeyFile.delete() }
        runCatching { if (publicKeyFile.exists()) publicKeyFile.delete() }
        val pair = generateAndPersist()
        cachedKeyPair = pair
        return pair
    }

    private fun generateAndPersist(): KeyPair {
        keyDir.mkdirs()
        applyOwnerOnlyPermissions(keyDir, isDir = true)
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(KEY_SIZE_BITS)
        val pair = gen.generateKeyPair()

        val privBytes = pair.private.encoded
        if (!persistWrappedPrivateKey(privBytes)) {
            legacyPrivateKeyFile.writeBytes(privBytes)
            applyOwnerOnlyPermissions(legacyPrivateKeyFile, isDir = false)
        } else {
            runCatching { if (legacyPrivateKeyFile.exists()) legacyPrivateKeyFile.delete() }
        }
        privBytes.fill(0)

        publicKeyFile.writeBytes(pair.public.encoded)
        applyOwnerOnlyPermissions(publicKeyFile, isDir = false)
        return pair
    }

    private fun getOrCreateWrapKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return@runCatching it }

        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        kg.init(spec)
        kg.generateKey()
    }.getOrNull()

    private fun persistWrappedPrivateKey(rawPkcs8: ByteArray): Boolean {
        val wrapKey = getOrCreateWrapKey() ?: return false
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, wrapKey)
            val iv = cipher.iv
            val ct = cipher.doFinal(rawPkcs8)
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            wrappedPrivateKeyFile.writeBytes(out)
            applyOwnerOnlyPermissions(wrappedPrivateKeyFile, isDir = false)
            true
        }.getOrDefault(false)
    }

    private fun unwrapPrivateKeyBytes(blob: ByteArray): ByteArray? {
        if (blob.size <= GCM_IV_BYTES) return null
        val wrapKey = getOrCreateWrapKey() ?: return null
        return runCatching {
            val iv = blob.copyOfRange(0, GCM_IV_BYTES)
            val ct = blob.copyOfRange(GCM_IV_BYTES, blob.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    private fun applyOwnerOnlyPermissions(file: File, isDir: Boolean) {
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
            if (isDir) file.setExecutable(true, true)
        }
    }

    /**
     * Signs the 20-byte ADB AUTH_TOKEN challenge using raw PKCS#1 v1.5 SHA-1 DigestInfo signing.
     */
    fun signAuthToken(token: ByteArray): ByteArray {
        val priv = loadOrCreateKeyPair().private as RSAPrivateKey
        return signAuthTokenWithPrivateKey(priv, token)
    }

    /**
     * Encodes the RSA-2048 public key as the 524-byte little-endian Android RSAPublicKey struct,
     * Base64 NO_WRAP encoded and terminated with `" mtkrescue@android\u0000"`.
     */
    @Synchronized
    fun getAdbPublicKeyPayload(): ByteArray {
        cachedAdbPubKeyBytes?.let { return it }
        val pub = loadOrCreateKeyPair().public as RSAPublicKey
        val payload = formatAdbPublicKeyPayload(pub, DEFAULT_KEY_LABEL)
        cachedAdbPubKeyBytes = payload
        return payload
    }

    /**
     * Returns a formatted SHA-256 fingerprint of the encoded ADB public key struct
     * for display in Settings (never exposes private key material).
     */
    fun getPublicKeyFingerprintSha256(): String {
        val pub = loadOrCreateKeyPair().public as RSAPublicKey
        return computePublicKeyFingerprintSha256(pub)
    }
}
