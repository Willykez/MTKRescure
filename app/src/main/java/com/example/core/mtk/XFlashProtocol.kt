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
 * Editable XFlash command map.
 * Only CMD_WRITE_DATA (0x010004) is pre-populated as verified;
 * unverified opcodes remain null (UNSET) until the user imports a verified map
 * from mtkclient's xflash_lib.py so zero wrong opcodes are ever transmitted blindly.
 */
data class XFlashCommandMap(
    val writeData: Int = CMD_WRITE_DATA_VERIFIED,
    val sync: Int? = null,
    val readData: Int? = null,
    val format: Int? = null,
    val bootTo: Int? = null,
    val shutdown: Int? = null
) {
    companion object {
        const val CMD_WRITE_DATA_VERIFIED = 0x010004
        const val UNSET_WARNING = "UNSET — load verified map from mtkclient xflash_lib.py"

        fun fromJson(json: String): Result<XFlashCommandMap> {
            return try {
                val obj = JSONObject(json)
                fun optOpcode(key: String): Int? {
                    if (!obj.has(key) || obj.isNull(key)) return null
                    val raw = obj.get(key)
                    return when (raw) {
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
                }
                Result.success(
                    XFlashCommandMap(
                        writeData = optOpcode("WRITE_DATA") ?: CMD_WRITE_DATA_VERIFIED,
                        sync = optOpcode("SYNC"),
                        readData = optOpcode("READ_DATA"),
                        format = optOpcode("FORMAT"),
                        bootTo = optOpcode("BOOT_TO"),
                        shutdown = optOpcode("SHUTDOWN")
                    )
                )
            } catch (e: org.json.JSONException) {
                Result.failure(e)
            } catch (e: NumberFormatException) {
                Result.failure(e)
            }
        }
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("WRITE_DATA", writeData.toHex32())
        obj.put("SYNC", sync?.toHex32() ?: JSONObject.NULL)
        obj.put("READ_DATA", readData?.toHex32() ?: JSONObject.NULL)
        obj.put("FORMAT", format?.toHex32() ?: JSONObject.NULL)
        obj.put("BOOT_TO", bootTo?.toHex32() ?: JSONObject.NULL)
        obj.put("SHUTDOWN", shutdown?.toHex32() ?: JSONObject.NULL)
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
        const val MAGIC_LE: Int = 0xFEEEEEEF.toInt()
        const val DATA_TYPE_PROTOCOL_FLOW = 1
        const val DATA_TYPE_MESSAGE = 2
        const val HEADER_BYTES = 12
        const val CMD_WRITE_DATA = XFlashCommandMap.CMD_WRITE_DATA_VERIFIED
    }

    fun encodeFrame(dataType: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(HEADER_BYTES + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(MAGIC_LE)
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
        token: CancellationToken
    ): MtkResult<XFlashPacket> = withContext(Dispatchers.IO) {
        val stage = "XFLASH_$commandName"
        if (opcode == null) {
            val msg = "$commandName is ${XFlashCommandMap.UNSET_WARNING}"
            logger.warn("XFLASH", msg)
            return@withContext MtkResult.Err(MtkError.ProtocolError(atStage = stage, reason = msg))
        }
        try {
            val cmdBody = ByteBuffer.allocate(4 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(opcode)
                .put(payload)
                .array()
            val frame = encodeFrame(dataType, cmdBody)
            logger.tx("XFLASH", "TX $commandName (${opcode.toHex32()}) frame=${frame.size}B")
            usb.bulkWriteChunked(frame, token = token)

            val rxHeader = usb.bulkReadExact(HEADER_BYTES, timeoutMs = 4_000, token = token)
            val hb = ByteBuffer.wrap(rxHeader).order(ByteOrder.LITTLE_ENDIAN)
            val magic = hb.int
            val rxType = hb.int
            val rxLen = hb.int
            if (magic != MAGIC_LE) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(
                        atStage = stage,
                        reason = "XFlash magic mismatch: got ${magic.toHex32()}, expected 0xFEEEEEEF."
                    )
                )
            }
            if (rxLen < 0 || rxLen > 16 * 1024 * 1024) {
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
            MtkResult.Ok(XFlashPacket(magic, rxType, rxLen, rxPayload))
        } catch (ce: CancellationException) {
            logger.cancel("XFLASH", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during XFlash.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "XFlash USB error.")
            }
            logger.error("XFLASH", err.detail, code = err.code)
            MtkResult.Err(err)
        }
    }

    /**
     * Loads a user-supplied BROM payload binary (.bin) targeting ChipProfile.bromPayloadAddr.
     * Uses SEND_DA + optional note (never fabricates exploit shellcode).
     */
    suspend fun uploadBromPayload(
        mtk: MtkProtocol,
        targetAddress: Long,
        payloadBytes: ByteArray,
        token: CancellationToken,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): MtkResult<Int> {
        logger.warn(
            "PAYLOAD",
            "Hardware exploit triggers (e.g., kamakiri2) only apply if target is in BROM (0E8D:0003) and unpatched. Uploading ${payloadBytes.size}B to ${targetAddress.toHex32()}."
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
