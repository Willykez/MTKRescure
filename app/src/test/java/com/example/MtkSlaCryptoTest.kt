package com.example

import com.example.core.mtk.sla.MtkSlaCrypto
import com.example.core.mtk.sla.SlaKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

class MtkSlaCryptoTest {

    private fun generateEphemeralRsa(bits: Int = 2048): Pair<RSAPublicKey, RSAPrivateCrtKey> {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(bits)
        val kp = gen.generateKeyPair()
        return (kp.public as RSAPublicKey) to (kp.private as RSAPrivateCrtKey)
    }

    @Test
    fun `bigIntToFixedBytes handles zero, sign byte stripping, padding, and overflow`() {
        assertArrayEquals(byteArrayOf(0, 0, 0, 0), MtkSlaCrypto.bigIntToFixedBytes(BigInteger.ZERO, 4))
        assertArrayEquals(byteArrayOf(0, 0, 0, 0x7F), MtkSlaCrypto.bigIntToFixedBytes(BigInteger.valueOf(0x7F), 4))
        // 0x80 produces a 2-byte signed BigInteger [0x00, 0x80]
        assertArrayEquals(byteArrayOf(0, 0, 0, 0x80.toByte()), MtkSlaCrypto.bigIntToFixedBytes(BigInteger.valueOf(0x80), 4))
        assertThrows(IllegalArgumentException::class.java) {
            MtkSlaCrypto.bigIntToFixedBytes(BigInteger.valueOf(0x10000), 2)
        }
    }

    @Test
    fun `swapBytePairs is immutable and rejects odd length`() {
        val src = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val copy = src.copyOf()
        val swapped = MtkSlaCrypto.swapBytePairs(src)
        assertArrayEquals(byteArrayOf(0x22, 0x11, 0x44, 0x33), swapped)
        assertArrayEquals(copy, src) // must not mutate input
        assertThrows(IllegalArgumentException::class.java) {
            MtkSlaCrypto.swapBytePairs(byteArrayOf(0x01, 0x02, 0x03))
        }
    }

    @Test
    fun `generateBromSlaChallenge round trips raw PKCS1 v1_5 type1 without mutating input`() {
        val (pub, priv) = generateEphemeralRsa(1024)
        val challenge = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        val original = challenge.copyOf()

        val resp = MtkSlaCrypto.generateBromSlaChallenge(challenge, modulus = priv.modulus, exponent = priv.privateExponent)
        assertArrayEquals(original, challenge)
        assertEquals(128, resp.size)

        // Reverse: swap pairs -> raw modPow(e, n) -> verify 0x00 0x01 FF...FF 0x00 swapped(challenge)
        val unswappedOut = MtkSlaCrypto.swapBytePairs(resp)
        val em = MtkSlaCrypto.bigIntToFixedBytes(BigInteger(1, unswappedOut).modPow(pub.publicExponent, pub.modulus), 128)
        assertEquals(0x00.toByte(), em[0])
        assertEquals(0x01.toByte(), em[1])
        val sep = em.indexOf(0x00.toByte().let { z -> em.drop(2).indexOf(z).let { if (it >= 0) em[it + 2] else z } })
        val zeroIdx = (2 until em.size).first { em[it] == 0x00.toByte() }
        for (i in 2 until zeroIdx) assertEquals(0xFF.toByte(), em[i])
        val recoveredSwapped = em.copyOfRange(zeroIdx + 1, em.size)
        val recovered = MtkSlaCrypto.swapBytePairs(recoveredSwapped)
        assertArrayEquals(original, recovered)
        assertTrue(sep >= 0)
    }

    @Test
    fun `generateDaSlaSignature uses RFC 8017 OAEP SHA-256 with MGF1-SHA256 and rejects MGF1-SHA1`() {
        val (pub, priv) = generateEphemeralRsa(2048)
        val msg = "MTK_SLA_NONCE_TEST_2026".toByteArray(Charsets.UTF_8)
        val seed = ByteArray(32) { i -> (i * 7 + 3).toByte() }

        val ct = MtkSlaCrypto.generateDaSlaSignature(
            data = msg,
            modulus = pub.modulus,
            exponent = pub.publicExponent,
            seedOverride = seed
        )
        assertEquals(256, ct.size)

        // Decrypt with MGF1-SHA256 MUST succeed
        val cipherSha256 = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        val spec256 = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)
        cipherSha256.init(Cipher.DECRYPT_MODE, priv, spec256)
        assertArrayEquals(msg, cipherSha256.doFinal(ct))

        // Decrypt with MGF1-SHA1 MUST fail
        val cipherSha1 = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        val spec1 = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
        cipherSha1.init(Cipher.DECRYPT_MODE, priv, spec1)
        assertThrows(BadPaddingException::class.java) {
            cipherSha1.doFinal(ct)
        }
    }

    @Test
    fun `generateDaSlaSignature rejects invalid seed length and oversized message`() {
        val (pub, _) = generateEphemeralRsa(1024)
        assertThrows(IllegalArgumentException::class.java) {
            MtkSlaCrypto.generateDaSlaSignature(byteArrayOf(1, 2, 3), pub.modulus, pub.publicExponent, seedOverride = ByteArray(16))
        }
        // For 1024-bit (128B), max OAEP-SHA256 message = 128 - 64 - 2 = 62 bytes
        assertThrows(IllegalArgumentException::class.java) {
            MtkSlaCrypto.generateDaSlaSignature(ByteArray(63), pub.modulus, pub.publicExponent)
        }
    }

    @Test
    fun `SlaKey toString redacts private exponent and full modulus`() {
        val (pub, priv) = generateEphemeralRsa(1024)
        val key = SlaKey(
            vendor = "TestVendor",
            daCodes = listOf(0x0707),
            name = "EphemeralKey",
            n = pub.modulus,
            e = pub.publicExponent,
            d = priv.privateExponent
        )
        val text = key.toString()
        val dHex = priv.privateExponent.toString(16)
        val nHex = pub.modulus.toString(16)
        assertFalse(text.contains(dHex))
        assertFalse(text.contains(nHex))
        assertTrue(text.contains("hasD=true"))
        assertTrue(text.contains("0x0707"))
    }
}
