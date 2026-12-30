package com.example.core.mtk

import android.os.StatFs
import android.util.Xml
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
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class XmlV6Response(
    val status: String = "",
    val message: String = "",
    val error: String = "",
    val value: String = "",
    val properties: Map<String, String> = emptyMap(),
    val rawXml: String = ""
) {
    val isSuccess: Boolean
        get() = error.isBlank() && (
            status.equals("OK", ignoreCase = true) ||
                status.equals("SUCCESS", ignoreCase = true) ||
                status.equals("0x0", ignoreCase = true) ||
                status == "0"
            )
}

/**
 * Pure-Kotlin MTK DA V6 XML protocol engine using Android's built-in `XmlPullParser`.
 * DTD processing and external entity expansion are explicitly disabled, and all XML
 * responses are capped at 1 MiB to guarantee memory safety.
 */
class XmlV6Engine(
    private val usb: UsbTransport,
    private val logger: EventLogger,
    private val schemaProvider: () -> XmlV6Schema
) : MtkDaSession {

    companion object {
        const val MAX_XML_BYTES = 1024 * 1024
        const val STREAM_CHUNK_BYTES = 64 * 1024
        private const val HEADER_BYTES = 12
    }

    override val protocolType: DaProtocolType = DaProtocolType.V6_XML

    override val capabilities: DaSessionCapabilities
        get() {
            val schema = schemaProvider()
            val hasTypes = schema.dataTypeProtocol != null && schema.dataTypeData != null
            return DaSessionCapabilities(
                protocolType = DaProtocolType.V6_XML,
                missingCommands = schema.missingCommands(),
                supportsRead = hasTypes && schema.templateFor("readPartition") != null,
                supportsWrite = hasTypes && schema.templateFor("writePartition") != null,
                supportsErase = hasTypes && schema.templateFor("erasePartition") != null,
                supportsBootTo = hasTypes && schema.templateFor("bootTo") != null,
                supportsSla = hasTypes && schema.templateFor("slaStart") != null && schema.templateFor("slaResponse") != null,
                supportsEmiInit = hasTypes && schema.templateFor("setEmi") != null
            )
        }

    override suspend fun sync(token: CancellationToken): MtkResult<Unit> =
        when (val r = sendXmlCommand("notifyInitHw", emptyMap(), "XML_INIT_HW", token)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> verifyXmlOk(r.value, "XML_INIT_HW")
        }

    override suspend fun sendEmi(emiBytes: ByteArray, token: CancellationToken): MtkResult<Unit> {
        val schema = schemaProvider()
        val dataType = schema.dataTypeData ?: return MtkResult.Err(
            MtkError.SchemaIncomplete("V6 XML", listOf("DATA_TYPE_DATA"), "XML_EMI")
        )
        val r = sendXmlCommand("setEmi", mapOf("size" to emiBytes.size.toString()), "XML_EMI", token)
        if (r is MtkResult.Err) return r
        val ok = verifyXmlOk((r as MtkResult.Ok).value, "XML_EMI")
        if (ok is MtkResult.Err) return ok
        return try {
            usb.bulkWriteChunked(encodeFrame(schema.magic, dataType, emiBytes), token = token)
            val rx = readXmlResponse(schema.magic, "XML_EMI_ACK", token)
            when (rx) {
                is MtkResult.Err -> rx
                is MtkResult.Ok -> verifyXmlOk(rx.value, "XML_EMI_ACK")
            }
        } catch (e: IOException) {
            MtkResult.Err(MtkError.UsbIoError("XML_EMI", e.message ?: "EMI stream failed."))
        }
    }

    override suspend fun queryDeviceInfo(token: CancellationToken): MtkResult<DaDeviceStorageInfo> {
        val r = sendXmlCommand("getHwInfo", emptyMap(), "XML_HW_INFO", token)
        if (r is MtkResult.Err) return r
        val resp = (r as MtkResult.Ok).value
        val ok = verifyXmlOk(resp, "XML_HW_INFO")
        if (ok is MtkResult.Err) return ok
        val props = resp.properties
        return MtkResult.Ok(
            DaDeviceStorageInfo(
                storageType = props["storage_type"] ?: props["storage"] ?: "V6 XML",
                sectorSizeBytes = props["sector_size"]?.toLongOrNull() ?: 0L,
                totalCapacityBytes = props["total_size"]?.toLongOrNull() ?: 0L,
                packetLengthBytes = props["packet_length"]?.toLongOrNull() ?: 0L,
                ramSizeBytes = props["ram_size"]?.toLongOrNull() ?: 0L,
                daVersion = props["da_version"] ?: "V6 XML",
                chipIdHex = props["chip_id"] ?: "",
                rawSummary = resp.message.ifBlank { resp.value.ifBlank { resp.properties.entries.joinToString(", ") { "${it.key}=${it.value}" } } }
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
        val schema = schemaProvider()
        val dataType = schema.dataTypeData ?: return@withContext MtkResult.Err(
            MtkError.SchemaIncomplete("V6 XML", listOf("DATA_TYPE_DATA"), "XML_READ")
        )
        val parentDir = outputFile.parentFile ?: outputFile
        if (expectedBytes > 0L) {
            val freeBytes = runCatching { StatFs(parentDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
            if (freeBytes < expectedBytes + 16L * 1024L * 1024L) {
                return@withContext MtkResult.Err(
                    MtkError.UsbIoError("XML_READ", "Insufficient storage for readback ($expectedBytes bytes needed, $freeBytes free).")
                )
            }
        }
        val jobId = "xml_read_$partition"
        val title = "DA V6 Read: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Reading partition", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(expectedBytes.coerceAtLeast(0L), phase = "Reading $partition")
        var totalRead = 0L

        try {
            val start = sendXmlCommand("readPartition", mapOf("partition" to partition.trim()), "XML_READ", token)
            if (start is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, start.error.title)
                return@withContext start
            }
            val ok = verifyXmlOk((start as MtkResult.Ok).value, "XML_READ")
            if (ok is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, ok.error.title)
                return@withContext ok
            }
            BufferedOutputStream(FileOutputStream(outputFile), STREAM_CHUNK_BYTES).use { out ->
                while (expectedBytes <= 0L || totalRead < expectedBytes) {
                    token.throwIfCancelled()
                    val frame = readRawFrame(schema.magic, "XML_READ", token)
                    if (frame.first != dataType) break
                    if (frame.second.isEmpty()) break
                    out.write(frame.second)
                    totalRead += frame.second.size.toLong()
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
            val err = if (usb.isDetached || !usb.isOpen) MtkError.UsbDisconnected("XML_READ", e.message ?: "USB link dropped.")
            else MtkError.UsbIoError("XML_READ", e.message ?: "DA V6 read failed.")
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
        val schema = schemaProvider()
        val dataType = schema.dataTypeData ?: return@withContext MtkResult.Err(
            MtkError.SchemaIncomplete("V6 XML", listOf("DATA_TYPE_DATA"), "XML_WRITE")
        )
        val jobId = "xml_write_$partition"
        val title = "DA V6 Write: $partition"
        JobForegroundRegistry.current.onJobStarted(jobId, title, "Streaming ${inputBytes}B", isUsbJob = true, onCancel = { token.cancel() })
        val tracker = TransferProgressTracker(inputBytes, phase = "Writing $partition")
        var sent = 0L

        try {
            val start = sendXmlCommand(
                "writePartition",
                mapOf("partition" to partition.trim(), "size" to inputBytes.toString()),
                "XML_WRITE",
                token
            )
            if (start is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, start.error.title)
                return@withContext start
            }
            val ok = verifyXmlOk((start as MtkResult.Ok).value, "XML_WRITE")
            if (ok is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, ok.error.title)
                return@withContext ok
            }
            val buf = ByteArray(STREAM_CHUNK_BYTES)
            BufferedInputStream(FileInputStream(inputFile), STREAM_CHUNK_BYTES).use { inp ->
                while (true) {
                    token.throwIfCancelled()
                    val n = inp.read(buf)
                    if (n < 0) break
                    val chunk = if (n == buf.size) buf else buf.copyOf(n)
                    usb.bulkWriteChunked(encodeFrame(schema.magic, dataType, chunk), chunkSize = STREAM_CHUNK_BYTES, token = token)
                    sent += n.toLong()
                    val snap = tracker.update(sent)
                    onProgress(snap)
                    JobForegroundRegistry.current.onJobProgress(jobId, title, snap.phase, snap.bytesDone, snap.totalBytes, snap.speedMBps, snap.etaSeconds)
                }
            }
            val ack = readXmlResponse(schema.magic, "XML_WRITE_ACK", token)
            if (ack is MtkResult.Err) {
                JobForegroundRegistry.current.onJobFinished(jobId, title, false, ack.error.title)
                return@withContext ack
            }
            val finalOk = verifyXmlOk((ack as MtkResult.Ok).value, "XML_WRITE_ACK")
            JobForegroundRegistry.current.onJobFinished(jobId, title, finalOk is MtkResult.Ok, if (finalOk is MtkResult.Ok) "Wrote $sent bytes" else (finalOk as MtkResult.Err).error.title)
            finalOk
        } catch (ce: CancellationException) {
            JobForegroundRegistry.current.onJobCancelled(jobId, title)
            throw ce
        } catch (e: IOException) {
            val err = if (usb.isDetached || !usb.isOpen) MtkError.UsbDisconnected("XML_WRITE", e.message ?: "USB link dropped.")
            else MtkError.UsbIoError("XML_WRITE", e.message ?: "DA V6 write failed.")
            JobForegroundRegistry.current.onJobFinished(jobId, title, false, err.title)
            MtkResult.Err(err)
        }
    }

    override suspend fun erasePartition(partition: String, token: CancellationToken): MtkResult<Unit> =
        when (val r = sendXmlCommand("erasePartition", mapOf("partition" to partition.trim()), "XML_ERASE", token)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> verifyXmlOk(r.value, "XML_ERASE")
        }

    override suspend fun readBootControl(token: CancellationToken): MtkResult<String> =
        when (val r = sendXmlCommand("getSysProperty", mapOf("key" to "boot_slot"), "XML_BOOTCTRL", token)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> MtkResult.Ok(r.value.value.ifBlank { r.value.message.ifBlank { "OK" } })
        }

    override suspend fun rebootOrShutdown(reboot: Boolean, token: CancellationToken): MtkResult<Unit> {
        val key = if (reboot) "reboot" else "shutdown"
        val stage = if (reboot) "XML_REBOOT" else "XML_SHUTDOWN"
        return when (val r = sendXmlCommand(key, emptyMap(), stage, token)) {
            is MtkResult.Err -> r
            is MtkResult.Ok -> verifyXmlOk(r.value, stage)
        }
    }

    override suspend fun closeSession() = Unit

    suspend fun sendXmlCommand(
        commandKey: String,
        params: Map<String, String>,
        stage: String,
        token: CancellationToken
    ): MtkResult<XmlV6Response> = withContext(Dispatchers.IO) {
        val schema = schemaProvider()
        val protoType = schema.dataTypeProtocol
        val template = schema.templateFor(commandKey)
        val missing = buildList {
            if (protoType == null) add("DATA_TYPE_PROTOCOL")
            if (template == null) add(commandKey)
        }
        if (missing.isNotEmpty()) {
            return@withContext MtkResult.Err(MtkError.SchemaIncomplete("V6 XML", missing, stage))
        }
        val rendered = XmlV6Schema.renderTemplate(template!!, params)
        val xmlBytes = (rendered + "\u0000").toByteArray(Charsets.UTF_8)
        if (xmlBytes.size > MAX_XML_BYTES) {
            return@withContext MtkResult.Err(MtkError.XmlProtocolError(stage, "Outgoing XML exceeds 1 MiB safety limit."))
        }
        try {
            logger.tx("XML_V6", "TX XML [$commandKey]: ${rendered.take(280)}")
            usb.bulkWriteChunked(encodeFrame(schema.magic, protoType!!, xmlBytes), token = token)
            readXmlResponse(schema.magic, stage, token)
        } catch (ce: CancellationException) {
            logger.cancel("XML_V6", "Stage=$stage aborted")
            throw ce
        } catch (e: IOException) {
            val err = if (usb.isDetached || !usb.isOpen) MtkError.UsbDisconnected(stage, e.message ?: "USB detached.")
            else MtkError.UsbIoError(stage, e.message ?: "XML V6 transport error.")
            MtkResult.Err(err)
        }
    }

    private fun readXmlResponse(magic: Int, stage: String, token: CancellationToken): MtkResult<XmlV6Response> {
        val (_, payload) = readRawFrame(magic, stage, token)
        if (payload.size > MAX_XML_BYTES) {
            return MtkResult.Err(MtkError.XmlProtocolError(stage, "RX XML payload exceeded 1 MiB safety cap."))
        }
        val text = payload.toString(Charsets.UTF_8).trimEnd('\u0000').trim()
        logger.rx("XML_V6", "RX XML: ${text.take(280)}")
        return parseXmlResponseSafe(text, stage)
    }

    private fun readRawFrame(magic: Int, stage: String, token: CancellationToken): Pair<Int, ByteArray> {
        val hdr = usb.bulkReadExact(HEADER_BYTES, timeoutMs = 4_000, token = token)
        val hb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val rxMagic = hb.int
        val rxType = hb.int
        val rxLen = hb.int
        if (rxMagic != magic) {
            throw IOException("XML V6 magic mismatch at $stage: got ${rxMagic.toHex32()}, expected ${magic.toHex32()}.")
        }
        if (rxLen < 0 || rxLen > MAX_XML_BYTES * 2) {
            throw IOException("Invalid XML V6 frame length ($rxLen) at $stage.")
        }
        val body = if (rxLen > 0) usb.bulkReadExact(rxLen, timeoutMs = 5_000, token = token) else ByteArray(0)
        return rxType to body
    }

    private fun encodeFrame(magic: Int, dataType: Int, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(magic).putInt(dataType).putInt(payload.size).put(payload).array()

    private fun verifyXmlOk(resp: XmlV6Response, stage: String): MtkResult<Unit> =
        if (resp.isSuccess) MtkResult.Ok(Unit)
        else MtkResult.Err(
            MtkError.XmlProtocolError(
                stage,
                listOfNotNull(
                    resp.status.takeIf { it.isNotBlank() }?.let { "status=$it" },
                    resp.error.takeIf { it.isNotBlank() }?.let { "err=$it" },
                    resp.message.takeIf { it.isNotBlank() }?.let { "msg=$it" }
                ).joinToString(" | ").ifBlank { "Device returned non-OK XML response." }
            )
        )

    /**
     * Parses XML safely using built-in `XmlPullParser` with DTD & external entity processing disabled.
     */
    fun parseXmlResponseSafe(xmlText: String, stage: String): MtkResult<XmlV6Response> {
        if (xmlText.contains("<!DOCTYPE", ignoreCase = true) || xmlText.contains("<!ENTITY", ignoreCase = true)) {
            return MtkResult.Err(MtkError.XmlProtocolError(stage, "Rejected XML containing disallowed DTD/ENTITY declarations."))
        }
        return try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            parser.setInput(StringReader(xmlText))

            var status = ""
            var message = ""
            var error = ""
            var value = ""
            val props = linkedMapOf<String, String>()
            var currentTag = ""

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.orEmpty().lowercase(Locale.US)
                        val keyAttr = parser.getAttributeValue(null, "name") ?: parser.getAttributeValue(null, "key")
                        val valAttr = parser.getAttributeValue(null, "value")
                        if (!keyAttr.isNullOrBlank() && valAttr != null) {
                            props[keyAttr] = valAttr
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "status", "result", "ret" -> if (status.isEmpty()) status = txt
                                "message", "msg" -> if (message.isEmpty()) message = txt
                                "err", "error" -> if (error.isEmpty()) error = txt
                                "value", "val" -> if (value.isEmpty()) value = txt
                                else -> if (currentTag.isNotEmpty() && currentTag != "response" && currentTag != "da") {
                                    props.putIfAbsent(currentTag, txt)
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> currentTag = ""
                }
                event = parser.next()
            }
            MtkResult.Ok(XmlV6Response(status, message, error, value, props, xmlText))
        } catch (e: Exception) {
            MtkResult.Err(MtkError.XmlProtocolError(stage, "Malformed XML response: ${e.message ?: e::class.java.simpleName}"))
        }
    }
}
