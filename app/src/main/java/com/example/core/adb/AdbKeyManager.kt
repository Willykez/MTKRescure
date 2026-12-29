package com.example.core.adb

import android.content.Context
import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

/**
 * Manages the app-private RSA-2048 keypair used for USB ADB authentication.
 * Keys are stored strictly inside [Context.getFilesDir]/adb_keys/ with owner-only
 * POSIX permissions and never exported or sent over any network.
 */
class AdbKeyManager(context: Context) {

    private val keyDir: File = File(context.filesDir, "adb_keys")
    private val privateKeyFile: File = File(keyDir, "adb_private.pk8")
    private val publicKeyFile: File = File(keyDir, "adb_public.x509")

    @Volatile
    private var cachedKeyPair: KeyPair? = null

    @Volatile
    private var cachedAdbPubKeyBytes: ByteArray? = null

    companion object {
        private const val KEY_SIZE_BITS = 2048
        private const val RSANUMWORDS = 64 // 2048 bits / 32 bits
        private const val ADB_PUBLIC_KEY_STRUCT_BYTES = 524 // 4 + 4 + 256 + 256 + 4
        private const val KEY_LABEL_SUFFIX = " mtkrescue@android\u0000"

        // DER DigestInfo prefix for SHA-1 (RFC 3447 / adbd verification)
        private val SHA1_DIGESTINFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2B, 0x0E,
            0x03, 0x02, 0x1A, 0x05, 0x00, 0x04, 0x14
        )
    }

    @Synchronized
    fun loadOrCreateKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        keyDir.mkdirs()
        applyOwnerOnlyPermissions(keyDir, isDir = true)

        val loaded = runCatching {
            if (privateKeyFile.exists() && publicKeyFile.exists()) {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privateKeyFile.readBytes())) as RSAPrivateKey
                val pub = kf.generatePublic(X509EncodedKeySpec(publicKeyFile.readBytes())) as RSAPublicKey
                KeyPair(pub, priv)
            } else {
                null
            }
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
        runCatching { if (privateKeyFile.exists()) privateKeyFile.delete() }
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
        privateKeyFile.writeBytes(pair.private.encoded)
        publicKeyFile.writeBytes(pair.public.encoded)
        applyOwnerOnlyPermissions(privateKeyFile, isDir = false)
        applyOwnerOnlyPermissions(publicKeyFile, isDir = false)
        return pair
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
     * Signs the 20-byte ADB AUTH_TOKEN challenge using RSA/ECB/PKCS1Padding in ENCRYPT_MODE
     * over `SHA1_DIGESTINFO_PREFIX + token` to match `adbd` verification exactly.
     */
    fun signAuthToken(token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB AUTH_TOKEN must be 20 bytes (got ${token.size})." }
        val pair = loadOrCreateKeyPair()
        val payload = ByteArray(SHA1_DIGESTINFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGESTINFO_PREFIX, 0, payload, 0, SHA1_DIGESTINFO_PREFIX.size)
        System.arraycopy(token, 0, payload, SHA1_DIGESTINFO_PREFIX.size, token.size)

        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pair.private)
        return cipher.doFinal(payload)
    }

    /**
     * Encodes the RSA-2048 public key as the 524-byte little-endian Android RSAPublicKey struct,
     * Base64 NO_WRAP encoded and terminated with `" mtkrescue@android\u0000"`.
     */
    @Synchronized
    fun getAdbPublicKeyPayload(): ByteArray {
        cachedAdbPubKeyBytes?.let { return it }
        val pub = loadOrCreateKeyPair().public as RSAPublicKey
        val structBytes = encodeAdbRsaPublicKeyStruct(pub)
        val b64 = Base64.encodeToString(structBytes, Base64.NO_WRAP)
        val payload = (b64 + KEY_LABEL_SUFFIX).toByteArray(Charsets.US_ASCII)
        cachedAdbPubKeyBytes = payload
        return payload
    }

    /**
     * Returns a formatted SHA-256 fingerprint of the encoded ADB public key struct
     * for display in Settings (never exposes private key material).
     */
    fun getPublicKeyFingerprintSha256(): String {
        val pub = loadOrCreateKeyPair().public as RSAPublicKey
        val structBytes = encodeAdbRsaPublicKeyStruct(pub)
        val digest = MessageDigest.getInstance("SHA-256").digest(structBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun encodeAdbRsaPublicKeyStruct(pub: RSAPublicKey): ByteArray {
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
