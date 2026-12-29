package com.example.core.mtk

import android.os.SystemClock
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.model.toHex16
import com.example.core.model.toHex32
import com.example.core.model.toHex8
import com.example.core.model.toHexString
import com.example.core.usb.UsbDetachedException
import com.example.core.usb.UsbTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ChipProfile(
    val hwCode: Int,
    val name: String,
    val family: String,
    val watchdog: Long,
    val uart: Long,
    val bromPayloadAddr: Long,
    val daPayloadAddr: Long,
    val plPayloadAddr: Long,
    val var1: Int
)

object ChipProfileRegistry {
    val MT6768 = ChipProfile(
        hwCode = 0x0707,
        name = "MT6768 / MT6769",
        family = "Helio G80 / G81 / G85 / P65",
        watchdog = 0x10007000L,
        uart = 0x11002000L,
        bromPayloadAddr = 0x00100A00L,
        daPayloadAddr = 0x00201000L,
        plPayloadAddr = 0x40001000L,
        var1 = 0x0A
    )

    private val profiles = listOf(MT6768)

    fun findByHwCode(hwCode: Int): ChipProfile? =
        profiles.firstOrNull { it.hwCode == (hwCode and 0xFFFF) }
}

data class TargetConfig(
    val raw: Int,
    val sbcEnabled: Boolean,
    val slaEnabled: Boolean,
    val daaEnabled: Boolean
) {
    companion object {
        const val BIT_SBC = 0x01
        const val BIT_SLA = 0x02
        const val BIT_DAA = 0x04

        fun decode(value: Int): TargetConfig = TargetConfig(
            raw = value,
            sbcEnabled = (value and BIT_SBC) != 0,
            slaEnabled = (value and BIT_SLA) != 0,
            daaEnabled = (value and BIT_DAA) != 0
        )
    }
}

data class MtkDeviceTelemetry(
    val handshakeOk: Boolean = false,
    val bootloaderVersion: Int? = null,
    val hwCode: Int? = null,
    val hwSubCode: Int? = null,
    val hwVer: Int? = null,
    val swVer: Int? = null,
    val targetConfig: TargetConfig? = null,
    val meIdHex: String? = null,
    val socIdHex: String? = null,
    val chipProfile: ChipProfile? = null,
    val lastProbeResult: String? = null,
    val isParsedFromText: Boolean = false
)

sealed interface MtkResult<out T> {
    data class Ok<T>(val value: T) : MtkResult<T>
    data class Err(val error: MtkError) : MtkResult<Nothing>
}

