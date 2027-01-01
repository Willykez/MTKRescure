package com.example.core.adb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.usb.DeviceDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

sealed interface AdbSessionState {
    data object Disconnected : AdbSessionState
    data object Connecting : AdbSessionState
    data class AwaitingAuth(val message: String = "Approve on device") : AdbSessionState
    data class Connected(
        val mode: DeviceMode,
        val banner: String,
        val deviceModel: String? = null,
        val maxData: Int
    ) : AdbSessionState
    data class Error(val message: String) : AdbSessionState
}

data class AdbRemoteEntry(
    val name: String,
    val path: String,
    val mode: Int,
    val sizeBytes: Long,
    val mtimeSeconds: Long
) {
    val isDirectory: Boolean get() = (mode and 0xF000) == 0x4000
}

/**
 * Concise read-only device properties queried via a single `adb shell` call in `ADB`/`ADB_RECOVERY`.
 */
data class AdbDeviceInfo(
    val model: String = "",
    val androidVersion: String = "",
    val sdkInt: String = "",
    val slotSuffix: String = "",
    val verifiedBootState: String = "",
    val flashLocked: String = "",
    val banner: String = ""
) {
    val hasAnyValue: Boolean
        get() = model.isNotBlank() || androidVersion.isNotBlank() || sdkInt.isNotBlank() ||
            slotSuffix.isNotBlank() || verifiedBootState.isNotBlank() || flashLocked.isNotBlank()

    companion object {
        const val READ_INFO_SHELL_CMD =
            "for p in ro.product.model ro.build.version.release ro.build.version.sdk ro.boot.slot_suffix ro.boot.verifiedbootstate ro.boot.flash.locked; do echo \"\$p=\$(getprop \$p)\"; done"

        fun parseGetpropSnapshot(raw: String, banner: String = ""): AdbDeviceInfo {
            val map = mutableMapOf<String, String>()
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim()
                    val v = line.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
                }
            }
            return AdbDeviceInfo(
                model = map["ro.product.model"].orEmpty(),
                androidVersion = map["ro.build.version.release"].orEmpty(),
                sdkInt = map["ro.build.version.sdk"].orEmpty(),
                slotSuffix = map["ro.boot.slot_suffix"].orEmpty(),
                verifiedBootState = map["ro.boot.verifiedbootstate"].orEmpty(),
                flashLocked = map["ro.boot.flash.locked"].orEmpty(),
                banner = banner
            )
        }
    }
}

/**
 * Decoded 24-byte little-endian ADB packet header.
 */
data class DecodedAdbHeader(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val dataLength: Int,
    val dataChecksum: Int,
    val magic: Int
)

/**
 * Wire-level ADB packet transport abstraction (USB Host in production, loopback/fake in unit tests).
 */
interface AdbWireTransport {
    fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int = payload.size)
    fun readPacket(token: CancellationToken, timeoutMs: Int, allowTimeout: Boolean): AdbProtocol.AdbPacket?
}

/**
 * Pure-Kotlin USB ADB protocol engine (24-byte LE framing, unsigned byte-sum checksum,
 * ZLP termination, RSA-2048 raw PKCS#1 v1.5 SHA-1 DigestInfo auth, multiplexed streams with
 * OKAY flow control, sync LIST/STAT/SEND/RECV/QUIT, shell, reboot, and sideload-host).
 */
