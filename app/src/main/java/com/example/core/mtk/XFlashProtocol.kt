package com.example.core.mtk

import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.model.toHex32
import com.example.core.usb.UsbTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Editable XFlash V5 command & protocol map.
 * Only frame magic (`0xFEEEEEEF`) and `WRITE_DATA` (`0x010004`) are pre-populated as verified;
 * all unverified opcodes, data types, and sub-commands remain `null` (UNSET) until the user
 * imports a verified JSON map so zero unverified opcodes are ever transmitted blindly.
 */
data class XFlashCommandMap(
    val magic: Int = MAGIC_LE_VERIFIED,
    val protocolFlowDataType: Int? = null,
    val statusDataType: Int? = null,
    val writeData: Int = CMD_WRITE_DATA_VERIFIED,
    val sync: Int? = null,
    val readData: Int? = null,
    val format: Int? = null,
    val bootTo: Int? = null,
    val shutdown: Int? = null,
    val setupEnv: Int? = null,
    val setupHwInit: Int? = null,
    val sendEmi: Int? = null,
    val devCtrl: Int? = null,
    val writePartition: Int? = null,
    val formatPartition: Int? = null,
    val getExpireDate: Int? = null,
    val getChipId: Int? = null,
    val getRamInfo: Int? = null,
    val getStorageInfo: Int? = null,
    val getPacketLength: Int? = null,
    val setResetKey: Int? = null,
    val slaChallenge: Int? = null,
    val storageTypes: Map<String, Int> = emptyMap(),
    val devCtrlSubCmds: Map<String, Int> = emptyMap()
) {
    fun missingCommands(): List<String> {
        val missing = mutableListOf<String>()
        if (protocolFlowDataType == null) missing.add("DATA_TYPE_PROTOCOL_FLOW")
        if (statusDataType == null) missing.add("DATA_TYPE_STATUS")
        if (sync == null) missing.add("SYNC")
        if (readData == null) missing.add("READ_DATA")
        if (writePartition == null) missing.add("WRITE_PARTITION")
        if (format == null) missing.add("FORMAT")
        if (formatPartition == null) missing.add("FORMAT_PARTITION")
        if (bootTo == null) missing.add("BOOT_TO")
        if (shutdown == null) missing.add("SHUTDOWN")
        if (setupEnv == null) missing.add("SETUP_ENV")
        if (setupHwInit == null) missing.add("SETUP_HW_INIT")
        if (sendEmi == null) missing.add("SEND_EMI")
        if (devCtrl == null) missing.add("DEV_CTRL")
        if (getExpireDate == null) missing.add("GET_EXPIRE_DATE")
        if (getChipId == null) missing.add("GET_CHIP_ID")
        if (getRamInfo == null) missing.add("GET_RAM_INFO")
        if (getStorageInfo == null) missing.add("GET_STORAGE_INFO")
        if (getPacketLength == null) missing.add("GET_PACKET_LENGTH")
        if (setResetKey == null) missing.add("SET_RESET_KEY")
        if (slaChallenge == null) missing.add("SLA_CHALLENGE")
        return missing
    }

    fun configuredEntries(): List<Pair<String, String>> = listOf(
        "MAGIC" to magic.toHex32(),
        "DATA_TYPE_PROTOCOL_FLOW" to (protocolFlowDataType?.toHex32() ?: "UNSET"),
        "DATA_TYPE_STATUS" to (statusDataType?.toHex32() ?: "UNSET"),
        "WRITE_DATA" to writeData.toHex32(),
        "SYNC" to (sync?.toHex32() ?: "UNSET"),
        "READ_DATA" to (readData?.toHex32() ?: "UNSET"),
        "WRITE_PARTITION" to (writePartition?.toHex32() ?: "UNSET"),
        "FORMAT" to (format?.toHex32() ?: "UNSET"),
        "FORMAT_PARTITION" to (formatPartition?.toHex32() ?: "UNSET"),
        "BOOT_TO" to (bootTo?.toHex32() ?: "UNSET"),
        "SHUTDOWN" to (shutdown?.toHex32() ?: "UNSET"),
        "SETUP_ENV" to (setupEnv?.toHex32() ?: "UNSET"),
        "SETUP_HW_INIT" to (setupHwInit?.toHex32() ?: "UNSET"),
        "SEND_EMI" to (sendEmi?.toHex32() ?: "UNSET"),
        "DEV_CTRL" to (devCtrl?.toHex32() ?: "UNSET"),
        "GET_EXPIRE_DATE" to (getExpireDate?.toHex32() ?: "UNSET"),
        "GET_CHIP_ID" to (getChipId?.toHex32() ?: "UNSET"),
        "GET_RAM_INFO" to (getRamInfo?.toHex32() ?: "UNSET"),
        "GET_STORAGE_INFO" to (getStorageInfo?.toHex32() ?: "UNSET"),
        "GET_PACKET_LENGTH" to (getPacketLength?.toHex32() ?: "UNSET"),
        "SET_RESET_KEY" to (setResetKey?.toHex32() ?: "UNSET"),
        "SLA_CHALLENGE" to (slaChallenge?.toHex32() ?: "UNSET")
    )

    fun configuredCount(): Pair<Int, Int> {
        val entries = configuredEntries()
        return entries.count { it.second != "UNSET" } to entries.size
    }

    companion object {
        const val MAGIC_LE_VERIFIED: Int = 0xFEEEEEEF.toInt()
        const val CMD_WRITE_DATA_VERIFIED = 0x010004
        const val MAX_JSON_BYTES = 1024 * 1024
        const val UNSET_WARNING = "UNSET — import a verified XFlash V5 JSON map before sending this command."

        fun fromJson(json: String): Result<XFlashCommandMap> {
            return try {
                if (json.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
                    return Result.failure(IllegalArgumentException("XFlash JSON map exceeds 1 MiB safety cap."))
                }
                val obj = JSONObject(json)
                fun parseIntValue(raw: Any?): Int? = when (raw) {
                    is Number -> raw.toInt()
                    is String -> {
                        val s = raw.trim()
                        if (s.isEmpty() || s.equals("UNSET", ignoreCase = true)) null
                        else if (s.startsWith("0x", ignoreCase = true)) {
                            java.lang.Long.parseUnsignedLong(s.substring(2), 16).toInt()
                        } else {
                            s.toInt()
                        }
                    }
                    else -> null
                }

                fun optOpcode(container: JSONObject, key: String): Int? {
                    if (!container.has(key) || container.isNull(key)) return null
                    return parseIntValue(container.get(key))
                }

                fun optIntMap(key: String): Map<String, Int> {
                    val sub = obj.optJSONObject(key) ?: return emptyMap()
                    val out = linkedMapOf<String, Int>()
                    val it = sub.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val parsed = optOpcode(sub, k)
                        if (parsed != null) out[k] = parsed
                    }
                    return out
                }

                val dataTypesObj = obj.optJSONObject("DATA_TYPES")
                Result.success(
                    XFlashCommandMap(
                        magic = optOpcode(obj, "MAGIC") ?: MAGIC_LE_VERIFIED,
                        protocolFlowDataType = optOpcode(obj, "DATA_TYPE_PROTOCOL_FLOW")
                            ?: dataTypesObj?.let { optOpcode(it, "protocolFlow") },
                        statusDataType = optOpcode(obj, "DATA_TYPE_STATUS")
                            ?: dataTypesObj?.let { optOpcode(it, "status") },
                        writeData = optOpcode(obj, "WRITE_DATA") ?: CMD_WRITE_DATA_VERIFIED,
                        sync = optOpcode(obj, "SYNC"),
                        readData = optOpcode(obj, "READ_DATA"),
                        format = optOpcode(obj, "FORMAT"),
                        bootTo = optOpcode(obj, "BOOT_TO"),
                        shutdown = optOpcode(obj, "SHUTDOWN"),
                        setupEnv = optOpcode(obj, "SETUP_ENV"),
                        setupHwInit = optOpcode(obj, "SETUP_HW_INIT"),
                        sendEmi = optOpcode(obj, "SEND_EMI"),
                        devCtrl = optOpcode(obj, "DEV_CTRL"),
                        writePartition = optOpcode(obj, "WRITE_PARTITION"),
                        formatPartition = optOpcode(obj, "FORMAT_PARTITION"),
                        getExpireDate = optOpcode(obj, "GET_EXPIRE_DATE"),
                        getChipId = optOpcode(obj, "GET_CHIP_ID"),
                        getRamInfo = optOpcode(obj, "GET_RAM_INFO"),
                        getStorageInfo = optOpcode(obj, "GET_STORAGE_INFO"),
                        getPacketLength = optOpcode(obj, "GET_PACKET_LENGTH"),
                        setResetKey = optOpcode(obj, "SET_RESET_KEY"),
                        slaChallenge = optOpcode(obj, "SLA_CHALLENGE"),
                        storageTypes = optIntMap("STORAGE_TYPES"),
                        devCtrlSubCmds = optIntMap("DEV_CTRL_SUB_CMDS")
                    )
                )
            } catch (e: org.json.JSONException) {
                Result.failure(e)
            } catch (e: NumberFormatException) {
                Result.failure(e)
            } catch (e: IllegalArgumentException) {
                Result.failure(e)
            }
        }
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("MAGIC", magic.toHex32())
        obj.put("DATA_TYPE_PROTOCOL_FLOW", protocolFlowDataType?.toHex32() ?: JSONObject.NULL)
        obj.put("DATA_TYPE_STATUS", statusDataType?.toHex32() ?: JSONObject.NULL)
        obj.put("WRITE_DATA", writeData.toHex32())
        obj.put("SYNC", sync?.toHex32() ?: JSONObject.NULL)
        obj.put("READ_DATA", readData?.toHex32() ?: JSONObject.NULL)
        obj.put("WRITE_PARTITION", writePartition?.toHex32() ?: JSONObject.NULL)
        obj.put("FORMAT", format?.toHex32() ?: JSONObject.NULL)
        obj.put("FORMAT_PARTITION", formatPartition?.toHex32() ?: JSONObject.NULL)
        obj.put("BOOT_TO", bootTo?.toHex32() ?: JSONObject.NULL)
        obj.put("SHUTDOWN", shutdown?.toHex32() ?: JSONObject.NULL)
        obj.put("SETUP_ENV", setupEnv?.toHex32() ?: JSONObject.NULL)
        obj.put("SETUP_HW_INIT", setupHwInit?.toHex32() ?: JSONObject.NULL)
        obj.put("SEND_EMI", sendEmi?.toHex32() ?: JSONObject.NULL)
        obj.put("DEV_CTRL", devCtrl?.toHex32() ?: JSONObject.NULL)
        obj.put("GET_EXPIRE_DATE", getExpireDate?.toHex32() ?: JSONObject.NULL)
        obj.put("GET_CHIP_ID", getChipId?.toHex32() ?: JSONObject.NULL)
        obj.put("GET_RAM_INFO", getRamInfo?.toHex32() ?: JSONObject.NULL)
        obj.put("GET_STORAGE_INFO", getStorageInfo?.toHex32() ?: JSONObject.NULL)
        obj.put("GET_PACKET_LENGTH", getPacketLength?.toHex32() ?: JSONObject.NULL)
        obj.put("SET_RESET_KEY", setResetKey?.toHex32() ?: JSONObject.NULL)
        obj.put("SLA_CHALLENGE", slaChallenge?.toHex32() ?: JSONObject.NULL)
        if (storageTypes.isNotEmpty()) {
            val st = JSONObject()
            storageTypes.forEach { (k, v) -> st.put(k, v.toHex32()) }
            obj.put("STORAGE_TYPES", st)
        }
        if (devCtrlSubCmds.isNotEmpty()) {
            val dc = JSONObject()
            devCtrlSubCmds.forEach { (k, v) -> dc.put(k, v.toHex32()) }
            obj.put("DEV_CTRL_SUB_CMDS", dc)
        }
        return obj.toString(2)
    }
}

