package com.example

import com.example.core.adb.AdbDeviceInfo
import com.example.core.adb.AdbKeyManager
import com.example.core.adb.AdbProtocol
import com.example.core.adb.AdbSessionState
import com.example.core.adb.AdbWireTransport
import com.example.core.adb.executeSideloadChannel
import com.example.core.adb.hasValidZipMagic
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.model.ModeCapability
import com.example.core.model.RebootTarget
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.ReadableByteChannel
import java.nio.channels.WritableByteChannel
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.util.ArrayDeque
import javax.crypto.Cipher

class Pass2AdbTest {

    private class FakeLoopbackTransport(
        private val inbound: ArrayDeque<AdbProtocol.AdbPacket> = ArrayDeque(),
        private val onWrite: (AdbProtocol.AdbPacket, ArrayDeque<AdbProtocol.AdbPacket>) -> Unit = { _, _ -> }
    ) : AdbWireTransport {
        val sentPackets = mutableListOf<AdbProtocol.AdbPacket>()

        override fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int) {
            val copy = if (len == 0) ByteArray(0) else payload.copyOfRange(0, len)
            val pkt = AdbProtocol.AdbPacket(command, arg0, arg1, copy)
            sentPackets.add(pkt)
            onWrite(pkt, inbound)
        }

        override fun readPacket(
            token: CancellationToken,
            timeoutMs: Int,
            allowTimeout: Boolean
        ): AdbProtocol.AdbPacket? {
            token.throwIfCancelled("Cancelled in fake transport")
            return inbound.pollFirst() ?: if (allowTimeout) null else throw IOException("No packet queued")
        }
    }

    /** Wraps a real FileChannel and forces every positional read to return at most [maxBytesPerRead]. */
    private class ShortReadFileChannel(
        private val delegate: FileChannel,
        private val maxBytesPerRead: Int = 13
    ) : FileChannel() {
        override fun read(dst: ByteBuffer, position: Long): Int {
            val limit = dst.limit()
            val capped = minOf(limit, dst.position() + maxBytesPerRead)
            dst.limit(capped)
            val n = delegate.read(dst, position)
            dst.limit(limit)
            return n
        }

        override fun read(dst: ByteBuffer): Int = delegate.read(dst)
        override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int): Long = delegate.read(dsts, offset, length)
        override fun write(src: ByteBuffer): Int = delegate.write(src)
        override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int): Long = delegate.write(srcs, offset, length)
        override fun write(src: ByteBuffer, position: Long): Int = delegate.write(src, position)
        override fun position(): Long = delegate.position()
        override fun position(newPosition: Long): FileChannel = delegate.position(newPosition)
        override fun size(): Long = delegate.size()
        override fun truncate(size: Long): FileChannel = delegate.truncate(size)
        override fun force(metaData: Boolean) = delegate.force(metaData)
        override fun transferTo(position: Long, count: Long, target: WritableByteChannel): Long = delegate.transferTo(position, count, target)
        override fun transferFrom(src: ReadableByteChannel, position: Long, count: Long): Long = delegate.transferFrom(src, position, count)
        override fun map(mode: MapMode, position: Long, size: Long): MappedByteBuffer = delegate.map(mode, position, size)
        override fun lock(position: Long, size: Long, shared: Boolean): FileLock = delegate.lock(position, size, shared)
        override fun tryLock(position: Long, size: Long, shared: Boolean): FileLock? = delegate.tryLock(position, size, shared)
        override fun implCloseChannel() = delegate.close()
    }

    @Test
    fun headerEncodeDecodeAndUnsignedByteSumChecksum() {
        val payload = byteArrayOf(0x00, 0x7F, 0x80.toByte(), 0xFF.toByte(), 0x01)
        // Unsigned sum: 0 + 127 + 128 + 255 + 1 = 511
        assertEquals(511, AdbProtocol.checksumUnsigned(payload))

        val hdr = AdbProtocol.encodeHeader(AdbProtocol.A_CNXN, AdbProtocol.ADB_VERSION, 65536, payload)
        assertEquals(24, hdr.size)
        val decoded = AdbProtocol.decodeHeader(hdr)
        assertEquals(AdbProtocol.A_CNXN, decoded.command)
        assertEquals(AdbProtocol.ADB_VERSION, decoded.arg0)
        assertEquals(65536, decoded.arg1)
        assertEquals(payload.size, decoded.dataLength)
        assertEquals(511, decoded.dataChecksum)
        assertEquals(AdbProtocol.A_CNXN xor -1, decoded.magic)

        // Corrupt magic must fail
        val badMagic = hdr.copyOf()
        badMagic[20] = (badMagic[20].toInt() xor 0x01).toByte()
        try {
            AdbProtocol.decodeHeader(badMagic)
            fail("Expected IOException for corrupt magic")
        } catch (_: IOException) {
            // expected
        }

        // Oversized length must fail
        val badLen = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(AdbProtocol.A_WRTE)
            .putInt(1)
            .putInt(2)
            .putInt(AdbProtocol.HOST_MAX_DATA + 1)
            .putInt(0)
            .putInt(AdbProtocol.A_WRTE xor -1)
            .array()
        try {
            AdbProtocol.decodeHeader(badLen)
            fail("Expected IOException for oversized payload length")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun bannerClassificationMapsAllPass2Prefixes() {
        assertEquals(DeviceMode.ADB, AdbProtocol.classifyBanner("device::ro.product.model=Pixel;"))
        assertEquals(DeviceMode.ADB_RECOVERY, AdbProtocol.classifyBanner("recovery::ro.product.device=k6877;"))
        assertEquals(DeviceMode.ADB_RECOVERY, AdbProtocol.classifyBanner("rescue::"))
        assertEquals(DeviceMode.ADB_SIDELOAD, AdbProtocol.classifyBanner("sideload::"))
        assertEquals(DeviceMode.FASTBOOT, AdbProtocol.classifyBanner("bootloader::"))
        assertEquals("Pixel 8", AdbProtocol.parseModelFromBanner("device::ro.product.model=Pixel 8;ro.product.name=shiba"))
    }

    @Test
    fun rsaPublicKeyStructAndRawPkcs1v15Sha1SignatureVerifyWithJdkPublicKey() {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(AdbKeyManager.KEY_SIZE_BITS)
        val kp = gen.generateKeyPair()
        val pub = kp.public as RSAPublicKey
        val priv = kp.private as RSAPrivateKey

        // Verify 524-byte Android RSAPublicKey struct math
        val struct = AdbKeyManager.encodeAdbRsaPublicKeyStruct(pub)
        assertEquals(524, struct.size)
        val bb = ByteBuffer.wrap(struct).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, bb.int) // len
        val n0inv = bb.int.toLong() and 0xFFFFFFFFL
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0 = pub.modulus.remainder(r32)
        val check = n0.multiply(BigInteger.valueOf(n0inv)).mod(r32)
        assertEquals(r32.subtract(BigInteger.ONE), check) // n0 * n0inv ≡ -1 mod 2^32

        val nBytes = ByteArray(256)
        bb.get(nBytes)
        val nDecoded = BigInteger(1, nBytes.reversedArray())
        assertEquals(pub.modulus, nDecoded)

        val rrBytes = ByteArray(256)
        bb.get(rrBytes)
        val rrDecoded = BigInteger(1, rrBytes.reversedArray())
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(pub.modulus), rrDecoded)
        assertEquals(pub.publicExponent.toInt(), bb.int)

        // Verify public key payload suffix
        val pubPayload = String(AdbKeyManager.formatAdbPublicKeyPayload(pub), Charsets.US_ASCII)
        assertTrue(pubPayload.endsWith(" mtkrescue@android\u0000"))

        // Verify raw RSA/ECB/NoPadding PKCS#1 v1.5 SHA-1 DigestInfo signing via JDK public key recovery
        val token = ByteArray(20) { (0xA0 + it).toByte() }
        val sig = AdbKeyManager.signAuthTokenWithPrivateKey(priv, token)
        assertEquals(256, sig.size)

        val verifyCipher = Cipher.getInstance("RSA/ECB/NoPadding")
        verifyCipher.init(Cipher.DECRYPT_MODE, pub)
        val recovered = verifyCipher.doFinal(sig)
        val expectedBlock = AdbKeyManager.buildPkcs1v15Sha1PaddedBlock(256, token)
        assertArrayEquals(expectedBlock, recovered)
    }

    @Test
    fun authStateMachineAcceptsOnSignature() {
        val token20 = ByteArray(20) { it.toByte() }
        val transport = FakeLoopbackTransport { pkt, q ->
            when (pkt.command) {
                AdbProtocol.A_CNXN -> q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token20))
                AdbProtocol.A_AUTH -> if (pkt.arg0 == AdbProtocol.AUTH_SIGNATURE) {
                    q.addLast(
                        AdbProtocol.AdbPacket(
                            AdbProtocol.A_CNXN,
                            AdbProtocol.ADB_VERSION,
                            1_048_576, // > HOST_MAX_DATA -> must clamp
                            "device::ro.product.model=TestPhone\u0000".toByteArray(Charsets.UTF_8)
                        )
                    )
                }
            }
        }
        val states = mutableListOf<AdbSessionState>()
        val connected = AdbProtocol.performHandshakeWithTransport(
            transport = transport,
            signToken = { ByteArray(256) { 0x42 } },
            getPublicKeyPayload = { fail("Should not send pubkey when signature accepted"); ByteArray(0) },
            token = CancellationToken(),
            onState = { states.add(it) }
        )
        assertEquals(DeviceMode.ADB, connected.mode)
        assertEquals("TestPhone", connected.deviceModel)
        assertEquals(AdbProtocol.HOST_MAX_DATA, connected.maxData)
        assertTrue(states.none { it is AdbSessionState.AwaitingAuth })
    }

    @Test
    fun authStateMachineFallsBackToPubkeyOnceThenConnects() {
        val token20 = ByteArray(20) { (it + 1).toByte() }
        var authChallenges = 0
        val transport = FakeLoopbackTransport { pkt, q ->
            when (pkt.command) {
                AdbProtocol.A_CNXN -> {
                    authChallenges++
                    q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token20))
                }
                AdbProtocol.A_AUTH -> when (pkt.arg0) {
                    AdbProtocol.AUTH_SIGNATURE -> {
                        authChallenges++
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token20))
                    }
                    AdbProtocol.AUTH_RSAPUBLICKEY -> q.addLast(
                        AdbProtocol.AdbPacket(
                            AdbProtocol.A_CNXN,
                            AdbProtocol.ADB_VERSION,
                            65536,
                            "recovery::\u0000".toByteArray(Charsets.UTF_8)
                        )
                    )
                }
            }
        }
        val states = mutableListOf<AdbSessionState>()
        val connected = AdbProtocol.performHandshakeWithTransport(
            transport = transport,
            signToken = { ByteArray(256) { 0x11 } },
            getPublicKeyPayload = { "PUBKEY mtkrescue@android\u0000".toByteArray(Charsets.US_ASCII) },
            token = CancellationToken(),
            onState = { states.add(it) }
        )
        assertEquals(2, authChallenges)
        assertEquals(DeviceMode.ADB_RECOVERY, connected.mode)
        assertTrue(states.any { it is AdbSessionState.AwaitingAuth && it.message == "Approve on device" })
    }

    @Test
    fun authStateMachineStopsCleanlyOnThirdReject() {
        val token20 = ByteArray(20) { 0x5A }
        val transport = FakeLoopbackTransport { pkt, q ->
            when (pkt.command) {
                AdbProtocol.A_CNXN, AdbProtocol.A_AUTH ->
                    q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token20))
            }
        }
        try {
            AdbProtocol.performHandshakeWithTransport(
                transport = transport,
                signToken = { ByteArray(256) },
                getPublicKeyPayload = { "PUBKEY\u0000".toByteArray(Charsets.US_ASCII) },
                token = CancellationToken()
            )
            fail("Expected IOException when device rejects RSA key after pubkey send")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("rejected", ignoreCase = true))
        }
    }

    @Test
    fun authStateMachineSkipsAuthForSideloadBanner() {
        val transport = FakeLoopbackTransport { pkt, q ->
            if (pkt.command == AdbProtocol.A_CNXN) {
                q.addLast(
                    AdbProtocol.AdbPacket(
                        AdbProtocol.A_CNXN,
                        AdbProtocol.ADB_VERSION,
                        65536,
                        "sideload::\u0000".toByteArray(Charsets.UTF_8)
                    )
                )
            }
        }
        val connected = AdbProtocol.performHandshakeWithTransport(
            transport = transport,
            signToken = { fail("sideload:: must not require AUTH"); ByteArray(0) },
            getPublicKeyPayload = { fail("sideload:: must not require AUTH"); ByteArray(0) },
            token = CancellationToken()
        )
        assertEquals(DeviceMode.ADB_SIDELOAD, connected.mode)
    }

    @Test
    fun sideloadChannelHandlesNonSequentialBlocksPartialFinalAndShortReads() {
        val blockSize = 4096
        val totalSize = blockSize * 2 + 123 // 2 full blocks + final partial block
        val data = ByteArray(totalSize) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        // Stamp valid PK\x03\x04 ZIP header
        data[0] = 0x50; data[1] = 0x4B; data[2] = 0x03; data[3] = 0x04

        val tmp = File.createTempFile("sideload_test_", ".zip")
        try {
            tmp.writeBytes(data)
            val requests = ArrayDeque(listOf("00000000", "00000002", "00000001", "DONEDONE"))
            val receivedBlocks = mutableListOf<ByteArray>()
            var activeReq = ""
            var expectedBytes = 0
            val curBuf = mutableListOf<Byte>()

            val transport = FakeLoopbackTransport { pkt, q ->
                when (pkt.command) {
                    AdbProtocol.A_OPEN -> {
                        val svc = String(pkt.data, Charsets.UTF_8)
                        assertEquals("sideload-host:$totalSize:$blockSize\u0000", svc)
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_OKAY, 99, pkt.arg0, ByteArray(0)))
                        activeReq = requests.removeFirst()
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_WRTE, 99, pkt.arg0, activeReq.toByteArray(Charsets.US_ASCII)))
                        expectedBytes = when (activeReq) {
                            "00000000", "00000001" -> blockSize
                            "00000002" -> 123
                            else -> 0
                        }
                        curBuf.clear()
                    }
                    AdbProtocol.A_WRTE -> {
                        pkt.data.forEach { curBuf.add(it) }
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_OKAY, 99, pkt.arg0, ByteArray(0)))
                        if (curBuf.size >= expectedBytes) {
                            receivedBlocks.add(curBuf.toByteArray())
                            curBuf.clear()
                            activeReq = requests.removeFirst()
                            q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_WRTE, 99, pkt.arg0, activeReq.toByteArray(Charsets.US_ASCII)))
                            expectedBytes = when (activeReq) {
                                "00000000", "00000001" -> blockSize
                                "00000002" -> 123
                                else -> 0
                            }
                        }
                    }
                }
            }

            RandomAccessFile(tmp, "r").channel.use { realCh ->
                assertTrue(hasValidZipMagic(realCh))
                val res = executeSideloadChannel(
                    transport = transport,
                    localId = 7,
                    maxWriteChunk = blockSize,
                    channel = ShortReadFileChannel(realCh, maxBytesPerRead = 13),
                    totalSize = totalSize.toLong(),
                    displayName = "test.zip",
                    blockSize = blockSize,
                    token = CancellationToken(),
                    reportForeground = false
                )
                assertTrue("Expected success, got: ${res.exceptionOrNull()}", res.isSuccess)
            }

            assertEquals(3, receivedBlocks.size)
            assertArrayEquals(data.copyOfRange(0, blockSize), receivedBlocks[0])
            assertArrayEquals(data.copyOfRange(blockSize * 2, totalSize), receivedBlocks[1])
            assertArrayEquals(data.copyOfRange(blockSize, blockSize * 2), receivedBlocks[2])
            assertTrue(transport.sentPackets.any { it.command == AdbProtocol.A_CLSE })
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun sideloadChannelHandlesFailAndCancellationCleanly() {
        val tmp = File.createTempFile("sideload_fail_", ".zip")
        try {
            val content = ByteArray(4096) { 0x10 }
            content[0] = 0x50; content[1] = 0x4B; content[2] = 0x05; content[3] = 0x06
            tmp.writeBytes(content)

            // FAILFAIL test
            val failTransport = FakeLoopbackTransport { pkt, q ->
                if (pkt.command == AdbProtocol.A_OPEN) {
                    q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_OKAY, 50, pkt.arg0, ByteArray(0)))
                    q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_WRTE, 50, pkt.arg0, "FAILbad signature".toByteArray(Charsets.US_ASCII)))
                }
            }
            RandomAccessFile(tmp, "r").channel.use { ch ->
                assertTrue(hasValidZipMagic(ch))
                val failRes = executeSideloadChannel(
                    transport = failTransport,
                    localId = 3,
                    maxWriteChunk = 4096,
                    channel = ch,
                    totalSize = content.size.toLong(),
                    displayName = "bad.zip",
                    blockSize = 4096,
                    token = CancellationToken(),
                    reportForeground = false
                )
                assertTrue(failRes.isFailure)
                assertTrue(failRes.exceptionOrNull()?.message.orEmpty().contains("bad signature", ignoreCase = true))
                assertTrue(failTransport.sentPackets.any { it.command == AdbProtocol.A_CLSE })
            }

            // Cancellation test
            val token = CancellationToken()
            val cancelTransport = FakeLoopbackTransport { pkt, q ->
                when (pkt.command) {
                    AdbProtocol.A_OPEN -> {
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_OKAY, 51, pkt.arg0, ByteArray(0)))
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_WRTE, 51, pkt.arg0, "00000000".toByteArray(Charsets.US_ASCII)))
                    }
                    AdbProtocol.A_WRTE -> {
                        token.cancel()
                        q.addLast(AdbProtocol.AdbPacket(AdbProtocol.A_OKAY, 51, pkt.arg0, ByteArray(0)))
                    }
                }
            }
            RandomAccessFile(tmp, "r").channel.use { ch ->
                try {
                    executeSideloadChannel(
                        transport = cancelTransport,
                        localId = 4,
                        maxWriteChunk = 4096,
                        channel = ch,
                        totalSize = content.size.toLong(),
                        displayName = "cancel.zip",
                        blockSize = 4096,
                        token = token,
                        reportForeground = false
                    )
                    fail("Expected CancellationException")
                } catch (_: CancellationException) {
                    assertTrue(cancelTransport.sentPackets.any { it.command == AdbProtocol.A_CLSE })
                }
            }
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun zipMagicRejectsNonZipAndGetpropParserHandlesAllSixFields() {
        val tmp = File.createTempFile("not_a_zip_", ".bin")
        try {
            tmp.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
            RandomAccessFile(tmp, "r").channel.use { ch ->
                assertFalse(hasValidZipMagic(ch))
            }
        } finally {
            tmp.delete()
        }

        val info = AdbDeviceInfo.parseGetpropSnapshot(
            """
            ro.product.model=Redmi Note 12
            ro.build.version.release=14
            ro.build.version.sdk=34
            ro.boot.slot_suffix=_a
            ro.boot.verifiedbootstate=orange
            ro.boot.flash.locked=0
            """.trimIndent(),
            banner = "device::"
        )
        assertEquals("Redmi Note 12", info.model)
        assertEquals("14", info.androidVersion)
        assertEquals("34", info.sdkInt)
        assertEquals("_a", info.slotSuffix)
        assertEquals("orange", info.verifiedBootState)
        assertEquals("0", info.flashLocked)

        val adbTargets = ModeCapability.evaluateRebootTargets(DeviceMode.ADB, adbShellWired = true)
        assertEquals("shell_poweroff", adbTargets.first { it.target == RebootTarget.POWER_OFF }.wireCommand)
    }
}