class AdbProtocol(
    private val usbManager: () -> UsbManager?,
    private val keyManager: AdbKeyManager,
    private val logger: EventLogger,
    private val onModeUpdated: (DeviceMode, Boolean) -> Unit = { _, _ -> }
) {
    companion object {
        const val A_SYNC = 0x434E5953
        const val A_CNXN = 0x4E584E43
        const val A_AUTH = 0x48545541
        const val A_OPEN = 0x4E45504F
        const val A_OKAY = 0x59414B4F
        const val A_CLSE = 0x45534C43
        const val A_WRTE = 0x45545257

        const val ADB_VERSION = 0x01000000
        const val HOST_MAX_DATA = 262144
        const val MAX_WRTE_CHUNK = 65536
        const val HEADER_BYTES = 24

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3

        private const val DEFAULT_IO_TIMEOUT_MS = 5_000
        private const val AUTH_WAIT_TIMEOUT_MS = 45_000

        /**
         * Unsigned 32-bit byte-sum checksum required by AOSP ADB framing (NOT CRC-32 polynomial).
         */
        fun checksumUnsigned(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
            var sum = 0L
            val end = (offset + length).coerceAtMost(data.size)
            for (i in offset.coerceAtLeast(0) until end) {
                sum = (sum + (data[i].toInt() and 0xFF)) and 0xFFFFFFFFL
            }
            return sum.toInt()
        }

        fun encodeHeader(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int = payload.size): ByteArray {
            val buf = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(command)
            buf.putInt(arg0)
            buf.putInt(arg1)
            buf.putInt(len)
            buf.putInt(if (len > 0) checksumUnsigned(payload, 0, len) else 0)
            buf.putInt(command xor -1)
            return buf.array()
        }

        /**
         * Decodes and validates a 24-byte little-endian ADB header (checks `magic == command xor -1`
         * and payload length bounds).
         */
        fun decodeHeader(hdr: ByteArray): DecodedAdbHeader {
            if (hdr.size != HEADER_BYTES) {
                throw IOException("Invalid ADB header size: ${hdr.size} (expected $HEADER_BYTES)")
            }
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = bb.int
            val arg0 = bb.int
            val arg1 = bb.int
            val dataLen = bb.int
            val dataCheck = bb.int
            val magic = bb.int
            if (magic != (cmd xor -1)) throw IOException("ADB header magic mismatch.")
            if (dataLen < 0 || dataLen > HOST_MAX_DATA) throw IOException("Invalid ADB payload length: $dataLen")
            return DecodedAdbHeader(cmd, arg0, arg1, dataLen, dataCheck, magic)
        }

        /**
         * Classifies the target's `A_CNXN` banner prefix into the shared [DeviceMode] enum.
         */
        fun classifyBanner(banner: String): DeviceMode {
            val lower = banner.lowercase()
            return when {
                lower.startsWith("sideload::") || lower.contains(":sideload") -> DeviceMode.ADB_SIDELOAD
                lower.startsWith("recovery::") || lower.startsWith("rescue::") -> DeviceMode.ADB_RECOVERY
                lower.startsWith("bootloader::") -> DeviceMode.FASTBOOT
                lower.startsWith("device::") -> DeviceMode.ADB
                lower.contains("sideload") -> DeviceMode.ADB_SIDELOAD
                lower.contains("recovery") -> DeviceMode.ADB_RECOVERY
                else -> DeviceMode.ADB
            }
        }

        fun parseModelFromBanner(banner: String): String? {
            val match = Regex("ro\\.product\\.model=([^;:\\u0000]+)").find(banner)
            return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }

        /**
         * Pure, unit-testable `A_CNXN` + `A_AUTH` state machine:
         * - Sends `host::\u0000` (no unsupported features).
         * - Tolerates `sideload::` completing `A_CNXN` with zero `A_AUTH` rounds.
         * - Sends one `AUTH_SIGNATURE`, then falls back once to `AUTH_RSAPUBLICKEY` surfacing
         *   `"Approve on device"`. Fails cleanly if the target rejects again after pubkey send.
         * - Clamps `maxData` to `minOf(HOST_MAX_DATA, max(4096, targetMaxData))`.
         */
        fun performHandshakeWithTransport(
            transport: AdbWireTransport,
            signToken: (ByteArray) -> ByteArray,
            getPublicKeyPayload: () -> ByteArray,
            token: CancellationToken,
            authTimeoutMs: Long = AUTH_WAIT_TIMEOUT_MS.toLong(),
            onState: (AdbSessionState) -> Unit = {},
            onInfo: (String) -> Unit = {},
            onWarn: (String) -> Unit = {}
        ): AdbSessionState.Connected {
            val bannerBytes = "host::\u0000".toByteArray(Charsets.US_ASCII)
            transport.writePacket(A_CNXN, ADB_VERSION, HOST_MAX_DATA, bannerBytes)

            var signatureSent = false
            var pubKeySent = false
            val deadline = System.currentTimeMillis() + authTimeoutMs

            while (System.currentTimeMillis() < deadline) {
                token.throwIfCancelled("Cancelled during ADB handshake")
                val timeout = if (pubKeySent) 1_000 else DEFAULT_IO_TIMEOUT_MS
                val pkt = transport.readPacket(token, timeoutMs = timeout, allowTimeout = pubKeySent) ?: continue

                when (pkt.command) {
                    A_CNXN -> {
                        val maxData = minOf(HOST_MAX_DATA, pkt.arg1.coerceAtLeast(4096))
                        val banner = String(pkt.data, Charsets.UTF_8).trimEnd('\u0000')
                        val mode = classifyBanner(banner)
                        return AdbSessionState.Connected(
                            mode = mode,
                            banner = banner,
                            deviceModel = parseModelFromBanner(banner),
                            maxData = maxData
                        )
                    }
                    A_AUTH -> {
                        if (pkt.arg0 != AUTH_TOKEN) continue
                        if (!signatureSent) {
                            signatureSent = true
                            val sig = signToken(pkt.data)
                            onInfo("AUTH_TOKEN received -> sending AUTH_SIGNATURE (${sig.size}B)")
                            transport.writePacket(A_AUTH, AUTH_SIGNATURE, 0, sig)
                        } else if (!pubKeySent) {
                            pubKeySent = true
                            val pubKey = getPublicKeyPayload()
                            onWarn("AUTH challenge repeated -> sending RSA-2048 public key; approve on device")
                            onState(AdbSessionState.AwaitingAuth("Approve on device"))
                            transport.writePacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKey)
                        } else {
                            throw IOException("Device rejected RSA key authorization.")
                        }
                    }
                }
            }
            throw IOException(
                if (pubKeySent) "Timed out waiting for USB debugging approval on device."
                else "ADB CNXN handshake timed out."
            )
        }
    }

    data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray
    )

    private val _state = MutableStateFlow<AdbSessionState>(AdbSessionState.Disconnected)
    val state: StateFlow<AdbSessionState> = _state.asStateFlow()

    private val nextLocalId = AtomicInteger(1)

    @Volatile
    private var activeTransport: AdbWireTransport? = null
    @Volatile
    private var connectedMode: DeviceMode? = null
    @Volatile
    private var negotiatedMaxData: Int = MAX_WRTE_CHUNK

    private val writeLimit: Int get() = negotiatedMaxData.coerceIn(4096, MAX_WRTE_CHUNK)

    internal fun allocateLocalId(): Int = nextLocalId.getAndIncrement()
    internal fun currentWriteLimit(): Int = writeLimit
    internal fun currentTransport(): AdbWireTransport? = activeTransport
    internal fun awaitOpenOkayInternal(localId: Int, token: CancellationToken): Int = awaitOpenOkay(localId, token)
    internal fun sendPacketInternal(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int = payload.size) =
        requireTransport().writePacket(command, arg0, arg1, payload, len)
    internal fun readPacketInternal(token: CancellationToken, timeoutMs: Int, allowTimeout: Boolean): AdbPacket? =
        requireTransport().readPacket(token, timeoutMs, allowTimeout)
    internal fun writeStreamChunkInternal(localId: Int, remoteId: Int, data: ByteArray, length: Int, token: CancellationToken) =
        writeStreamChunk(localId, remoteId, data, length, token)

    private fun requireTransport(): AdbWireTransport =
        activeTransport ?: throw IOException("ADB USB connection closed.")

    /**
     * Opens the ADB interface (0xFF/0x42/0x01), executes CNXN + RSA AUTH handshake,
     * and keeps the connection live inside [block] before releasing safely in NonCancellable.
     */
    suspend fun <T> withSession(
        device: UsbDevice,
        token: CancellationToken,
        block: suspend (AdbProtocol) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        val manager = usbManager() ?: return@withContext Result.failure(IOException("UsbManager unavailable."))
        if (!manager.hasPermission(device)) {
            return@withContext Result.failure(IOException("USB permission not granted for ADB device."))
        }
        val adbIntf = findAdbInterface(device)
            ?: return@withContext Result.failure(IOException("No ADB interface (0xFF/0x42/0x01) found on device."))
        val (inEndpoint, outEndpoint) = findBulkEndpoints(adbIntf)
        if (inEndpoint == null || outEndpoint == null) {
            return@withContext Result.failure(IOException("ADB interface missing bulk IN/OUT endpoints."))
        }

        _state.value = AdbSessionState.Connecting
        val conn = manager.openDevice(device)
            ?: run {
                _state.value = AdbSessionState.Error("openDevice() returned null")
                return@withContext Result.failure(IOException("Failed to open USB ADB device."))
            }

        var claimed = false
        try {
            claimed = conn.claimInterface(adbIntf, true)
            if (!claimed) {
                throw IOException("Failed to claim ADB USB interface #${adbIntf.id}.")
            }
            val transport = UsbAdbWireTransport(conn, inEndpoint, outEndpoint)
            activeTransport = transport

            val connected = performHandshakeWithTransport(
                transport = transport,
                signToken = keyManager::signAuthToken,
                getPublicKeyPayload = keyManager::getAdbPublicKeyPayload,
                token = token,
                onState = { _state.value = it },
                onInfo = { logger.info("ADB", it) },
                onWarn = { logger.warn("ADB", it) }
            )
            negotiatedMaxData = connected.maxData
            connectedMode = connected.mode
            _state.value = connected
            onModeUpdated(connected.mode, true)
            logger.info("ADB", "Connected (${connected.mode.label}) maxData=${connected.maxData} banner=${connected.banner.take(80)}")
            Result.success(block(this@AdbProtocol))
        } catch (ce: CancellationException) {
            logger.cancel("ADB", "ADB session cancelled.")
            throw ce
        } catch (e: Throwable) {
            val msg = e.message ?: "ADB session error"
            _state.value = AdbSessionState.Error(msg)
            logger.error("ADB", msg)
            Result.failure(e)
        } finally {
            withContext(NonCancellable) {
                closeInternal(conn, if (claimed) adbIntf else null)
            }
        }
    }

    private fun closeInternal(conn: UsbDeviceConnection, intf: UsbInterface?) {
        activeTransport = null
        connectedMode = null
        runCatching { if (intf != null) conn.releaseInterface(intf) }
        runCatching { conn.close() }
        onModeUpdated(DeviceMode.ADB, false)
        _state.value = AdbSessionState.Disconnected
    }

    /**
     * Runs `shell:<command>` and streams output lines cleanly with Stop/Cancel support.
     * Blocked cleanly in `ADB_SIDELOAD` mode where `adbd` does not expose a shell service.
     */
    fun shell(
        command: String,
        token: CancellationToken,
        onLine: (String) -> Unit = {}
    ): String {
        if (connectedMode == DeviceMode.ADB_SIDELOAD) {
            throw IOException("Unavailable in Sideload")
        }
        val localId = nextLocalId.getAndIncrement()
        val service = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
        sendPacketInternal(A_OPEN, localId, 0, service)

        var remoteId = awaitOpenOkay(localId, token)
        val out = ByteArrayOutputStream()
        val lineBuf = StringBuilder()

        try {
            while (true) {
                token.throwIfCancelled("Shell command cancelled")
                val pkt = readPacketInternal(token, timeoutMs = 1_500, allowTimeout = true) ?: continue
                if (pkt.arg1 != localId && pkt.command != A_CLSE) continue
                when (pkt.command) {
                    A_WRTE -> {
                        if (remoteId == 0) remoteId = pkt.arg0
                        sendPacketInternal(A_OKAY, localId, remoteId, ByteArray(0))
                        out.write(pkt.data)
                        val chunk = String(pkt.data, Charsets.UTF_8)
                        for (ch in chunk) {
                            if (ch == '\n') {
                                onLine(lineBuf.toString().trimEnd('\r'))
                                lineBuf.setLength(0)
                            } else {
                                lineBuf.append(ch)
                            }
                        }
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId || pkt.arg0 == remoteId) {
                            if (remoteId != 0) runCatching { sendPacketInternal(A_CLSE, localId, remoteId, ByteArray(0)) }
                            break
                        }
                    }
                }
            }
        } finally {
            if (lineBuf.isNotEmpty()) onLine(lineBuf.toString().trimEnd('\r'))
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /**
     * Sends `reboot:<target>` (`""`, `"bootloader"`, `"recovery"`, `"fastboot"`, `"sideload"`, `"sideload-auto-reboot"`).
     */
    fun reboot(target: String, token: CancellationToken) {
        val localId = nextLocalId.getAndIncrement()
        val clean = target.trim()
        val service = "reboot:$clean\u0000".toByteArray(Charsets.UTF_8)
        sendPacketInternal(A_OPEN, localId, 0, service)
        runCatching { awaitOpenOkay(localId, token) }
    }

    /**
     * Powers off the device via `shell:reboot -p` (supported in `ADB` and `ADB_RECOVERY`,
     * unavailable in `ADB_SIDELOAD`).
     */
    fun powerOff(token: CancellationToken) {
        if (connectedMode == DeviceMode.ADB_SIDELOAD) {
            throw IOException("Not in Sideload")
        }
        val localId = nextLocalId.getAndIncrement()
        val service = "shell:reboot -p\u0000".toByteArray(Charsets.UTF_8)
        sendPacketInternal(A_OPEN, localId, 0, service)
        runCatching { awaitOpenOkay(localId, token) }
    }

    private fun awaitOpenOkay(localId: Int, token: CancellationToken): Int {
        val deadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < deadline) {
            token.throwIfCancelled("Cancelled waiting for ADB stream")
            val pkt = readPacketInternal(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
            if (pkt.arg1 != localId) continue
            when (pkt.command) {
                A_OKAY -> return pkt.arg0
                A_CLSE -> throw IOException("ADB target refused stream open.")
            }
        }
        throw IOException("Timed out waiting for ADB OKAY.")
    }

    private fun writeStreamChunk(localId: Int, remoteId: Int, data: ByteArray, length: Int, token: CancellationToken) {
        val transport = requireTransport()
        writeStreamChunkWithTransport(transport, localId, remoteId, data, length, writeLimit, token)
    }

    private fun findAdbInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (DeviceDetector.isAdbInterface(intf)) return intf
        }
        return null
    }

    private fun findBulkEndpoints(intf: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
                else if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
            }
        }
        return inEp to outEp
    }

    private class UsbAdbWireTransport(
        private val conn: UsbDeviceConnection,
        private val epIn: UsbEndpoint,
        private val epOut: UsbEndpoint
    ) : AdbWireTransport {
        override fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int) {
            val header = encodeHeader(command, arg0, arg1, payload, len)
            bulkWriteAll(epOut, header, HEADER_BYTES)
            if (len > 0) bulkWriteAll(epOut, payload, len)
        }

        override fun readPacket(token: CancellationToken, timeoutMs: Int, allowTimeout: Boolean): AdbPacket? {
            val hdr = ByteArray(HEADER_BYTES)
            val gotHdr = bulkReadExact(epIn, hdr, HEADER_BYTES, timeoutMs, allowTimeout, token) ?: return null
            if (!gotHdr) return null

            val decoded = decodeHeader(hdr)
            val data = ByteArray(decoded.dataLength)
            if (decoded.dataLength > 0) {
                bulkReadExact(epIn, data, decoded.dataLength, DEFAULT_IO_TIMEOUT_MS, allowTimeout = false, token = token)
                if (checksumUnsigned(data) != decoded.dataChecksum) {
                    throw IOException("ADB payload checksum mismatch.")
                }
            }
            return AdbPacket(decoded.command, decoded.arg0, decoded.arg1, data)
        }

        private fun bulkWriteAll(ep: UsbEndpoint, data: ByteArray, len: Int) {
            var offset = 0
            while (offset < len) {
                val want = minOf(16384, len - offset)
                val buf = if (offset == 0 && want == data.size) data else data.copyOfRange(offset, offset + want)
                val wrote = conn.bulkTransfer(ep, buf, want, DEFAULT_IO_TIMEOUT_MS)
                if (wrote <= 0) throw IOException("ADB USB bulk write failed ($wrote).")
                offset += wrote
            }
            if (len > 0 && ep.maxPacketSize > 0 && len % ep.maxPacketSize == 0) {
                conn.bulkTransfer(ep, ByteArray(0), 0, DEFAULT_IO_TIMEOUT_MS)
            }
        }

        private fun bulkReadExact(
            ep: UsbEndpoint,
            dst: ByteArray,
            len: Int,
            timeoutMs: Int,
            allowTimeout: Boolean,
            token: CancellationToken
        ): Boolean? {
            var offset = 0
            val tmp = ByteArray(minOf(len, 16384))
            while (offset < len) {
                token.throwIfCancelled("ADB read cancelled")
                val want = minOf(tmp.size, len - offset)
                val n = conn.bulkTransfer(ep, tmp, want, timeoutMs)
                if (n < 0) {
                    if (offset == 0 && allowTimeout) return null
                    throw IOException("ADB USB bulk read timeout/error ($n).")
                }
                if (n > 0) {
                    System.arraycopy(tmp, 0, dst, offset, n)
                    offset += n
                }
            }
            return true
        }
    }
}