data class XFlashPacket(
    val magic: Int,
    val dataType: Int,
    val length: Int,
    val payload: ByteArray
)

/**
 * Framed XFlash protocol transport (little-endian magic 0xFEEEEEEF).
 */
class XFlashProtocol(
    private val usb: UsbTransport,
    private val logger: EventLogger
) {
    companion object {
        const val MAGIC_LE: Int = XFlashCommandMap.MAGIC_LE_VERIFIED
        const val DATA_TYPE_PROTOCOL_FLOW = 1
        const val DATA_TYPE_MESSAGE = 2
        const val HEADER_BYTES = 12
        const val MAX_PACKET_BYTES = 16 * 1024 * 1024
        const val CMD_WRITE_DATA = XFlashCommandMap.CMD_WRITE_DATA_VERIFIED
    }

    fun encodeFrame(dataType: Int, payload: ByteArray, magic: Int = MAGIC_LE): ByteArray {
        val buf = ByteBuffer.allocate(HEADER_BYTES + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(magic)
        buf.putInt(dataType)
        buf.putInt(payload.size)
        buf.put(payload)
        return buf.array()
    }

    suspend fun sendCommand(
        opcode: Int?,
        commandName: String,
        payload: ByteArray = ByteArray(0),
        dataType: Int = DATA_TYPE_PROTOCOL_FLOW,
        token: CancellationToken,
        magic: Int = MAGIC_LE
    ): MtkResult<XFlashPacket> = withContext(Dispatchers.IO) {
        val stage = "XFLASH_$commandName"
        if (opcode == null) {
            return@withContext MtkResult.Err(
                MtkError.SchemaIncomplete(
                    protocol = "V5 XFlash",
                    missingKeys = listOf(commandName),
                    atStage = stage
                )
            )
        }
        try {
            val cmdBody = ByteBuffer.allocate(4 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(opcode)
                .put(payload)
                .array()
            val frame = encodeFrame(dataType, cmdBody, magic = magic)
            logger.tx("XFLASH", "TX $commandName (${opcode.toHex32()}) frame=${frame.size}B")
            usb.bulkWriteChunked(frame, token = token)

            val rxHeader = usb.bulkReadExact(HEADER_BYTES, timeoutMs = 4_000, token = token)
            val hb = ByteBuffer.wrap(rxHeader).order(ByteOrder.LITTLE_ENDIAN)
            val rxMagic = hb.int
            val rxType = hb.int
            val rxLen = hb.int
            if (rxMagic != magic) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(
                        atStage = stage,
                        reason = "XFlash magic mismatch: got ${rxMagic.toHex32()}, expected ${magic.toHex32()}."
                    )
                )
            }
            if (rxLen < 0 || rxLen > MAX_PACKET_BYTES) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(atStage = stage, reason = "Invalid XFlash response length: $rxLen")
                )
            }
            val rxPayload = if (rxLen > 0) {
                usb.bulkReadExact(rxLen, timeoutMs = 5_000, token = token)
            } else {
                ByteArray(0)
            }
            logger.rx("XFLASH", "RX type=$rxType len=$rxLen")
            MtkResult.Ok(XFlashPacket(rxMagic, rxType, rxLen, rxPayload))
        } catch (ce: CancellationException) {
            logger.cancel("XFLASH", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen || usb.isDetached) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during XFlash.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "XFlash USB error.")
            }
            logger.error("XFLASH", err.detail, code = err.code)
            MtkResult.Err(err)
        }
    }

    /**
     * Uploads a user-supplied binary to the requested SRAM load address via standard SEND_DA.
     * Never fabricates or embeds exploit shellcode.
     */
    suspend fun uploadBromPayload(
        mtk: MtkProtocol,
        targetAddress: Long,
        payloadBytes: ByteArray,
        token: CancellationToken,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): MtkResult<Int> {
        logger.info(
            "DA_BIN",
            "Uploading user-supplied binary (${payloadBytes.size}B) to ${targetAddress.toHex32()} via SEND_DA."
        )
        return mtk.sendDa(
            loadAddress = targetAddress,
            payload = payloadBytes,
            sigLen = 0,
            token = token,
            onProgress = onProgress
        )
    }
}
