package com.example.core.fastboot

import android.content.ContentResolver
import android.net.Uri
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.model.formatByteSize
import com.example.core.usb.UsbTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

sealed class FastbootResponse {
    data class Info(val message: String) : FastbootResponse()
    data class Text(val message: String) : FastbootResponse()
    data class Okay(val message: String) : FastbootResponse()
    data class Fail(val message: String) : FastbootResponse()
    data class Data(val length: Long, val hexLength: String) : FastbootResponse()
}

data class TransferProgress(
    val sentBytes: Long,
    val totalBytes: Long,
    val speedMBps: Double,
    val phase: String
)

class FastbootEngine(
    private val usb: UsbTransport,
    private val logger: EventLogger
) {
    companion object {
        const val MAX_COMMAND_LEN = 4096
        const val STREAM_CHUNK_SIZE = 65536
        private val DATA_HEX_REGEX = Regex("^[0-9a-fA-F]{8}$")

        val PROTECTED_PARTITIONS = setOf(
            "userdata",
            "metadata",
            "preloader",
            "preloader_a",
            "preloader_b",
            "md_udc",
            "persist"
        )

        fun isProtectedPartition(partition: String): Boolean {
            val normalized = partition.trim().lowercase(Locale.US)
            return normalized in PROTECTED_PARTITIONS ||
                normalized.startsWith("preloader")
        }

        val COMMON_RESCUE_PARTITIONS = listOf(
            "vendor_boot",
            "recovery",
            "boot",
            "vbmeta"
        )
    }

    sealed interface FbResult<out T> {
        data class Ok<T>(val value: T) : FbResult<T>
        data class Err(val error: MtkError) : FbResult<Nothing>
    }

    private fun parsePacket(raw: ByteArray): FastbootResponse {
        val text = raw.toString(Charsets.US_ASCII)
        return when {
            text.startsWith("INFO") -> FastbootResponse.Info(text.substring(4))
            text.startsWith("TEXT") -> FastbootResponse.Text(text.substring(4))
            text.startsWith("OKAY") -> FastbootResponse.Okay(text.substring(4))
            text.startsWith("FAIL") -> FastbootResponse.Fail(text.substring(4))
            text.startsWith("DATA") -> {
                val hex = text.removePrefix("DATA")
                if (hex.length == 8 && DATA_HEX_REGEX.matches(hex)) {
                    val len = java.lang.Long.parseUnsignedLong(hex, 16)
                    FastbootResponse.Data(length = len, hexLength = hex.lowercase(Locale.US))
                } else {
                    FastbootResponse.Fail("Malformed DATA response: '$text'")
                }
            }
            else -> FastbootResponse.Text(text)
        }
    }

    private fun waitForResponse(
        commandLabel: String,
        expectData: Boolean,
        timeoutMs: Int,
        token: CancellationToken
    ): FbResult<Pair<FastbootResponse, List<String>>> {
        val infoLines = mutableListOf<String>()
        while (true) {
            token.throwIfCancelled("Cancelled waiting for Fastboot response to $commandLabel")
            val raw = usb.bulkReadPacket(maxBytes = MAX_COMMAND_LEN, timeoutMs = timeoutMs, token = token)
            when (val resp = parsePacket(raw)) {
                is FastbootResponse.Info -> {
                    logger.rx("FB", "(bootloader) ${resp.message}")
                    infoLines.add(resp.message)
                }
                is FastbootResponse.Text -> {
                    logger.rx("FB", resp.message)
                    infoLines.add(resp.message)
                }
                is FastbootResponse.Okay -> {
                    logger.rx("FB", "OKAY ${resp.message}".trim())
                    return FbResult.Ok(resp to infoLines)
                }
                is FastbootResponse.Data -> {
                    logger.rx("FB", "DATA${resp.hexLength} (${resp.length} B)")
                    return if (expectData) {
                        FbResult.Ok(resp to infoLines)
                    } else {
                        FbResult.Err(
                            MtkError.FastbootProtocolError(
                                command = commandLabel,
                                deviceMessage = "Unexpected DATA${resp.hexLength} response."
                            )
                        )
                    }
                }
                is FastbootResponse.Fail -> {
                    logger.error("FB", "FAIL ${resp.message}", code = "FASTBOOT_FAIL")
                    return FbResult.Err(
                        MtkError.FastbootProtocolError(
                            command = commandLabel,
                            deviceMessage = resp.message.ifBlank { "Target reported FAIL" }
                        )
                    )
                }
            }
        }
    }

    suspend fun executeCommand(
        command: String,
        expectData: Boolean = false,
        timeoutMs: Int = 15_000,
        token: CancellationToken
    ): FbResult<Pair<FastbootResponse, List<String>>> = withContext(Dispatchers.IO) {
        val stage = "FASTBOOT_${command.substringBefore(':').uppercase(Locale.US)}"
        try {
            val cmdBytes = command.toByteArray(Charsets.US_ASCII)
            if (cmdBytes.size > MAX_COMMAND_LEN) {
                return@withContext FbResult.Err(
                    MtkError.FastbootProtocolError(command, "Command exceeds 4096 bytes.", stage)
                )
            }
            logger.tx("FB", command)
            usb.bulkWriteChunked(cmdBytes, timeoutMs = 4_000, token = token)
            waitForResponse(
                commandLabel = command,
                expectData = expectData,
                timeoutMs = timeoutMs,
                token = token
            )
        } catch (ce: CancellationException) {
            logger.cancel("FB", "Stage=$stage aborted: ${ce.message ?: "USER_CANCELLED"}")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped during '$command'.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "Fastboot USB I/O error on '$command'.")
            }
            logger.error("FB", err.detail, code = err.code)
            FbResult.Err(err)
        }
    }

    suspend fun getVar(name: String, token: CancellationToken): FbResult<String> {
        return when (val r = executeCommand("getvar:$name", timeoutMs = 5_000, token = token)) {
            is FbResult.Ok -> {
                val (resp, _) = r.value
                FbResult.Ok((resp as? FastbootResponse.Okay)?.message ?: "")
            }
            is FbResult.Err -> r
        }
    }

    suspend fun readStandardVars(token: CancellationToken): FbResult<Map<String, String>> {
        val map = linkedMapOf<String, String>()
        when (val all = executeCommand("getvar:all", timeoutMs = 8_000, token = token)) {
            is FbResult.Ok -> {
                for (line in all.value.second) {
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val k = line.substring(0, idx).trim()
                        val v = line.substring(idx + 1).trim()
                        if (k.isNotEmpty()) map[k] = v
                    }
                }
            }
            is FbResult.Err -> {
                if (all.error is MtkError.UserCancelled) return all
                logger.warn("FB", "getvar:all not fully supported; querying individual vars…")
            }
        }
        val keys = listOf(
            "product",
            "unlocked",
            "current-slot",
            "slot-count",
            "max-download-size",
            "is-userspace"
        )
        for (key in keys) {
            token.throwIfCancelled()
            if (!map.containsKey(key)) {
                when (val single = getVar(key, token)) {
                    is FbResult.Ok -> if (single.value.isNotBlank()) map[key] = single.value
                    is FbResult.Err -> if (single.error is MtkError.UserCancelled) return single
                }
            }
        }
        map["is-userspace"]?.let { v ->
            usb.updateFastbootUserspace(v.equals("yes", ignoreCase = true) || v == "true")
        }
        return FbResult.Ok(map)
    }

    suspend fun downloadAndFlash(
        resolver: ContentResolver,
        imageUri: Uri,
        imageSize: Long,
        partition: String,
        token: CancellationToken,
        onProgress: (TransferProgress) -> Unit
    ): FbResult<Unit> = withContext(Dispatchers.IO) {
        val stage = "FASTBOOT_FLASH"
        if (imageSize <= 0L || imageSize > 0xFFFFFFFFL) {
            return@withContext FbResult.Err(
                MtkError.InvalidImageOrSparse("Invalid image size for Fastboot download: $imageSize bytes.")
            )
        }
        val hexLen = String.format(Locale.US, "%08x", imageSize)
        logger.info("FB", "Starting download:$hexLen (${formatByteSize(imageSize)}) -> flash:$partition")

        when (
            val start = executeCommand(
                command = "download:$hexLen",
                expectData = true,
                timeoutMs = 10_000,
                token = token
            )
        ) {
            is FbResult.Err -> return@withContext start
            is FbResult.Ok -> {
                val resp = start.value.first
                if (resp !is FastbootResponse.Data) {
                    return@withContext FbResult.Err(
                        MtkError.FastbootProtocolError("download:$hexLen", "Expected DATA$hexLen response, got $resp", stage)
                    )
                }
                if (resp.length != imageSize) {
                    val msg = "DATA length mismatch: device requested DATA${resp.hexLength} (${resp.length}B), expected DATA$hexLen (${imageSize}B)."
                    logger.error("FB", msg, code = "FASTBOOT_DATA_MISMATCH")
                    return@withContext FbResult.Err(MtkError.FastbootProtocolError("download:$hexLen", msg, stage))
                }
            }
        }

        val startTimeNs = System.nanoTime()
        var sent = 0L
        try {
            val stream = resolver.openInputStream(imageUri)
                ?: return@withContext FbResult.Err(
                    MtkError.InvalidImageOrSparse("Could not open image URI for streaming.", stage)
                )
            stream.use { input ->
                val buffer = ByteArray(STREAM_CHUNK_SIZE)
                while (true) {
                    token.throwIfCancelled("Image upload cancelled at $sent / $imageSize bytes")
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue
                    if (sent + n > imageSize) {
                        throw IOException("Image stream exceeded declared size ($imageSize bytes).")
                    }
                    usb.bulkWriteChunked(
                        data = buffer,
                        offset = 0,
                        length = n,
                        chunkSize = STREAM_CHUNK_SIZE,
                        timeoutMs = 10_000,
                        token = token
                    )
                    sent += n
                    val elapsedSec = maxOf((System.nanoTime() - startTimeNs) / 1_000_000_000.0, 0.001)
                    val mbps = (sent / (1024.0 * 1024.0)) / elapsedSec
                    onProgress(
                        TransferProgress(
                            sentBytes = sent,
                            totalBytes = imageSize,
                            speedMBps = mbps,
                            phase = "Uploading to RAM buffer"
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            logger.cancel("FB", "Stage=$stage aborted at $sent / $imageSize bytes.")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, "Disconnected at $sent / $imageSize bytes: ${e.message}")
            } else {
                MtkError.UsbIoError(stage, "Stream upload failed at $sent / $imageSize bytes: ${e.message}")
            }
            logger.error("FB", err.detail, code = err.code)
            return@withContext FbResult.Err(err)
        }

        if (sent != imageSize) {
            val msg = "Image stream ended early: sent $sent of $imageSize bytes."
            logger.error("FB", msg, code = "FASTBOOT_SHORT_READ")
            return@withContext FbResult.Err(MtkError.InvalidImageOrSparse(msg, stage))
        }

        val ackResult = try {
            waitForResponse(
                commandLabel = "download:$hexLen",
                expectData = false,
                timeoutMs = 15_000,
                token = token
            )
        } catch (ce: CancellationException) {
            logger.cancel("FB", "Stage=$stage aborted while awaiting download ACK.")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped awaiting download ACK.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "Download ACK I/O error.")
            }
            return@withContext FbResult.Err(err)
        }

        when (ackResult) {
            is FbResult.Err -> return@withContext ackResult
            is FbResult.Ok -> logger.info("FB", "Download acknowledged (${formatByteSize(sent)})", code = "DL_OK")
        }

        onProgress(
            TransferProgress(
                sentBytes = imageSize,
                totalBytes = imageSize,
                speedMBps = 0.0,
                phase = "Flashing $partition…"
            )
        )

        return@withContext when (val flash = executeCommand("flash:$partition", timeoutMs = 60_000, token = token)) {
            is FbResult.Ok -> {
                logger.info("FB", "flash:$partition complete.", code = "FLASH_OK")
                FbResult.Ok(Unit)
            }
            is FbResult.Err -> flash
        }
    }

    suspend fun erasePartition(partition: String, token: CancellationToken): FbResult<Unit> {
        return when (val r = executeCommand("erase:$partition", timeoutMs = 30_000, token = token)) {
            is FbResult.Ok -> FbResult.Ok(Unit)
            is FbResult.Err -> r
        }
    }

    suspend fun reboot(targetCommand: String, token: CancellationToken): FbResult<Unit> {
        return when (val r = executeCommand(targetCommand, timeoutMs = 8_000, token = token)) {
            is FbResult.Ok -> FbResult.Ok(Unit)
            is FbResult.Err -> r
        }
    }
}