internal fun writeStreamChunkWithTransport(
    transport: AdbWireTransport,
    localId: Int,
    remoteId: Int,
    data: ByteArray,
    length: Int,
    maxChunk: Int,
    token: CancellationToken
) {
    val limit = maxChunk.coerceIn(4096, AdbProtocol.MAX_WRTE_CHUNK)
    var pos = 0
    while (pos < length) {
        token.throwIfCancelled("ADB write cancelled")
        val chunkLen = minOf(limit, length - pos)
        val slice = if (pos == 0 && chunkLen == data.size) data else data.copyOfRange(pos, pos + chunkLen)
        transport.writePacket(AdbProtocol.A_WRTE, localId, remoteId, slice, chunkLen)
        val deadline = System.currentTimeMillis() + 10_000L
        var gotOkay = false
        while (!gotOkay && System.currentTimeMillis() < deadline) {
            token.throwIfCancelled("ADB flow control cancelled")
            val pkt = transport.readPacket(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
            if (pkt.arg1 == localId && pkt.command == AdbProtocol.A_OKAY) gotOkay = true
            if (pkt.arg1 == localId && pkt.command == AdbProtocol.A_CLSE) {
                throw IOException("ADB stream closed during transfer.")
            }
        }
        if (!gotOkay) throw IOException("Timed out waiting for ADB OKAY flow-control ack.")
        pos += chunkLen
    }
}
