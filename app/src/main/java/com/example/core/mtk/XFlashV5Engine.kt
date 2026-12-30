package com.example.core.mtk

import android.os.StatFs
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.model.toHex32
import com.example.core.state.JobForegroundRegistry
import com.example.core.transfer.TransferProgressSnapshot
import com.example.core.transfer.TransferProgressTracker
import com.example.core.usb.UsbTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Enhanced XFlash V5 DA session engine over little-endian `0xFEEEEEEF` framing.
 * Only transmits opcodes explicitly present in the active [XFlashCommandMap].
 * Never fabricates unverified opcodes or silently swallows status failures.
 */
class XFlashV5Engine(
    private val usb: UsbTransport,
    private val mtk: MtkProtocol,
    private val xflash: XFlashProtocol,
    private val logger: EventLogger,
    private val commandMapProvider: () -> XFlashCommandMap
) : MtkDaSession {

    companion object {
        const val STREAM_CHUNK_BYTES = 64 * 1024
        private const val STATUS_OK = 0
        private const val STATUS_PRELOADER_PATCHED = 0x1D18
        private const val STATUS_ANTI_ROLLBACK = 0xC0020053L
    }

    override val protocolType: DaProtocolType = DaProtocolType.V5_XFLASH

    override val capabilities: DaSessionCapabilities
        get() {
            val map = commandMapProvider()
            val hasFlow = map.protocolFlowDataType != null
            return DaSessionCapabilities(
                protocolType = DaProtocolType.V5_XFLASH,
                missingCommands = map.missingCommands(),
                supportsRead = hasFlow && map.readData != null,
                supportsWrite = hasFlow && map.writePartition != null,
                supportsErase = hasFlow && (map.formatPartition != null || map.format != null),
                supportsBootTo = hasFlow && map.bootTo != null,
                supportsSla = hasFlow && map.slaChallenge != null,
                supportsEmiInit = hasFlow && map.sendEmi != null
            )
        }

    suspend fun uploadDa1(
        da1Bytes: ByteArray,
        loadAddress: Long,
        sigLength: Int,
        token: CancellationToken,
        onProgress: ((Long, Long) -> Unit)? = null
    ): MtkResult<Unit> {
        val sendRes = mtk.sendDa(
            loadAddress = loadAddress,
            payload = da1Bytes,
            sigLen = sigLength,
            token = token,
            onProgress = onProgress
        )
        if (sendRes is MtkResult.Err) return sendRes
        return mtk.jumpDa(loadAddress = loadAddress, token = token)
    }

    override suspend fun sync(token: CancellationToken): MtkResult<Unit> {
        val map = commandMapProvider()
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (map.sync == null) add("SYNC")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_SYNC"))
        return when (val res = xflash.sendCommand(map.sync, "SYNC", dataType = map.protocolFlowDataType!!, token = token, magic = map.magic)) {
            is MtkResult.Err -> res
            is MtkResult.Ok -> verifyStatus(res.value, "XFLASH_SYNC")
        }
    }

    override suspend fun sendEmi(emiBytes: ByteArray, token: CancellationToken): MtkResult<Unit> {
        val map = commandMapProvider()
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (map.sendEmi == null) add("SEND_EMI")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_EMI"))
        logger.warn("XFLASH", "DRAM/EMI init is required when entering via BROM; Preloader mode may already have initialized DRAM.")
        val headerPayload = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(emiBytes.size).array()
        val start = xflash.sendCommand(map.sendEmi, "SEND_EMI", headerPayload, map.protocolFlowDataType!!, token, map.magic)
        if (start is MtkResult.Err) return start
        val statusRes = verifyStatus((start as MtkResult.Ok).value, "XFLASH_EMI")
        if (statusRes is MtkResult.Err) return statusRes
        return streamBytesOut(emiBytes, map.protocolFlowDataType, map.magic, "XFLASH_EMI", token)
    }

    override suspend fun queryDeviceInfo(token: CancellationToken): MtkResult<DaDeviceStorageInfo> {
        val map = commandMapProvider()
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (map.getStorageInfo == null && map.getChipId == null && map.getRamInfo == null) {
                add("GET_STORAGE_INFO")
                add("GET_CHIP_ID")
            }
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_INFO"))

        val flow = map.protocolFlowDataType!!
        var storageSummary = "Unknown"
        var chipIdHex = ""
        var packetLen = 0L
        var ramBytes = 0L

        map.getChipId?.let { op ->
            when (val r = xflash.sendCommand(op, "GET_CHIP_ID", dataType = flow, token = token, magic = map.magic)) {
                is MtkResult.Ok -> chipIdHex = r.value.payload.joinToString("") { "%02X".format(it) }
                is MtkResult.Err -> return r
            }
        }
        map.getPacketLength?.let { op ->
            val r = xflash.sendCommand(op, "GET_PACKET_LENGTH", dataType = flow, token = token, magic = map.magic)
            if (r is MtkResult.Ok && r.value.payload.size >= 4) {
                packetLen = ByteBuffer.wrap(r.value.payload).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            }
        }
        map.getRamInfo?.let { op ->
            val r = xflash.sendCommand(op, "GET_RAM_INFO", dataType = flow, token = token, magic = map.magic)
            if (r is MtkResult.Ok && r.value.payload.size >= 8) {
                ramBytes = ByteBuffer.wrap(r.value.payload).order(ByteOrder.LITTLE_ENDIAN).getLong(0).coerceAtLeast(0L)
            }
        }
        map.getStorageInfo?.let { op ->
            val r = xflash.sendCommand(op, "GET_STORAGE_INFO", dataType = flow, token = token, magic = map.magic)
            if (r is MtkResult.Ok) {
                storageSummary = "V5 Storage (${r.value.payload.size}B report)"
            }
        }

        return MtkResult.Ok(
            DaDeviceStorageInfo(
                storageType = storageSummary,
                packetLengthBytes = packetLen,
                ramSizeBytes = ramBytes,
                daVersion = "V5 XFlash",
                chipIdHex = chipIdHex,
                rawSummary = "chip=$chipIdHex pkt=${packetLen}B ram=${ramBytes}B"
            )
        )
    }

    override suspend fun readPartition(
        partition: String,
        outputFile: File,
        expectedBytes: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit
    ): MtkResult<Long> = withContext(Dispatchers.IO) {
        val map = commandMapProvider()
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (map.readData == null) add("READ_DATA")
        }
        if (missing.isNotEmpty()) return@withContext MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_READ"))

        val parentDir = outputFile.parentFile ?: outputFile
        if (expectedBytes > 0L) {
            val freeBytes = runCatching { StatFs(parentDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
            if (freeBytes < expectedBytes + 16L * 1024L * 1024L) {
                return@withContext MtkResult.Err(
                    MtkError.UsbIoError("XFLASH_READ", "Insufficient storage for readback ($expectedBytes bytes needed, $freeBytes free).")
                )
            }
        }

        val jobId = "xflash_read_$partition"
        val title = "DA V5 Read: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Reading partition", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(expectedBytes.coerceAtLeast(0L), phase = "Reading $partition")
        var totalRead = 0L

        try {
            val partBytes = partition.trim().toByteArray(Charsets.UTF_8)
            val cmdPayload = ByteBuffer.allocate(4 + partBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(partBytes.size).put(partBytes).array()
            val startRes = xflash.sendCommand(map.readData, "READ_DATA", cmdPayload, map.protocolFlowDataType!!, token, map.magic)
            if (startRes is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, startRes.error.title)
                return@withContext startRes
            }
            val statusOk = verifyStatus((startRes as MtkResult.Ok).value, "XFLASH_READ")
            if (statusOk is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, statusOk.error.title)
                return@withContext statusOk
            }

            BufferedOutputStream(FileOutputStream(outputFile), STREAM_CHUNK_BYTES).use { out ->
                while (expectedBytes <= 0L || totalRead < expectedBytes) {
                    token.throwIfCancelled()
                    if (usb.isDetached || !usb.isOpen) throw IOException("USB detached during DA V5 readback.")
                    val pkt = readFrameWithRetry(map.magic, "XFLASH_READ", token)
                    if (pkt.payload.isEmpty()) break
                    out.write(pkt.payload)
                    totalRead += pkt.payload.size.toLong()
                    val snap = tracker.update(totalRead)
                    onProgress(snap)
                    JobForegroundRegistry.current.onJobProgress(jobId, title, snap.phase, snap.bytesDone, snap.totalBytes, snap.speedMBps, snap.etaSeconds)
                    if (expectedBytes > 0L && totalRead >= expectedBytes) break
                }
                out.flush()
            }
            JobForegroundRegistry.current.onJobFinished(jobId, title, true, "Read $totalRead bytes")
            MtkResult.Ok(totalRead)
        } catch (ce: CancellationException) {
            runCatching { outputFile.delete() }
            JobForegroundRegistry.current.onJobCancelled(jobId, title)
            throw ce
        } catch (e: IOException) {
            runCatching { outputFile.delete() }
            val err = if (usb.isDetached || !usb.isOpen) MtkError.UsbDisconnected("XFLASH_READ", e.message ?: "USB link dropped.")
            else MtkError.UsbIoError("XFLASH_READ", e.message ?: "DA V5 read I/O failure.")
            JobForegroundRegistry.current.onJobFinished(jobId, title, false, err.title)
            MtkResult.Err(err)
        }
    }

    override suspend fun writePartition(
        partition: String,
        inputFile: File,
        inputBytes: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit
    ): MtkResult<Unit> = withContext(Dispatchers.IO) {
        val map = commandMapProvider()
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (map.writePartition == null) add("WRITE_PARTITION")
        }
        if (missing.isNotEmpty()) return@withContext MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_WRITE"))

        val jobId = "xflash_write_$partition"
        val title = "DA V5 Write: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Streaming ${inputBytes}B", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(inputBytes, phase = "Writing $partition")
        var sent = 0L

        try {
            val partBytes = partition.trim().toByteArray(Charsets.UTF_8)
            val payload = ByteBuffer.allocate(12 + partBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(inputBytes).putInt(partBytes.size).put(partBytes).array()
            val startRes = xflash.sendCommand(map.writePartition, "WRITE_PARTITION", payload, map.protocolFlowDataType!!, token, map.magic)
            if (startRes is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, startRes.error.title)
                return@withContext startRes
            }
            val statusOk = verifyStatus((startRes as MtkResult.Ok).value, "XFLASH_WRITE")
            if (statusOk is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, statusOk.error.title)
                return@withContext statusOk
            }

            val buf = ByteArray(STREAM_CHUNK_BYTES)
            BufferedInputStream(FileInputStream(inputFile), STREAM_CHUNK_BYTES).use { inp ->
                while (true) {
                    token.throwIfCancelled()
                    val n = inp.read(buf)
                    if (n < 0) break
                    val chunk = if (n == buf.size) buf else buf.copyOf(n)
                    val frame = xflash.encodeFrame(map.protocolFlowDataType, chunk, magic = map.magic)
                    usb.bulkWriteChunked(frame, chunkSize = STREAM_CHUNK_BYTES, token = token)
                    sent += n.toLong()
                    val snap = tracker.update(sent)
                    onProgress(snap)
                    JobForegroundRegistry.current.onJobProgress(jobId, title, snap.phase, snap.bytesDone, snap.totalBytes, snap.speedMBps, snap.etaSeconds)
                }
            }
            val ackPkt = readFrameWithRetry(map.magic, "XFLASH_WRITE_ACK", token)
            val finalStatus = verifyStatus(ackPkt, "XFLASH_WRITE_ACK")
            if (finalStatus is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, finalStatus.error.title)
                return@withContext finalStatus
            }
            JobForegroundRegistry.current.onJobFinished(jobId, title, true, "Wrote $sent bytes to $partition")
            MtkResult.Ok(Unit)
        } catch (ce: CancellationException) {
            JobForegroundRegistry.current.onJobCancelled(jobId, title)
            throw ce
        } catch (e: IOException) {
            val err = if (usb.isDetached || !usb.isOpen) MtkError.UsbDisconnected("XFLASH_WRITE", e.message ?: "USB link dropped.")
            else MtkError.UsbIoError("XFLASH_WRITE", e.message ?: "DA V5 write I/O failure.")
            JobForegroundRegistry.current.onJobFinished(jobId, title, false, err.title)
            MtkResult.Err(err)
        }
    }

    override suspend fun erasePartition(partition: String, token: CancellationToken): MtkResult<Unit> {
        val map = commandMapProvider()
        val opcode = map.formatPartition ?: map.format
        val missing = buildList {
            if (map.protocolFlowDataType == null) add("DATA_TYPE_PROTOCOL_FLOW")
            if (opcode == null) add("FORMAT_PARTITION")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", missing, "XFLASH_ERASE"))
        val payload = partition.trim().toByteArray(Charsets.UTF_8)
        return when (val r = xflash.sendCommand(opcode, "FORMAT_PARTITION", payload, map.protocolFlowDataType!!, token, map.magic)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> verifyStatus(r.value, "XFLASH_ERASE")
        }
    }

    override suspend fun readBootControl(token: CancellationToken): MtkResult<String> {
        val map = commandMapProvider()
        if (map.protocolFlowDataType == null || map.devCtrl == null) {
            return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", listOf("DATA_TYPE_PROTOCOL_FLOW", "DEV_CTRL"), "XFLASH_BOOTCTRL"))
        }
        val sub = map.devCtrlSubCmds["GET_BOOT_SLOT"] ?: return MtkResult.Err(
            MtkError.SchemaIncomplete("V5 XFlash", listOf("DEV_CTRL_SUB_CMDS.GET_BOOT_SLOT"), "XFLASH_BOOTCTRL")
        )
        val payload = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(sub).array()
        return when (val r = xflash.sendCommand(map.devCtrl, "DEV_CTRL", payload, map.protocolFlowDataType, token, map.magic)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> MtkResult.Ok(r.value.payload.toString(Charsets.UTF_8).trimEnd('\u0000').ifBlank { "OK (${r.value.payload.size}B)" })
        }
    }

    override suspend fun rebootOrShutdown(reboot: Boolean, token: CancellationToken): MtkResult<Unit> {
        val map = commandMapProvider()
        val opcode = map.shutdown
        if (map.protocolFlowDataType == null || opcode == null) {
            return MtkResult.Err(MtkError.SchemaIncomplete("V5 XFlash", listOf("DATA_TYPE_PROTOCOL_FLOW", "SHUTDOWN"), "XFLASH_SHUTDOWN"))
        }
        val modePayload = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(if (reboot) 1 else 0).array()
        return when (val r = xflash.sendCommand(opcode, "SHUTDOWN", modePayload, map.protocolFlowDataType, token, map.magic)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> verifyStatus(r.value, "XFLASH_SHUTDOWN")
        }
    }

    override suspend fun closeSession() = Unit

    private fun streamBytesOut(
        bytes: ByteArray,
        dataType: Int,
        magic: Int,
        stage: String,
        token: CancellationToken
    ): MtkResult<Unit> = try {
        var offset = 0
        while (offset < bytes.size) {
            token.throwIfCancelled()
            val len = minOf(STREAM_CHUNK_BYTES, bytes.size - offset)
            val slice = bytes.copyOfRange(offset, offset + len)
            usb.bulkWriteChunked(xflash.encodeFrame(dataType, slice, magic = magic), token = token)
            offset += len
        }
        val ack = readFrameWithRetry(magic, stage, token)
        verifyStatus(ack, stage)
    } catch (e: IOException) {
        MtkResult.Err(MtkError.UsbIoError(stage, e.message ?: "Streaming write failed."))
    }

    private fun readFrameWithRetry(magic: Int, stage: String, token: CancellationToken): XFlashPacket {
        var lastError: IOException? = null
        repeat(2) {
            token.throwIfCancelled()
            if (usb.isDetached || !usb.isOpen) throw IOException("USB detached at $stage.")
            try {
                val hdr = usb.bulkReadExact(XFlashProtocol.HEADER_BYTES, timeoutMs = 4_000, token = token)
                val hb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                val rxMagic = hb.int
                val rxType = hb.int
                val rxLen = hb.int
                if (rxMagic != magic) {
                    throw IOException("Magic mismatch at $stage: got ${rxMagic.toHex32()}, expected ${magic.toHex32()}.")
                }
                if (rxLen < 0 || rxLen > XFlashProtocol.MAX_PACKET_BYTES) {
                    throw IOException("Invalid frame length ($rxLen) at $stage.")
                }
                val payload = if (rxLen > 0) usb.bulkReadExact(rxLen, timeoutMs = 5_000, token = token) else ByteArray(0)
                return XFlashPacket(rxMagic, rxType, rxLen, payload)
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Failed to read XFlash frame at $stage.")
    }

    private fun verifyStatus(pkt: XFlashPacket, stage: String): MtkResult<Unit> {
        if (pkt.payload.isEmpty()) return MtkResult.Ok(Unit)
        if (pkt.payload.size < 4) {
            val rawHex = pkt.payload.joinToString("") { "%02X".format(it) }
            logger.rx("XFLASH", "$stage raw short status=0x$rawHex")
            return MtkResult.Ok(Unit)
        }
        val le = ByteBuffer.wrap(pkt.payload).order(ByteOrder.LITTLE_ENDIAN).int
        val be = ByteBuffer.wrap(pkt.payload).order(ByteOrder.BIG_ENDIAN).int
        val unsignedLe = le.toLong() and 0xFFFFFFFFL
        return when {
            le == STATUS_OK -> MtkResult.Ok(Unit)
            le == STATUS_PRELOADER_PATCHED -> MtkResult.Err(MtkError.PreloaderPatched0x1d18(atStage = stage))
            unsignedLe == STATUS_ANTI_ROLLBACK -> MtkResult.Err(MtkError.AntiRollback0xc0020053(atStage = stage))
            else -> {
                val desc = MtkErrorCatalog.describe(unsignedLe)
                val reason = if (desc.known) {
                    "XFlash ${desc.name}: ${desc.description} (LE=${le.toHex32()}, BE=${be.toHex32()})"
                } else {
                    "XFlash error (LE=${le.toHex32()}, BE=${be.toHex32()}) — ${desc.description}"
                }
                MtkResult.Err(
                    MtkError.ProtocolError(
                        atStage = stage,
                        statusCode = unsignedLe,
                        reason = reason
                    )
                )
            }
        }
    }
}
