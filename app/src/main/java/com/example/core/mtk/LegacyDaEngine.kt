package com.example.core.mtk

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
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Importable command map for older pre-XFlash MediaTek Legacy DA binaries (`legacy_da_map.json`).
 * Zero unverified opcodes or ACK constants are hardcoded — every field defaults to `null` (UNSET).
 */
data class LegacyDaCommandMap(
    val ackByte: Int? = null,
    val nackByte: Int? = null,
    val syncCmd: Int? = null,
    val readInfoCmd: Int? = null,
    val sendEmiCmd: Int? = null,
    val readMemCmd: Int? = null,
    val writeMemCmd: Int? = null,
    val formatCmd: Int? = null,
    val finishCmd: Int? = null,
    val rebootCmd: Int? = null,
    val sectorSizeBytes: Int = 512,
    val chunkSizeBytes: Int = 65536,
    val label: String = "UNSET (import legacy_da_map.json)"
) {
    fun missingCommands(): List<String> = buildList {
        if (ackByte == null) add("ACK_BYTE")
        if (syncCmd == null) add("SYNC_CMD")
        if (readInfoCmd == null) add("READ_INFO_CMD")
        if (sendEmiCmd == null) add("SEND_EMI_CMD")
        if (readMemCmd == null) add("READ_MEM_CMD")
        if (writeMemCmd == null) add("WRITE_MEM_CMD")
        if (formatCmd == null) add("FORMAT_CMD")
        if (finishCmd == null) add("FINISH_CMD")
    }

    fun isReady(): Boolean = missingCommands().isEmpty()

    companion object {
        const val FILE_NAME = "legacy_da_map.json"
        const val MAX_JSON_BYTES = 1024 * 1024

        fun parseJson(jsonText: String): Result<LegacyDaCommandMap> = runCatching {
            require(jsonText.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) {
                "legacy_da_map.json exceeds 1 MiB safety limit."
            }
            val root = JSONObject(jsonText)
            val cmds = root.optJSONObject("commands") ?: root
            LegacyDaCommandMap(
                ackByte = parseOptByte(root, "ackByte") ?: parseOptByte(cmds, "ACK_BYTE"),
                nackByte = parseOptByte(root, "nackByte") ?: parseOptByte(cmds, "NACK_BYTE"),
                syncCmd = parseOptByte(cmds, "SYNC_CMD") ?: parseOptByte(root, "syncCmd"),
                readInfoCmd = parseOptByte(cmds, "READ_INFO_CMD") ?: parseOptByte(root, "readInfoCmd"),
                sendEmiCmd = parseOptByte(cmds, "SEND_EMI_CMD") ?: parseOptByte(root, "sendEmiCmd"),
                readMemCmd = parseOptByte(cmds, "READ_MEM_CMD") ?: parseOptByte(root, "readMemCmd"),
                writeMemCmd = parseOptByte(cmds, "WRITE_MEM_CMD") ?: parseOptByte(root, "writeMemCmd"),
                formatCmd = parseOptByte(cmds, "FORMAT_CMD") ?: parseOptByte(root, "formatCmd"),
                finishCmd = parseOptByte(cmds, "FINISH_CMD") ?: parseOptByte(root, "finishCmd"),
                rebootCmd = parseOptByte(cmds, "REBOOT_CMD") ?: parseOptByte(root, "rebootCmd"),
                sectorSizeBytes = root.optInt("sectorSizeBytes", 512).coerceIn(512, 4096),
                chunkSizeBytes = root.optInt("chunkSizeBytes", 65536).coerceIn(512, 1024 * 1024),
                label = root.optString("label", "Imported Legacy DA Map")
            )
        }

        fun templateJson(): String = JSONObject()
            .put("schema", "mtkrescue-legacy-da-v1")
            .put("label", "Custom Legacy MTK DA Map")
            .put("ackByte", JSONObject.NULL)
            .put("nackByte", JSONObject.NULL)
            .put("sectorSizeBytes", 512)
            .put("chunkSizeBytes", 65536)
            .put(
                "commands",
                JSONObject()
                    .put("SYNC_CMD", JSONObject.NULL)
                    .put("READ_INFO_CMD", JSONObject.NULL)
                    .put("SEND_EMI_CMD", JSONObject.NULL)
                    .put("READ_MEM_CMD", JSONObject.NULL)
                    .put("WRITE_MEM_CMD", JSONObject.NULL)
                    .put("FORMAT_CMD", JSONObject.NULL)
                    .put("FINISH_CMD", JSONObject.NULL)
                    .put("REBOOT_CMD", JSONObject.NULL)
            ).toString(2)

        private fun parseOptByte(obj: JSONObject, key: String): Int? {
            if (!obj.has(key) || obj.isNull(key)) return null
            val raw = obj.opt(key) ?: return null
            val parsed = when (raw) {
                is Number -> raw.toInt()
                is String -> {
                    val clean = raw.trim()
                    if (clean.isEmpty()) return null
                    if (clean.startsWith("0x", true)) clean.substring(2).toInt(16) else clean.toInt()
                }
                else -> return null
            }
            return parsed and 0xFF
        }
    }
}

