package com.example.core.adb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.StatFs
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.transfer.TransferProgressSnapshot
import com.example.core.transfer.TransferProgressTracker
import com.example.core.usb.DeviceDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicInteger

sealed interface AdbSessionState {
    data object Disconnected : AdbSessionState
    data object Connecting : AdbSessionState
    data class AwaitingAuth(val message: String = "Tap 'Allow USB debugging' on the target device") : AdbSessionState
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
 * Pure-Kotlin USB ADB protocol engine (24-byte LE framing, unsigned byte-sum checksum,
 * ZLP termination, RSA-2048 SHA-1 DigestInfo auth, multiplexed streams with OKAY flow control,
 * sync LIST/STAT/SEND/RECV/QUIT, shell, reboot, and sideload-host).
 */
class AdbProtocol(
    private val usbManager: () -> UsbManager?,
    private val keyManager: AdbKeyManager,
    private val logger: EventLogger,
    private val onModeUpdated: (DeviceMode, Boolean) -> Unit = { _, _ -> }
) {
    companion object {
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

        private const val SYNC_LIST = "LIST"
        private const val SYNC_DENT = "DENT"
        private const val SYNC_STAT = "STAT"
        private const val SYNC_SEND = "SEND"
        private const val SYNC_RECV = "RECV"
        private const val SYNC_DATA = "DATA"
        private const val SYNC_DONE = "DONE"
        private const val SYNC_OKAY = "OKAY"
        private const val SYNC_FAIL = "FAIL"
        private const val SYNC_QUIT = "QUIT"

        private const val DEFAULT_IO_TIMEOUT_MS = 5_000
        private const val AUTH_WAIT_TIMEOUT_MS = 35_000
        private const val FREE_SPACE_RESERVE_BYTES = 32L * 1024L * 1024L

        fun checksumUnsigned(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
            var sum = 0L
            val end = (offset + length).coerceAtMost(data.size)
            for (i in offset until end) {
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

        fun classifyBanner(banner: String): DeviceMode {
            val lower = banner.lowercase()
            return when {
                lower.startsWith("sideload::") || lower.contains("sideload") -> DeviceMode.ADB_SIDELOAD
                lower.startsWith("recovery::") || lower.contains("recovery") -> DeviceMode.ADB_RECOVERY
                else -> DeviceMode.ADB
            }
        }

        private fun parseModelFromBanner(banner: String): String? {
            val match = Regex("ro\\.product\\.model=([^;:\\u0000]+)").find(banner)
            return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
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
    private var activeConn: UsbDeviceConnection? = null
    @Volatile
    private var activeIntf: UsbInterface? = null
    @Volatile
    private var epIn: UsbEndpoint? = null
    @Volatile
    private var epOut: UsbEndpoint? = null
    @Volatile
    private var negotiatedMaxData: Int = MAX_WRTE_CHUNK

    private val writeLimit: Int get() = negotiatedMaxData.coerceIn(4096, MAX_WRTE_CHUNK)

    internal fun allocateLocalId(): Int = nextLocalId.getAndIncrement()
    internal fun currentWriteLimit(): Int = writeLimit
    internal fun awaitOpenOkayInternal(localId: Int, token: CancellationToken): Int = awaitOpenOkay(localId, token)
    internal fun sendPacketInternal(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int = payload.size) =
        writePacket(command, arg0, arg1, payload, len)
    internal fun readPacketInternal(token: CancellationToken, timeoutMs: Int, allowTimeout: Boolean): AdbPacket? =
        readPacket(token, timeoutMs, allowTimeout)
    internal fun writeStreamChunkInternal(localId: Int, remoteId: Int, data: ByteArray, length: Int, token: CancellationToken) =
        writeStreamChunk(localId, remoteId, data, length, token)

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
            activeConn = conn
            activeIntf = adbIntf
            epIn = inEndpoint
            epOut = outEndpoint

            val connected = performHandshake(token)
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
        activeConn = null
        activeIntf = null
        epIn = null
        epOut = null
        runCatching { if (intf != null) conn.releaseInterface(intf) }
        runCatching { conn.close() }
        onModeUpdated(DeviceMode.ADB, false)
        _state.value = AdbSessionState.Disconnected
    }

    private fun performHandshake(token: CancellationToken): AdbSessionState.Connected {
        val bannerBytes = "host::\u0000".toByteArray(Charsets.US_ASCII)
        writePacket(A_CNXN, ADB_VERSION, HOST_MAX_DATA, bannerBytes)

        var signatureSent = false
        var pubKeySent = false
        val deadline = System.currentTimeMillis() + AUTH_WAIT_TIMEOUT_MS

        while (System.currentTimeMillis() < deadline) {
            token.throwIfCancelled("Cancelled during ADB handshake")
            val timeout = if (pubKeySent) 1_000 else DEFAULT_IO_TIMEOUT_MS
            val pkt = readPacket(token, timeoutMs = timeout, allowTimeout = pubKeySent) ?: continue

            when (pkt.command) {
                A_CNXN -> {
                    val maxData = pkt.arg1.coerceAtLeast(4096)
                    negotiatedMaxData = maxData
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
                        val sig = keyManager.signAuthToken(pkt.data)
                        logger.info("ADB", "AUTH_TOKEN received -> sending AUTH_SIGNATURE (256B)")
                        writePacket(A_AUTH, AUTH_SIGNATURE, 0, sig)
                    } else if (!pubKeySent) {
                        pubKeySent = true
                        val pubKey = keyManager.getAdbPublicKeyPayload()
                        logger.warn("ADB", "AUTH challenge repeated -> sending RSA-2048 public key; awaiting device approval")
                        _state.value = AdbSessionState.AwaitingAuth()
                        writePacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKey)
                    }
                }
            }
        }
        throw IOException(
            if (pubKeySent) "Timed out waiting for USB debugging authorization on target device."
            else "ADB CNXN handshake timed out."
        )
    }

    /**
     * Runs `shell:<command>` and streams output lines cleanly with Stop/Cancel support.
     */
    fun shell(
        command: String,
        token: CancellationToken,
        onLine: (String) -> Unit = {}
    ): String {
        val localId = nextLocalId.getAndIncrement()
        val service = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
        writePacket(A_OPEN, localId, 0, service)

        var remoteId = awaitOpenOkay(localId, token)
        val out = ByteArrayOutputStream()
        val lineBuf = StringBuilder()

        try {
            while (true) {
                token.throwIfCancelled("Shell command cancelled")
                val pkt = readPacket(token, timeoutMs = 1_500, allowTimeout = true) ?: continue
                if (pkt.arg1 != localId && pkt.command != A_CLSE) continue
                when (pkt.command) {
                    A_WRTE -> {
                        if (remoteId == 0) remoteId = pkt.arg0
                        writePacket(A_OKAY, localId, remoteId, ByteArray(0))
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
                            if (remoteId != 0) runCatching { writePacket(A_CLSE, localId, remoteId, ByteArray(0)) }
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
        writePacket(A_OPEN, localId, 0, service)
        runCatching { awaitOpenOkay(localId, token) }
    }

    private fun awaitOpenOkay(localId: Int, token: CancellationToken): Int {
        val deadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < deadline) {
            token.throwIfCancelled("Cancelled waiting for ADB stream")
            val pkt = readPacket(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
            if (pkt.arg1 != localId) continue
            when (pkt.command) {
                A_OKAY -> return pkt.arg0
                A_CLSE -> throw IOException("ADB target refused stream open.")
            }
        }
        throw IOException("Timed out waiting for ADB OKAY.")
    }

    private fun writeStreamChunk(localId: Int, remoteId: Int, data: ByteArray, length: Int, token: CancellationToken) {
        var pos = 0
        while (pos < length) {
            token.throwIfCancelled("ADB write cancelled")
            val chunkLen = minOf(writeLimit, length - pos)
            val slice = if (pos == 0 && chunkLen == data.size) data else data.copyOfRange(pos, pos + chunkLen)
            writePacket(A_WRTE, localId, remoteId, slice, chunkLen)
            // Respect OKAY flow control
            val deadline = System.currentTimeMillis() + 10_000L
            var gotOkay = false
            while (!gotOkay && System.currentTimeMillis() < deadline) {
                token.throwIfCancelled("ADB flow control cancelled")
                val pkt = readPacket(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
                if (pkt.arg1 == localId && pkt.command == A_OKAY) gotOkay = true
                if (pkt.arg1 == localId && pkt.command == A_CLSE) throw IOException("ADB stream closed during transfer.")
            }
            if (!gotOkay) throw IOException("Timed out waiting for ADB OKAY flow-control ack.")
            pos += chunkLen
        }
    }

    private fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, len: Int = payload.size) {
        val conn = activeConn ?: throw IOException("ADB USB connection closed.")
        val out = epOut ?: throw IOException("ADB OUT endpoint unavailable.")
        val header = encodeHeader(command, arg0, arg1, payload, len)
        bulkWriteAll(conn, out, header, HEADER_BYTES)
        if (len > 0) bulkWriteAll(conn, out, payload, len)
    }

    private fun bulkWriteAll(conn: UsbDeviceConnection, ep: UsbEndpoint, data: ByteArray, len: Int) {
        var offset = 0
        while (offset < len) {
            val want = minOf(16384, len - offset)
            val buf = if (offset == 0 && want == data.size) data else data.copyOfRange(offset, offset + want)
            val wrote = conn.bulkTransfer(ep, buf, want, DEFAULT_IO_TIMEOUT_MS)
            if (wrote <= 0) throw IOException("ADB USB bulk write failed ($wrote).")
            offset += wrote
        }
        // Send zero-length packet (ZLP) when exact multiple of endpoint maxPacketSize
        if (len > 0 && ep.maxPacketSize > 0 && len % ep.maxPacketSize == 0) {
            conn.bulkTransfer(ep, ByteArray(0), 0, DEFAULT_IO_TIMEOUT_MS)
        }
    }

    private fun readPacket(
        token: CancellationToken,
        timeoutMs: Int,
        allowTimeout: Boolean
    ): AdbPacket? {
        val conn = activeConn ?: throw IOException("ADB USB connection closed.")
        val inEp = epIn ?: throw IOException("ADB IN endpoint unavailable.")
        val hdr = ByteArray(HEADER_BYTES)
        val gotHdr = bulkReadExact(conn, inEp, hdr, HEADER_BYTES, timeoutMs, allowTimeout, token) ?: return null
        if (!gotHdr) return null

        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val dataLen = bb.int
        val dataCheck = bb.int
        val magic = bb.int
        if (magic != (cmd xor -1)) throw IOException("ADB header magic mismatch.")
        if (dataLen < 0 || dataLen > HOST_MAX_DATA) throw IOException("Invalid ADB payload length: $dataLen")

        val data = ByteArray(dataLen)
        if (dataLen > 0) {
            bulkReadExact(conn, inEp, data, dataLen, DEFAULT_IO_TIMEOUT_MS, allowTimeout = false, token = token)
            if (checksumUnsigned(data) != dataCheck) {
                throw IOException("ADB payload checksum mismatch.")
            }
        }
        return AdbPacket(cmd, arg0, arg1, data)
    }

    private fun bulkReadExact(
        conn: UsbDeviceConnection,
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
}