class MtkProtocol(
    private val usb: UsbTransport,
    private val logger: EventLogger
) {
    companion object {
        const val CMD_GET_BL_VER = 0xFE
        const val CMD_GET_HW_CODE = 0xFD
        const val CMD_GET_HW_SW_VER = 0xFC
        const val CMD_GET_TARGET_CONFIG = 0xD8
        const val CMD_SEND_DA = 0xD7
        const val CMD_JUMP_BL = 0xD6
        const val CMD_JUMP_DA = 0xD5
        const val CMD_WRITE32 = 0xD4
        const val CMD_WRITE16 = 0xD2
        const val CMD_READ32 = 0xD1
        const val CMD_SEND_CERT = 0xE0
        const val CMD_GET_ME_ID = 0xE1
        const val CMD_SEND_AUTH = 0xE2
        const val CMD_GET_SOC_ID = 0xE7

        private val HANDSHAKE_TX = intArrayOf(0xA0, 0x0A, 0x50, 0x05)
        private val HANDSHAKE_EXPECT = intArrayOf(0x5F, 0xF5, 0xAF, 0xFA)

        const val STATUS_OK = 0x0000
        const val STATUS_PRELOADER_PATCHED = 0x1D18
        const val STATUS_ANTI_ROLLBACK_SHORT = 0xC0020053L
        const val STATUS_AUTH_REQUIRED_1 = 0x1D16
        const val STATUS_AUTH_REQUIRED_2 = 0x1D19
        const val STATUS_DAA_ERR_1 = 0x1D0D
        const val STATUS_DAA_ERR_2 = 0x1D14
        const val STATUS_SLA_ERR = 0x1D15
        const val STATUS_SEC_AUTH_FAIL = 0xC0020001L
        const val STATUS_DA_VERIFY_FAIL = 0xC0020004L
        const val STATUS_SIG_HASH_FAIL = 0xC0020007L
        const val STATUS_SLA_CHALLENGE_32 = 0xC002002BL
    }

    fun computeMtkChecksum16(payload: ByteArray): Int {
        var checksum = 0
        var i = 0
        while (i < payload.size) {
            val lo = payload[i].toInt() and 0xFF
            val hi = if (i + 1 < payload.size) payload[i + 1].toInt() and 0xFF else 0
            checksum = (checksum xor (lo or (hi shl 8))) and 0xFFFF
            i += 2
        }
        return checksum
    }

    suspend fun handshake(
        overallTimeoutMs: Long = 5_000L,
        perByteTimeoutMs: Int = 35,
        attachElapsedMs: Long? = null,
        token: CancellationToken
    ): MtkResult<Unit> = withContext(Dispatchers.IO) {
        val stage = "PRELOADER_HANDSHAKE"
        val effectiveAttachMs = attachElapsedMs ?: usb.currentAttachElapsedMs.takeIf { it > 0L }
        val clampedByteTimeout = perByteTimeoutMs.coerceIn(20, 50)
        var firstTxLogged = false
        try {
            logger.info(
                "MTK",
                "Starting BROM/Preloader sync handshake (timeout=${overallTimeoutMs}ms, readByte=${clampedByteTimeout}ms, no pre-TX delay)…"
            )

            val deadline = System.currentTimeMillis() + overallTimeoutMs
            var step = 0
            var attempts = 0
            var mismatches = 0

            while (System.currentTimeMillis() < deadline) {
                token.throwIfCancelled("Handshake cancelled by user")
                if (usb.isDetached || !usb.isOpen) {
                    val err = MtkError.UsbDisconnected(
                        atStage = UsbTransport.STAGE_DEVICE_DETACHED,
                        reason = "Device detached during Preloader handshake (attempt=$attempts)."
                    )
                    logger.warn("MTK", err.detail, code = err.code)
                    return@withContext MtkResult.Err(err)
                }
                if (step == 0) attempts++

                val tx = HANDSHAKE_TX[step]
                val expected = HANDSHAKE_EXPECT[step]
                val remainingMs = (deadline - System.currentTimeMillis()).toInt()
                if (remainingMs <= 0) break
                val ioTimeout = minOf(clampedByteTimeout, remainingMs)

                try {
                    usb.writeByte(tx, timeoutMs = ioTimeout, token = token)
                    if (!firstTxLogged && tx == 0xA0) {
                        firstTxLogged = true
                        val nowMs = SystemClock.elapsedRealtime()
                        if (effectiveAttachMs != null && nowMs >= effectiveAttachMs) {
                            val latency = nowMs - effectiveAttachMs
                            logger.recordFirstTxLatencyIfUnset(latency)
                            logger.tx("MTK", "First 0xA0 TX sent (latency=${latency}ms from attach)")
                        } else {
                            logger.tx("MTK", "First 0xA0 TX sent (latency=N/A)")
                        }
                    }
                    val rx = usb.readByte(timeoutMs = ioTimeout, token = token)
                    if (rx == expected) {
                        step++
                        if (step == HANDSHAKE_TX.size) {
                            logger.info(
                                "MTK",
                                "Handshake OK (attempt=$attempts, mismatches=$mismatches): A0/5F 0A/F5 50/AF 05/FA",
                                code = "HS_OK"
                            )
                            return@withContext MtkResult.Ok(Unit)
                        }
                    } else {
                        mismatches++
                        if (mismatches == 1 || mismatches % 10 == 0) {
                            logger.rx(
                                "MTK",
                                "HS#$attempts step=$step mismatch: TX=0x${tx.toByte().toHex8()} RX=0x${rx.toByte().toHex8()} (exp 0x${expected.toByte().toHex8()}) — resetting"
                            )
                        }
                        step = 0
                        usb.drainRx(timeoutMs = 10, maxPackets = 2, token = token)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (de: UsbDetachedException) {
                    val err = MtkError.UsbDisconnected(
                        atStage = UsbTransport.STAGE_DEVICE_DETACHED,
                        reason = de.message ?: "Device detached during handshake."
                    )
                    logger.warn("MTK", err.detail, code = err.code)
                    return@withContext MtkResult.Err(err)
                } catch (e: IOException) {
                    step = 0
                    if (usb.isDetached || !usb.isOpen) throw e
                    usb.drainRx(timeoutMs = 10, maxPackets = 2, token = token)
                }
            }

            MtkResult.Err(
                MtkError.ProtocolError(
                    atStage = stage,
                    reason = "Handshake timed out after ${overallTimeoutMs}ms ($attempts attempts, $mismatches mismatches). Ensure target is in BROM (0E8D:0003) or freshly enumerated Preloader (0E8D:2000)."
                )
            )
        } catch (ce: CancellationException) {
            logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (de: UsbDetachedException) {
            val err = MtkError.UsbDisconnected(
                atStage = UsbTransport.STAGE_DEVICE_DETACHED,
                reason = de.message ?: "Device detached during handshake."
            )
            logger.warn("MTK", err.detail, code = err.code)
            MtkResult.Err(err)
        } catch (e: IOException) {
            val err = if (usb.isDetached || !usb.isOpen) {
                MtkError.UsbDisconnected(
                    atStage = if (usb.isDetached) UsbTransport.STAGE_DEVICE_DETACHED else stage,
                    reason = e.message ?: "USB link dropped during handshake."
                )
            } else {
                MtkError.UsbIoError(stage, e.message ?: "USB I/O failure during handshake.")
            }
            if (err is MtkError.UsbDisconnected) {
                logger.warn("MTK", err.detail, code = err.code)
            } else {
                logger.error("MTK", err.detail, code = err.code)
            }
            MtkResult.Err(err)
        }
    }

    suspend fun readTelemetry(token: CancellationToken): MtkResult<MtkDeviceTelemetry> =
        withContext(Dispatchers.IO) {
            var stage = "GET_BL_VER"
            try {
                token.throwIfCancelled()
                val blVer = runCancellableOptional("BL_VER") { getBootloaderVersion(token) }

                stage = "GET_HW_CODE"
                token.throwIfCancelled()
                val hwCode = getHwCode(token)
                val profile = ChipProfileRegistry.findByHwCode(hwCode)
                if (profile != null) {
                    logger.info("MTK", "Matched ChipProfile: ${profile.name} (${profile.family})")
                }

                stage = "GET_HW_SW_VER"
                token.throwIfCancelled()
                val hwSw = runCancellableOptional("HW_SW_VER") { getHwSwVer(token) }

                stage = "TARGET_CONFIG"
                token.throwIfCancelled()
                val targetCfg = runCancellableOptional("TARGET_CONFIG") { getTargetConfig(token) }

                stage = "GET_ME_ID"
                token.throwIfCancelled()
                val meId = runCancellableOptional("ME_ID") { getMeId(token) }

                stage = "GET_SOC_ID"
                token.throwIfCancelled()
                val socId = runCancellableOptional("SOC_ID") { getSocId(token) }

                MtkResult.Ok(
                    MtkDeviceTelemetry(
                        handshakeOk = true,
                        bootloaderVersion = blVer,
                        hwCode = hwCode,
                        hwSubCode = hwSw?.first,
                        hwVer = hwSw?.second,
                        swVer = hwSw?.third,
                        targetConfig = targetCfg,
                        meIdHex = meId,
                        socIdHex = socId,
                        chipProfile = profile,
                        isParsedFromText = false
                    )
                )
            } catch (ce: CancellationException) {
                logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
                throw ce
            } catch (de: UsbDetachedException) {
                val err = MtkError.UsbDisconnected(
                    atStage = UsbTransport.STAGE_DEVICE_DETACHED,
                    reason = de.message ?: "USB link detached during telemetry read."
                )
                logger.warn("MTK", err.detail, code = err.code)
                MtkResult.Err(err)
            } catch (e: IOException) {
                val err = if (usb.isDetached || !usb.isOpen) {
                    MtkError.UsbDisconnected(
                        atStage = if (usb.isDetached) UsbTransport.STAGE_DEVICE_DETACHED else stage,
                        reason = e.message ?: "USB link dropped during telemetry read."
                    )
                } else {
                    MtkError.UsbIoError(stage, e.message ?: "USB I/O failure reading telemetry.")
                }
                if (err is MtkError.UsbDisconnected) {
                    logger.warn("MTK", err.detail, code = err.code)
                } else {
                    logger.error("MTK", err.detail, code = err.code)
                }
                MtkResult.Err(err)
            }
        }

    private inline fun <T> runCancellableOptional(label: String, block: () -> T): T? {
        return try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            logger.warn("MTK", "$label unavailable: ${e.message}")
            null
        }
    }

    fun getBootloaderVersion(token: CancellationToken): Int {
        logger.tx("MTK", "CMD_GET_BL_VER (0xFE)")
        usb.writeByte(CMD_GET_BL_VER, token = token)
        val ver = usb.readByte(token = token)
        logger.rx("MTK", "BL_VER = 0x${ver.toByte().toHex8()}")
        return ver
    }

    fun getHwCode(token: CancellationToken): Int {
        echoCommand(CMD_GET_HW_CODE, "CMD_GET_HW_CODE", token)
        val raw = usb.bulkReadExact(4, token = token)
        val hwCode = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
        val status = ((raw[2].toInt() and 0xFF) shl 8) or (raw[3].toInt() and 0xFF)
        val familyHint = if (hwCode == 0x0707) " (MT6768/Helio G80/G81/G85)" else ""
        logger.rx("MTK", "HW_CODE = ${hwCode.toHex16()}$familyHint | status=${status.toHex16()}")
        if (status != STATUS_OK) {
            throw IOException("CMD_GET_HW_CODE returned non-zero status ${status.toHex16()}")
        }
        return hwCode
    }

    fun getHwSwVer(token: CancellationToken): Triple<Int, Int, Int> {
        echoCommand(CMD_GET_HW_SW_VER, "CMD_GET_HW_SW_VER", token)
        val raw = usb.bulkReadExact(8, token = token)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val hwSub = bb.short.toInt() and 0xFFFF
        val hwVer = bb.short.toInt() and 0xFFFF
        val swVer = bb.short.toInt() and 0xFFFF
        val status = bb.short.toInt() and 0xFFFF
        logger.rx(
            "MTK",
            "HW_SUB=${hwSub.toHex16()} HW_VER=${hwVer.toHex16()} SW_VER=${swVer.toHex16()} status=${status.toHex16()}"
        )
        if (status != STATUS_OK) {
            throw IOException("CMD_GET_HW_SW_VER returned non-zero status ${status.toHex16()}")
        }
        return Triple(hwSub, hwVer, swVer)
    }

    fun getTargetConfig(token: CancellationToken): TargetConfig {
        echoCommand(CMD_GET_TARGET_CONFIG, "CMD_GET_TARGET_CONFIG", token)
        val raw = usb.bulkReadExact(6, token = token)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val cfgInt = bb.int
        val status = bb.short.toInt() and 0xFFFF
        val cfg = TargetConfig.decode(cfgInt)
        logger.rx(
            "MTK",
            "TARGET_CONFIG=${cfgInt.toHex32()} [SBC=${cfg.sbcEnabled} SLA=${cfg.slaEnabled} DAA=${cfg.daaEnabled}] status=${status.toHex16()}"
        )
        if (status != STATUS_OK) {
            throw IOException("CMD_GET_TARGET_CONFIG returned non-zero status ${status.toHex16()}")
        }
        return cfg
    }

    fun getMeId(token: CancellationToken): String {
        echoCommand(CMD_GET_ME_ID, "CMD_GET_ME_ID", token)
        val lenBytes = usb.bulkReadExact(4, token = token)
        val length = ByteBuffer.wrap(lenBytes).order(ByteOrder.BIG_ENDIAN).int
        if (length !in 0..64) {
            throw IOException("CMD_GET_ME_ID returned invalid length: $length")
        }
        val meBytes = if (length > 0) usb.bulkReadExact(length, token = token) else ByteArray(0)
        val status = readStatus16(token)
        val hex = meBytes.toHexString(spaced = false)
        logger.rx("MTK", "ME_ID ($length B) = $hex | status=${status.toHex16()}")
        if (status != STATUS_OK) {
            throw IOException("CMD_GET_ME_ID returned non-zero status ${status.toHex16()}")
        }
        return hex
    }

    fun getSocId(token: CancellationToken): String {
        echoCommand(CMD_GET_SOC_ID, "CMD_GET_SOC_ID", token)
        val lenBytes = usb.bulkReadExact(4, token = token)
        val length = ByteBuffer.wrap(lenBytes).order(ByteOrder.BIG_ENDIAN).int
        if (length !in 0..64) {
            throw IOException("CMD_GET_SOC_ID returned invalid length: $length")
        }
        val socBytes = if (length > 0) usb.bulkReadExact(length, token = token) else ByteArray(0)
        val status = readStatus16(token)
        val hex = socBytes.toHexString(spaced = false)
        logger.rx("MTK", "SOC_ID ($length B) = $hex | status=${status.toHex16()}")
        if (status != STATUS_OK) {
            throw IOException("CMD_GET_SOC_ID returned non-zero status ${status.toHex16()}")
        }
        return hex
    }

    suspend fun probePreloaderToFastboot(token: CancellationToken): MtkResult<String> =
        withContext(Dispatchers.IO) {
            val stage = "PRELOADER_PROBE"
            val probes = listOf("FASTBOOT", "FACT", "META")
            val summary = StringBuilder()
            try {
                for (probe in probes) {
                    token.throwIfCancelled()
                    val bytes = probe.toByteArray(Charsets.US_ASCII)
                    logger.tx("PROBE", "Sending ASCII \"$probe\" (${bytes.toHexString()}) to Preloader…")
                    usb.bulkWriteChunked(bytes, timeoutMs = 600, token = token)
                    val reply = try {
                        usb.bulkReadPacket(maxBytes = 256, timeoutMs = 650, token = token)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: IOException) {
                        null
                    }
                    if (reply != null && reply.isNotEmpty()) {
                        val ascii = reply.toString(Charsets.US_ASCII)
                            .replace(Regex("[^\\x20-\\x7E]"), ".")
                        logger.rx("PROBE", "Response to \"$probe\": \"$ascii\" [${reply.toHexString(32)}]")
                        summary.appendLine("$probe -> $ascii")
                    } else {
                        logger.warn("PROBE", "Preloader ignored or rejected \"$probe\" (no response)")
                        summary.appendLine("$probe -> (no response / rejected)")
                    }
                }
                MtkResult.Ok(summary.toString().trim())
            } catch (ce: CancellationException) {
                logger.cancel("PROBE", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
                throw ce
            } catch (e: IOException) {
                val err = if (!usb.isOpen) {
                    MtkError.UsbDisconnected(stage, e.message ?: "Disconnected during Preloader probe.")
                } else {
                    MtkError.UsbIoError(stage, e.message ?: "Probe failed.")
                }
                logger.error("PROBE", err.detail, code = err.code)
                MtkResult.Err(err)
            }
        }

    suspend fun sendDa(
        loadAddress: Long,
        payload: ByteArray,
        sigLen: Int,
        token: CancellationToken,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): MtkResult<Int> = withContext(Dispatchers.IO) {
        val stage = "SEND_DA"
        try {
            if (payload.isEmpty()) {
                return@withContext MtkResult.Err(
                    MtkError.MissingDaFile("Selected DA slice is empty.", atStage = stage)
                )
            }
            if (sigLen < 0 || sigLen > payload.size) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(
                        atStage = stage,
                        reason = "Invalid DA sigLen=$sigLen for payload size=${payload.size}B."
                    )
                )
            }
            logger.info(
                "MTK",
                "SEND_DA addr=${loadAddress.toHex32()} len=${payload.size}B sigLen=${sigLen}B"
            )
            echoCommand(CMD_SEND_DA, "CMD_SEND_DA", token)

            val header = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
                .putInt(loadAddress.toInt())
                .putInt(payload.size)
                .putInt(sigLen)
                .array()
            usb.bulkWriteChunked(header, token = token)
            val echo = usb.bulkReadExact(12, token = token)
            if (!echo.contentEquals(header)) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(atStage = stage, reason = "SEND_DA header echo mismatch: ${echo.toHexString()}")
                )
            }

            val addrStatus = readStatus16(token)
            if (addrStatus != STATUS_OK) {
                val err = decodeStatusError(addrStatus.toLong(), stage, "SEND_DA header")
                logger.error("MTK", "SEND_DA rejected at header: ${err.code} (${addrStatus.toHex16()})", code = err.code)
                return@withContext MtkResult.Err(err)
            }

            val localChecksum = computeMtkChecksum16(payload)
            usb.bulkWriteChunked(
                data = payload,
                chunkSize = 4096,
                timeoutMs = 8_000,
                token = token,
                onProgress = onProgress
            )

            val tail = usb.bulkReadExact(4, timeoutMs = 4_000, token = token)
            val bb = ByteBuffer.wrap(tail).order(ByteOrder.BIG_ENDIAN)
            val deviceChecksum = bb.short.toInt() and 0xFFFF
            val status = bb.short.toInt() and 0xFFFF
            logger.rx(
                "MTK",
                "SEND_DA deviceChecksum=${deviceChecksum.toHex16()} localChecksum=${localChecksum.toHex16()} status=${status.toHex16()}"
            )

            if (status != STATUS_OK) {
                val err = decodeStatusError(status.toLong(), stage, "SEND_DA verify")
                logger.error("MTK", "SEND_DA failed verification: ${err.code} (${status.toHex16()})", code = err.code)
                return@withContext MtkResult.Err(err)
            }

            if (deviceChecksum != localChecksum) {
                val err = MtkError.ProtocolError(
                    atStage = stage,
                    statusCode = deviceChecksum.toLong(),
                    reason = "SEND_DA checksum mismatch: device=${deviceChecksum.toHex16()} local=${localChecksum.toHex16()}."
                )
                logger.error("MTK", err.detail, code = err.code)
                return@withContext MtkResult.Err(err)
            }

            logger.info("MTK", "SEND_DA accepted & checksum verified (${deviceChecksum.toHex16()})", code = "DA_OK")
            MtkResult.Ok(deviceChecksum)
        } catch (ce: CancellationException) {
            logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during SEND_DA.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "USB I/O error during SEND_DA.")
            }
            logger.error("MTK", err.detail, code = err.code)
            MtkResult.Err(err)
        }
    }

    suspend fun jumpDa(
        loadAddress: Long,
        token: CancellationToken
    ): MtkResult<Unit> = withContext(Dispatchers.IO) {
        val stage = "JUMP_DA"
        try {
            logger.info("MTK", "JUMP_DA addr=${loadAddress.toHex32()}")
            echoCommand(CMD_JUMP_DA, "CMD_JUMP_DA", token)
            val addrBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                .putInt(loadAddress.toInt())
                .array()
            usb.bulkWriteChunked(addrBytes, token = token)
            val echo = usb.bulkReadExact(4, token = token)
            if (!echo.contentEquals(addrBytes)) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(atStage = stage, reason = "JUMP_DA address echo mismatch.")
                )
            }
            val status = readStatus16(token)
            logger.rx("MTK", "JUMP_DA status=${status.toHex16()}")
            if (status != STATUS_OK) {
                return@withContext MtkResult.Err(decodeStatusError(status.toLong(), stage, "JUMP_DA"))
            }
            logger.info("MTK", "JUMP_DA OK — DA should now be executing.", code = "JUMP_OK")
            MtkResult.Ok(Unit)
        } catch (ce: CancellationException) {
            logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during JUMP_DA.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "USB I/O error during JUMP_DA.")
            }
            MtkResult.Err(err)
        }
    }

    suspend fun sendAuth(
        authBytes: ByteArray,
        token: CancellationToken
    ): MtkResult<Unit> = withContext(Dispatchers.IO) {
        val stage = "SEND_AUTH"
        try {
            if (authBytes.isEmpty()) {
                return@withContext MtkResult.Err(
                    MtkError.MissingAuthFile(atStage = stage, reason = "Selected .auth file is empty.")
                )
            }
            logger.info("MTK", "SEND_AUTH (${authBytes.size}B)")
            echoCommand(CMD_SEND_AUTH, "CMD_SEND_AUTH", token)
            val lenBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                .putInt(authBytes.size)
                .array()
            usb.bulkWriteChunked(lenBytes, token = token)
            val lenEcho = usb.bulkReadExact(4, token = token)
            if (!lenEcho.contentEquals(lenBytes)) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(atStage = stage, reason = "SEND_AUTH length echo mismatch.")
                )
            }
            val status1 = readStatus16(token)
            if (status1 != STATUS_OK) {
                return@withContext MtkResult.Err(decodeStatusError(status1.toLong(), stage, "SEND_AUTH len", isAuthPayload = true))
            }
            usb.bulkWriteChunked(authBytes, chunkSize = 4096, token = token)
            val status2 = readStatus16(token)
            logger.rx("MTK", "SEND_AUTH status=${status2.toHex16()}")
            if (status2 != STATUS_OK) {
                return@withContext MtkResult.Err(decodeStatusError(status2.toLong(), stage, "SEND_AUTH verify", isAuthPayload = true))
            }
            logger.info("MTK", "SEND_AUTH accepted by target.", code = "AUTH_OK")
            MtkResult.Ok(Unit)
        } catch (ce: CancellationException) {
            logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during SEND_AUTH.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "USB I/O error during SEND_AUTH.")
            }
            MtkResult.Err(err)
        }
    }

    suspend fun sendCert(
        certBytes: ByteArray,
        token: CancellationToken
    ): MtkResult<Unit> = withContext(Dispatchers.IO) {
        val stage = "SEND_CERT"
        try {
            if (certBytes.isEmpty()) {
                return@withContext MtkResult.Err(
                    MtkError.MissingAuthFile(atStage = stage, reason = "Selected cert file is empty.")
                )
            }
            logger.info("MTK", "SEND_CERT (${certBytes.size}B)")
            echoCommand(CMD_SEND_CERT, "CMD_SEND_CERT", token)
            val lenBytes = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                .putInt(certBytes.size)
                .array()
            usb.bulkWriteChunked(lenBytes, token = token)
            val lenEcho = usb.bulkReadExact(4, token = token)
            if (!lenEcho.contentEquals(lenBytes)) {
                return@withContext MtkResult.Err(
                    MtkError.ProtocolError(atStage = stage, reason = "SEND_CERT length echo mismatch.")
                )
            }
            val status1 = readStatus16(token)
            if (status1 != STATUS_OK) {
                return@withContext MtkResult.Err(decodeStatusError(status1.toLong(), stage, "SEND_CERT len", isAuthPayload = true))
            }
            usb.bulkWriteChunked(certBytes, chunkSize = 4096, token = token)
            val status2 = readStatus16(token)
            logger.rx("MTK", "SEND_CERT status=${status2.toHex16()}")
            if (status2 != STATUS_OK) {
                return@withContext MtkResult.Err(decodeStatusError(status2.toLong(), stage, "SEND_CERT verify", isAuthPayload = true))
            }
            logger.info("MTK", "SEND_CERT accepted by target.", code = "CERT_OK")
            MtkResult.Ok(Unit)
        } catch (ce: CancellationException) {
            logger.cancel("MTK", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during SEND_CERT.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "USB I/O error during SEND_CERT.")
            }
            MtkResult.Err(err)
        }
    }

    private fun echoCommand(cmd: Int, label: String, token: CancellationToken) {
        logger.tx("MTK", "$label (0x${cmd.toByte().toHex8()})")
        usb.writeByte(cmd, token = token)
        val echo = usb.readByte(token = token)
        if (echo != (cmd and 0xFF)) {
            throw IOException("$label echo mismatch: sent 0x${cmd.toByte().toHex8()}, got 0x${echo.toByte().toHex8()}")
        }
    }

    private fun readStatus16(token: CancellationToken): Int {
        val raw = usb.bulkReadExact(2, token = token)
        return ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
    }

    fun decodeStatusError(
        code: Long,
        stage: String,
        contextLabel: String,
        isAuthPayload: Boolean = false
    ): MtkError {
        val u32 = code and 0xFFFFFFFFL
        return when (u32) {
            STATUS_PRELOADER_PATCHED.toLong() -> MtkError.PreloaderPatched0x1d18(
                statusCode = u32.toInt(),
                atStage = stage,
                reason = "$contextLabel returned 0x1D18 — patched Preloader blocked unauthenticated DA upload (common on patched MT6768/X6531 Preloader firmware)."
            )
            STATUS_ANTI_ROLLBACK_SHORT -> MtkError.AntiRollback0xc0020053(
                statusCode = u32,
                atStage = stage,
                reason = "$contextLabel returned 0xC0020053 — anti-rollback protection blocked this DA/image version."
            )
            STATUS_SLA_ERR.toLong(), STATUS_SLA_CHALLENGE_32 -> MtkError.SlaChallengeRequired(
                statusCode = u32.toInt(),
                atStage = stage,
                reason = "$contextLabel returned ${u32.toHex32()} — device asked for a live SLA challenge response."
            )
            STATUS_DAA_ERR_1.toLong(), STATUS_DAA_ERR_2.toLong(),
            STATUS_DA_VERIFY_FAIL, STATUS_SIG_HASH_FAIL -> MtkError.DaaRejected(
                statusCode = u32.toInt(),
                atStage = stage,
                reason = "$contextLabel returned ${u32.toHex32()} — Preloader/BROM refused DA signature under DAA (target_config & 0x04)."
            )
            STATUS_AUTH_REQUIRED_1.toLong(), STATUS_AUTH_REQUIRED_2.toLong(), STATUS_SEC_AUTH_FAIL ->
                if (isAuthPayload) {
                    MtkError.AuthRejected(
                        statusCode = u32.toInt(),
                        atStage = stage,
                        reason = "$contextLabel rejected supplied .auth/cert payload."
                    )
                } else {
                    MtkError.MissingAuthFile(
                        atStage = stage,
                        reason = "$contextLabel returned ${u32.toHex32()} — valid .auth/cert file required."
                    )
                }
            else -> MtkError.ProtocolError(
                atStage = stage,
                statusCode = u32,
                reason = "$contextLabel failed with non-zero status ${u32.toHex32()}."
            )
        }
    }
}