/**
 * 3rd `MtkDaSession` backend for pre-XFlash MediaTek Legacy DA devices.
 * Strictly schema-driven: refuses to transmit any command byte unless defined in `legacy_da_map.json`.
 */
class LegacyDaEngine(
    private val usb: UsbTransport,
    private val logger: EventLogger,
    private val mapProvider: () -> LegacyDaCommandMap
) : MtkDaSession {

    override val protocolType: DaProtocolType = DaProtocolType.LEGACY_MTK

    override val capabilities: DaSessionCapabilities
        get() {
            val map = mapProvider()
            val hasAck = map.ackByte != null
            return DaSessionCapabilities(
                protocolType = DaProtocolType.LEGACY_MTK,
                missingCommands = map.missingCommands(),
                supportsRead = hasAck && map.readMemCmd != null,
                supportsWrite = hasAck && map.writeMemCmd != null,
                supportsErase = hasAck && map.formatCmd != null,
                supportsBootTo = false,
                supportsSla = false,
                supportsEmiInit = hasAck && map.sendEmiCmd != null
            )
        }

    override suspend fun sync(token: CancellationToken): MtkResult<Unit> {
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.syncCmd == null) add("SYNC_CMD")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_SYNC"))
        return sendSingleOpcodeAndCheckAck(map.syncCmd!!, map.ackByte!!, map.nackByte, "LEGACY_SYNC", token)
    }

    override suspend fun sendEmi(emiBytes: ByteArray, token: CancellationToken): MtkResult<Unit> {
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.sendEmiCmd == null) add("SEND_EMI_CMD")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_EMI"))
        return try {
            val hdr = ByteBuffer.allocate(5).order(ByteOrder.BIG_ENDIAN)
                .put(map.sendEmiCmd!!.toByte()).putInt(emiBytes.size).array()
            usb.bulkWriteChunked(hdr, token = token)
            val ack = readByteAck(map.ackByte!!, map.nackByte, "LEGACY_EMI", token)
            if (ack is MtkResult.Err) return ack
            usb.bulkWriteChunked(emiBytes, chunkSize = map.chunkSizeBytes, token = token)
            readByteAck(map.ackByte, map.nackByte, "LEGACY_EMI_DONE", token)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            MtkResult.Err(MtkError.UsbIoError("LEGACY_EMI", e.message ?: "Legacy EMI transfer failed."))
        }
    }

    override suspend fun queryDeviceInfo(token: CancellationToken): MtkResult<DaDeviceStorageInfo> {
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.readInfoCmd == null) add("READ_INFO_CMD")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_INFO"))
        val ackRes = sendSingleOpcodeAndCheckAck(map.readInfoCmd!!, map.ackByte!!, map.nackByte, "LEGACY_INFO", token)
        if (ackRes is MtkResult.Err) return ackRes
        return try {
            val raw = usb.bulkReadExact(64, timeoutMs = 3_000, token = token)
            val info = MtkStorageInfo(kind = MtkStorageKind.UNKNOWN, blockSizeBytes = map.sectorSizeBytes.toLong(), rawPayloadBytes = raw.size)
            MtkResult.Ok(
                DaDeviceStorageInfo(
                    storageType = "Legacy MTK (${raw.size}B report)",
                    sectorSizeBytes = map.sectorSizeBytes.toLong(),
                    daVersion = "Legacy DA",
                    rawSummary = info.formatSummary(),
                    storageInfo = info
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            MtkResult.Err(MtkError.UsbIoError("LEGACY_INFO", e.message ?: "Legacy info read failed."))
        }
    }

    override suspend fun readPartition(
        partition: String,
        outputFile: File,
        expectedBytes: Long,
        token: CancellationToken,
        onProgress: (TransferProgressSnapshot) -> Unit
    ): MtkResult<Long> = withContext(Dispatchers.IO) {
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.readMemCmd == null) add("READ_MEM_CMD")
        }
        if (missing.isNotEmpty()) return@withContext MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_READ"))

        val jobId = "legacy_read_$partition"
        val title = "Legacy DA Read: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Reading partition", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(expectedBytes.coerceAtLeast(0L), phase = "Reading $partition")
        var total = 0L
        try {
            val startRes = sendSingleOpcodeAndCheckAck(map.readMemCmd!!, map.ackByte!!, map.nackByte, "LEGACY_READ", token)
            if (startRes is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, startRes.error.title)
                return@withContext startRes
            }
            val chunk = ByteArray(map.chunkSizeBytes)
            BufferedOutputStream(FileOutputStream(outputFile), map.chunkSizeBytes).use { out ->
                while (expectedBytes <= 0L || total < expectedBytes) {
                    token.throwIfCancelled()
                    val want = if (expectedBytes > 0L) minOf(chunk.size.toLong(), expectedBytes - total).toInt() else chunk.size
                    val got = usb.bulkReadExact(want, timeoutMs = 4_000, token = token)
                    if (got.isEmpty()) break
                    out.write(got)
                    total += got.size
                    val snap = tracker.update(total)
                    onProgress(snap)
                    JobForegroundRegistry.current.onJobProgress(jobId, title, snap.phase, snap.bytesDone, snap.totalBytes, snap.speedMBps, snap.etaSeconds)
                    if (expectedBytes > 0L && total >= expectedBytes) break
                }
                out.flush()
            }
            JobForegroundRegistry.current.onJobFinished(jobId, title, true, "Read $total bytes")
            MtkResult.Ok(total)
        } catch (ce: CancellationException) {
            runCatching { outputFile.delete() }
            JobForegroundRegistry.current.onJobCancelled(jobId, title)
            throw ce
        } catch (e: IOException) {
            runCatching { outputFile.delete() }
            val err = MtkError.UsbIoError("LEGACY_READ", e.message ?: "Legacy DA read failed.")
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
        if (DaSafetyGuard.isProtected(partition)) {
            logger.warn("LEGACY_DA", "Protected partition write requested for '$partition' — ensure explicit typed confirmation was completed.")
        }
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.writeMemCmd == null) add("WRITE_MEM_CMD")
        }
        if (missing.isNotEmpty()) return@withContext MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_WRITE"))

        val jobId = "legacy_write_$partition"
        val title = "Legacy DA Write: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Writing ${inputBytes}B", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(inputBytes, phase = "Writing $partition")
        var sent = 0L
        try {
            val startRes = sendSingleOpcodeAndCheckAck(map.writeMemCmd!!, map.ackByte!!, map.nackByte, "LEGACY_WRITE", token)
            if (startRes is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, startRes.error.title)
                return@withContext startRes
            }
            val buf = ByteArray(map.chunkSizeBytes)
            BufferedInputStream(FileInputStream(inputFile), map.chunkSizeBytes).use { inp ->
                while (true) {
                    token.throwIfCancelled()
                    val n = inp.read(buf)
                    if (n < 0) break
                    val slice = if (n == buf.size) buf else buf.copyOf(n)
                    usb.bulkWriteChunked(slice, chunkSize = map.chunkSizeBytes, token = token)
                    sent += n.toLong()
                    val snap = tracker.update(sent)
                    onProgress(snap)
                    JobForegroundRegistry.current.onJobProgress(jobId, title, snap.phase, snap.bytesDone, snap.totalBytes, snap.speedMBps, snap.etaSeconds)
                }
            }
            val done = readByteAck(map.ackByte, map.nackByte, "LEGACY_WRITE_DONE", token)
            JobForegroundRegistry.current.onJobFinished(jobId, title, done is MtkResult.Ok, if (done is MtkResult.Ok) "Wrote $sent bytes" else (done as MtkResult.Err).error.title)
            done
        } catch (ce: CancellationException) {
            JobForegroundRegistry.current.onJobCancelled(jobId, title)
            throw ce
        } catch (e: IOException) {
            val err = MtkError.UsbIoError("LEGACY_WRITE", e.message ?: "Legacy DA write failed.")
            JobForegroundRegistry.current.onJobFinished(jobId, title, false, err.title)
            MtkResult.Err(err)
        }
    }

    override suspend fun erasePartition(partition: String, token: CancellationToken): MtkResult<Unit> {
        val map = mapProvider()
        val missing = buildList {
            if (map.ackByte == null) add("ACK_BYTE")
            if (map.formatCmd == null) add("FORMAT_CMD")
        }
        if (missing.isNotEmpty()) return MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", missing, "LEGACY_ERASE"))
        return sendSingleOpcodeAndCheckAck(map.formatCmd!!, map.ackByte!!, map.nackByte, "LEGACY_ERASE", token)
    }

    override suspend fun readBootControl(token: CancellationToken): MtkResult<String> =
        MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", listOf("BOOT_CONTROL_UNSUPPORTED"), "LEGACY_BOOTCTRL"))

    override suspend fun rebootOrShutdown(reboot: Boolean, token: CancellationToken): MtkResult<Unit> {
        val map = mapProvider()
        val op = if (reboot) map.rebootCmd else map.finishCmd
        val key = if (reboot) "REBOOT_CMD" else "FINISH_CMD"
        if (map.ackByte == null || op == null) {
            return MtkResult.Err(MtkError.SchemaIncomplete("Legacy DA", listOfNotNull(if (map.ackByte == null) "ACK_BYTE" else null, if (op == null) key else null), "LEGACY_FINISH"))
        }
        return sendSingleOpcodeAndCheckAck(op, map.ackByte, map.nackByte, "LEGACY_FINISH", token)
    }

    override suspend fun closeSession() = Unit

    private fun sendSingleOpcodeAndCheckAck(
        opcode: Int,
        ackByte: Int,
        nackByte: Int?,
        stage: String,
        token: CancellationToken
    ): MtkResult<Unit> = try {
        logger.tx("LEGACY_DA", "$stage TX op=0x%02X".format(opcode and 0xFF))
        usb.bulkWriteChunked(byteArrayOf((opcode and 0xFF).toByte()), token = token)
        readByteAck(ackByte, nackByte, stage, token)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: IOException) {
        MtkResult.Err(MtkError.UsbIoError(stage, e.message ?: "Legacy DA transport error."))
    }

    private fun readByteAck(ackByte: Int, nackByte: Int?, stage: String, token: CancellationToken): MtkResult<Unit> {
        val rx = usb.bulkReadExact(1, timeoutMs = 3_000, token = token)[0].toInt() and 0xFF
        val expected = ackByte and 0xFF
        if (rx == expected) return MtkResult.Ok(Unit)
        val desc = MtkErrorCatalog.describe(rx.toLong())
        val note = if (nackByte != null && rx == (nackByte and 0xFF)) "NACK" else desc.name
        return MtkResult.Err(
            MtkError.ProtocolError(
                atStage = stage,
                statusCode = rx.toLong(),
                reason = "Legacy DA unexpected response 0x%02X (expected ACK 0x%02X, %s — %s)".format(rx, expected, note, rx.toHex32())
            )
        )
    }
}
