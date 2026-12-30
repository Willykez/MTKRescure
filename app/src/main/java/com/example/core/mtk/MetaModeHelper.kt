package com.example.core.mtk

import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.usb.UsbTransport
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Schema-configurable non-destructive Preloader META-mode probe helper.
 * Never hardcodes unverified META entry bytes — users supply a verified ASCII/hex token
 * (or leave unset). Clearly warns when a Preloader ignores or rejects the probe.
 */
data class MetaProbeResult(
    val acknowledged: Boolean,
    val rawResponseHex: String,
    val rawResponseAscii: String,
    val note: String
)

object MetaModeHelper {
    private const val MAX_RESPONSE_BYTES = 64

    fun parseHexToken(hex: String): ByteArray? {
        val clean = hex.trim().replace(" ", "").removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty() || clean.length % 2 != 0 || clean.length > 64) return null
        return runCatching {
            ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    suspend fun probeMeta(
        usb: UsbTransport,
        logger: EventLogger,
        probeTokenBytes: ByteArray?,
        expectedAckPrefix: ByteArray? = null,
        token: CancellationToken
    ): MtkResult<MetaProbeResult> {
        if (probeTokenBytes == null || probeTokenBytes.isEmpty()) {
            return MtkResult.Err(
                MtkError.SchemaIncomplete(
                    protocol = "META Probe",
                    missingKeys = listOf("META_PROBE_TOKEN"),
                    atStage = "META_PROBE"
                )
            )
        }
        return try {
            token.throwIfCancelled()
            logger.warn(
                "META",
                "Sending non-destructive META probe (${probeTokenBytes.size}B). Newer/patched Preloaders may ignore or reject this probe."
            )
            usb.bulkWriteChunked(probeTokenBytes, token = token)
            val rx = try {
                usb.bulkReadPacket(maxBytes = MAX_RESPONSE_BYTES, timeoutMs = 1_800, token = token)
            } catch (e: IOException) {
                if (e.message?.contains("timed out", ignoreCase = true) == true) ByteArray(0) else throw e
            }
            val hex = rx.joinToString(" ") { "%02X".format(it) }
            val ascii = rx.map { b -> if (b.toInt() in 0x20..0x7E) b.toInt().toChar() else '.' }.joinToString("")
            val ack = when {
                rx.isEmpty() -> false
                expectedAckPrefix != null && expectedAckPrefix.isNotEmpty() ->
                    rx.size >= expectedAckPrefix.size &&
                        expectedAckPrefix.indices.all { rx[it] == expectedAckPrefix[it] }
                else -> ascii.contains("META", ignoreCase = true) || ascii.contains("READY", ignoreCase = true)
            }
            val note = when {
                rx.isEmpty() -> "No response (Preloader ignored META probe or timed out)."
                ack -> "META probe acknowledged by target. Re-scan USB devices if it re-enumerates in META mode."
                else -> "Target returned unrecognized bytes (Preloader likely rejected META probe)."
            }
            logger.rx("META", "RX ${rx.size}B: $hex | \"$ascii\" — $note")
            MtkResult.Ok(MetaProbeResult(ack, hex, ascii, note))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            MtkResult.Err(
                MtkError.UsbIoError("META_PROBE", e.message ?: "USB error during META probe.")
            )
        }
    }
}
