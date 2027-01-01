package com.example.core.fastboot

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.example.core.log.EventLogger
import com.example.core.model.AbSlotInfo
import com.example.core.model.BootControlSource
import com.example.core.model.BootControlStatus
import com.example.core.model.CancellationToken
import com.example.core.model.MtkError
import com.example.core.model.formatByteSize
import com.example.core.state.JobForegroundRegistry
import com.example.core.transfer.TransferProgressMath
import com.example.core.transfer.TransferProgressTracker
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
    val phase: String,
    val etaSeconds: Long? = null,
    val chunkIndex: Int? = null,
    val chunkCount: Int? = null,
    val formattedSummary: String = ""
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
            "preloader_raw",
            "md_udc",
            "persist",
            "nvram",
            "nvdata",
            "seccfg"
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
                    val idx = line.lastIndexOf(':')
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

    private suspend fun streamDownload(
        resolver: ContentResolver,
        imageUri: Uri,
        imageSize: Long,
        targetLabel: String,
        stage: String,
        token: CancellationToken,
        onProgress: (TransferProgress) -> Unit
    ): FbResult<Unit> = withContext(Dispatchers.IO) {
        if (imageSize <= 0L || imageSize > 0xFFFFFFFFL) {
            return@withContext FbResult.Err(
                MtkError.InvalidImageOrSparse("Invalid image size for Fastboot download: $imageSize bytes.", stage)
            )
        }
        val hexLen = String.format(Locale.US, "%08x", imageSize)
        logger.info("FB", "Starting download:$hexLen (${formatByteSize(imageSize)}) -> $targetLabel")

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

        val jobId = "fb_${targetLabel}_${System.nanoTime()}"
        val hooks = JobForegroundRegistry.current
        hooks.onJobStarted(
            jobId = jobId,
            title = "Fastboot $targetLabel",
            detail = formatByteSize(imageSize),
            isUsbJob = true,
            onCancel = { token.cancel() }
        )

        val startTimeNs = System.nanoTime()
        var sent = 0L
        try {
            val stream = resolver.openInputStream(imageUri)
                ?: run {
                    val err = MtkError.InvalidImageOrSparse("Could not open image URI for streaming.", stage)
                    hooks.onJobFinished(jobId, "Fastboot $targetLabel", false, err.detail)
                    return@withContext FbResult.Err(err)
                }
            val tracker = TransferProgressTracker(
                totalBytes = imageSize,
                phase = "Uploading to RAM buffer"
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
                    val snap = tracker.update(sent)
                    hooks.onJobProgress(
                        jobId = jobId,
                        title = "Fastboot $targetLabel",
                        detail = snap.phase,
                        bytesDone = snap.bytesDone,
                        totalBytes = snap.totalBytes,
                        speedMBps = snap.speedMBps,
                        etaSeconds = snap.etaSeconds
                    )
                    onProgress(
                        TransferProgress(
                            sentBytes = snap.bytesDone,
                            totalBytes = snap.totalBytes,
                            speedMBps = snap.speedMBps,
                            phase = snap.phase,
                            etaSeconds = snap.etaSeconds,
                            formattedSummary = snap.formatSummary(includeChunk = false)
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            logger.cancel("FB", "Stage=$stage aborted at $sent / $imageSize bytes.")
            hooks.onJobCancelled(jobId, "Fastboot $targetLabel", "Cancelled at ${formatByteSize(sent)}.")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, "Disconnected at $sent / $imageSize bytes: ${e.message}")
            } else {
                MtkError.UsbIoError(stage, "Stream upload failed at $sent / $imageSize bytes: ${e.message}")
            }
            logger.error("FB", err.detail, code = err.code)
            hooks.onJobFinished(jobId, "Fastboot $targetLabel", false, err.detail)
            return@withContext FbResult.Err(err)
        }

        if (sent != imageSize) {
            val msg = "Image stream ended early: sent $sent of $imageSize bytes."
            logger.error("FB", msg, code = "FASTBOOT_SHORT_READ")
            hooks.onJobFinished(jobId, "Fastboot $targetLabel", false, msg)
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
            hooks.onJobCancelled(jobId, "Fastboot $targetLabel", "Cancelled awaiting ACK.")
            throw ce
        } catch (e: IOException) {
            val err = if (!usb.isOpen) {
                MtkError.UsbDisconnected(stage, e.message ?: "USB link dropped awaiting download ACK.")
            } else {
                MtkError.UsbIoError(stage, e.message ?: "Download ACK I/O error.")
            }
            hooks.onJobFinished(jobId, "Fastboot $targetLabel", false, err.detail)
            return@withContext FbResult.Err(err)
        }

        return@withContext when (ackResult) {
            is FbResult.Err -> {
                hooks.onJobFinished(jobId, "Fastboot $targetLabel", false, ackResult.error.detail)
                ackResult
            }
            is FbResult.Ok -> {
                logger.info("FB", "Download acknowledged (${formatByteSize(sent)})", code = "DL_OK")
                hooks.onJobFinished(jobId, "Fastboot $targetLabel", true, "Uploaded ${formatByteSize(sent)}")
                FbResult.Ok(Unit)
            }
        }
    }

    suspend fun downloadAndFlash(
        resolver: ContentResolver,
        imageUri: Uri,
        imageSize: Long,
        partition: String,
        token: CancellationToken,
        onProgress: (TransferProgress) -> Unit
    ): FbResult<Unit> = withContext(Dispatchers.IO) {
        when (
            val dl = streamDownload(
                resolver = resolver,
                imageUri = imageUri,
                imageSize = imageSize,
                targetLabel = "flash:$partition",
                stage = "FASTBOOT_FLASH",
                token = token,
                onProgress = onProgress
            )
        ) {
            is FbResult.Err -> return@withContext dl
            is FbResult.Ok -> Unit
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

    /**
     * Streams single-pass flash if image fits within `maxDownloadSize`, or automatically splits
     * oversized RAW / SPARSE images via [SparseSplitter] into sequential sparse sub-images with
     * leading DONT_CARE offsets and aggregate progress reporting.
     */
    suspend fun downloadAndFlashSmart(
        context: Context,
        resolver: ContentResolver,
        imageUri: Uri,
        imageSize: Long,
        partition: String,
        maxDownloadSize: Long,
        token: CancellationToken,
        onProgress: (TransferProgress) -> Unit
    ): FbResult<Int> = withContext(Dispatchers.IO) {
        if (!SparseSplitter.needsSplitting(imageSize, maxDownloadSize)) {
            return@withContext when (
                val res = downloadAndFlash(resolver, imageUri, imageSize, partition, token, onProgress)
            ) {
                is FbResult.Ok -> FbResult.Ok(1)
                is FbResult.Err -> res
            }
        }

        val budget = SparseSplitter.computeEffectiveBudget(maxDownloadSize)
        val estChunks = SparseSplitter.estimateChunkCount(imageSize, maxDownloadSize)
        logger.info(
            "FB",
            "Image (${formatByteSize(imageSize)}) exceeds buffer (${formatByteSize(budget)}) — " +
                "splitting into ~$estChunks sparse chunks for '$partition'."
        )

        val overallTracker = TransferProgressTracker(
            totalBytes = imageSize,
            phase = "Splitting & flashing"
        )
        var aggregateSent = 0L
        var chunksSent = 0
        var failure: FbResult.Err? = null

        try {
            SparseSplitter.streamSplitAndConsume(
                context = context,
                resolver = resolver,
                sourceUri = imageUri,
                sourceSize = imageSize,
                maxDownloadSize = maxDownloadSize,
                token = token
            ) { sub ->
                val baseSent = aggregateSent
                val subUri = Uri.fromFile(sub.file)
                val label = "Chunk ${sub.chunkIndex}/${sub.estimatedTotalChunks}"
                logger.info("FB", "$label (${formatByteSize(sub.byteSize)}) -> flash:$partition")

                when (
                    val res = downloadAndFlash(
                        resolver = resolver,
                        imageUri = subUri,
                        imageSize = sub.byteSize,
                        partition = partition,
                        token = token
                    ) { chunkProg ->
                        val overallSent = (baseSent + chunkProg.sentBytes)
                            .coerceAtMost(imageSize.coerceAtLeast(baseSent + chunkProg.sentBytes))
                        val snap = overallTracker.update(
                            bytesDone = overallSent,
                            phaseOverride = "$label • ${chunkProg.phase}"
                        ).copy(
                            chunkIndex = sub.chunkIndex,
                            chunkCount = sub.estimatedTotalChunks
                        )
                        onProgress(
                            TransferProgress(
                                sentBytes = snap.bytesDone,
                                totalBytes = maxOf(imageSize, snap.bytesDone),
                                speedMBps = snap.speedMBps,
                                phase = snap.phase,
                                etaSeconds = snap.etaSeconds,
                                chunkIndex = sub.chunkIndex,
                                chunkCount = sub.estimatedTotalChunks,
                                formattedSummary = snap.formatSummary(includeChunk = true)
                            )
                        )
                    }
                ) {
                    is FbResult.Err -> {
                        failure = res
                        throw ChunkAbortException(res.error)
                    }
                    is FbResult.Ok -> {
                        aggregateSent += sub.byteSize
                        chunksSent = sub.chunkIndex
                    }
                }
            }
        } catch (ce: CancellationException) {
            logger.cancel("FB", "Chunked flash cancelled after $chunksSent chunk(s).")
            throw ce
        } catch (ab: ChunkAbortException) {
            return@withContext FbResult.Err(ab.error)
        } catch (e: IOException) {
            val err = MtkError.InvalidImageOrSparse(
                e.message ?: "Sparse chunk splitting failed.",
                "FASTBOOT_SPARSE_SPLIT"
            )
            logger.error("FB", err.detail, code = err.code)
            return@withContext FbResult.Err(err)
        }

        failure ?: run {
            logger.info("FB", "Chunked flash complete: $chunksSent sparse chunk(s) -> $partition.", code = "FLASH_OK")
            FbResult.Ok(chunksSent)
        }
    }

    private class ChunkAbortException(val error: MtkError) : RuntimeException(error.detail)

    suspend fun downloadAndBoot(
        resolver: ContentResolver,
        imageUri: Uri,
        imageSize: Long,
        token: CancellationToken,
        onProgress: (TransferProgress) -> Unit
    ): FbResult<Unit> = withContext(Dispatchers.IO) {
        when (
            val dl = streamDownload(
                resolver = resolver,
                imageUri = imageUri,
                imageSize = imageSize,
                targetLabel = "boot",
                stage = "FASTBOOT_BOOT",
                token = token,
                onProgress = onProgress
            )
        ) {
            is FbResult.Err -> return@withContext dl
            is FbResult.Ok -> Unit
        }

        onProgress(
            TransferProgress(
                sentBytes = imageSize,
                totalBytes = imageSize,
                speedMBps = 0.0,
                phase = "Booting image from RAM…"
            )
        )

        return@withContext when (val boot = executeCommand("boot", timeoutMs = 30_000, token = token)) {
            is FbResult.Ok -> {
                logger.info("FB", "boot command accepted (temporary RAM boot).", code = "BOOT_OK")
                FbResult.Ok(Unit)
            }
            is FbResult.Err -> boot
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

    suspend fun readAbSlotStatus(
        token: CancellationToken,
        timestampText: String? = null
    ): FbResult<BootControlStatus> {
        val vars = linkedMapOf<String, String>()
        val queries = listOf(
            "current-slot",
            "slot-count",
            "slot-successful:a",
            "slot-successful:b",
            "slot-unbootable:a",
            "slot-unbootable:b",
            "slot-retry-count:a",
            "slot-retry-count:b",
            "unlocked",
            "secure",
            "verifiedbootstate"
        )
        for (key in queries) {
            token.throwIfCancelled("Cancelled reading $key")
            when (val res = getVar(key, token)) {
                is FbResult.Ok -> if (res.value.isNotBlank()) vars[key] = res.value.trim()
                is FbResult.Err -> {
                    if (res.error is MtkError.UserCancelled ||
                        res.error is MtkError.UsbDisconnected ||
                        res.error is MtkError.UsbIoError
                    ) {
                        return res
                    }
                    // Individual unsupported getvar keys are non-fatal
                }
            }
        }
        return FbResult.Ok(buildBootControlFromVars(vars, timestampText))
    }

    fun buildBootControlFromVars(
        vars: Map<String, String>,
        timestampText: String? = null
    ): BootControlStatus {
        val currentRaw = vars["current-slot"]?.trim()?.lowercase(Locale.US).orEmpty()
        val currentSuffix = if (currentRaw.isNotEmpty()) currentRaw.removePrefix("_") else "—"
        val slotCount = vars["slot-count"]?.ifBlank { "—" } ?: "—"

        fun buildSlot(suffix: String): AbSlotInfo {
            val isActive = currentSuffix.equals(suffix, ignoreCase = true)
            val succ = vars["slot-successful:$suffix"]?.ifBlank { "—" } ?: "—"
            val unboot = vars["slot-unbootable:$suffix"]?.ifBlank { "—" } ?: "—"
            val bootable = when (unboot.lowercase(Locale.US)) {
                "no", "false", "0" -> "Yes"
                "yes", "true", "1" -> "No"
                else -> "—"
            }
            val retries = vars["slot-retry-count:$suffix"]?.ifBlank { "—" } ?: "—"
            val priority = when {
                isActive -> "Active"
                currentSuffix == "a" || currentSuffix == "b" -> "Inactive"
                else -> "—"
            }
            val verity = vars["verifiedbootstate"]?.ifBlank { "—" } ?: "—"
            return AbSlotInfo(
                suffix = suffix,
                priority = priority,
                triesRemaining = retries,
                successfulBoot = succ.replaceFirstChar { it.uppercaseChar() },
                bootable = bootable,
                unbootable = unboot.replaceFirstChar { it.uppercaseChar() },
                verity = verity
            )
        }

        val unlockedRaw = vars["unlocked"]?.ifBlank { "—" } ?: "—"
        val verifiedRaw = vars["verifiedbootstate"]?.ifBlank { "—" } ?: "—"
        val secureRaw = vars["secure"]?.ifBlank { "—" } ?: "—"

        return BootControlStatus(
            source = BootControlSource.FASTBOOT,
            offsetHex = "Fastboot getvar",
            slotCount = slotCount,
            currentSlotSuffix = if (currentSuffix == "—") "—" else "_$currentSuffix",
            nextBootSlot = if (currentSuffix == "—") "—" else "Slot ${currentSuffix.uppercase(Locale.US)}",
            crc32Hex = "N/A (Fastboot)",
            slotA = buildSlot("a"),
            slotB = buildSlot("b"),
            bootloaderUnlocked = unlockedRaw.replaceFirstChar { it.uppercaseChar() },
            verifiedBootState = verifiedRaw,
            secureBoot = secureRaw.replaceFirstChar { it.uppercaseChar() },
            flashLockNote = if (unlockedRaw.equals("yes", true)) {
                "Bootloader unlocked — safe partition flashing enabled."
            } else if (unlockedRaw.equals("no", true)) {
                "Bootloader locked — flashing unsigned partitions will be rejected."
            } else {
                "Query getvar:unlocked in Fastboot to confirm lock state."
            },
            infoMessage = "Live A/B slot telemetry read from Fastboot.",
            lastVerifiedAt = timestampText
        )
    }

    suspend fun setActiveSlot(
        slot: String,
        token: CancellationToken,
        timestampText: String? = null
    ): FbResult<BootControlStatus> {
        val clean = slot.trim().lowercase(Locale.US).removePrefix("_")
        if (clean != "a" && clean != "b") {
            return FbResult.Err(
                MtkError.FastbootProtocolError("set_active:$slot", "Invalid slot '$slot'. Use 'a' or 'b'.")
            )
        }
        when (val sw = executeCommand("set_active:$clean", timeoutMs = 10_000, token = token)) {
            is FbResult.Err -> return sw
            is FbResult.Ok -> logger.info("FB", "set_active:$clean accepted; verifying with read-back…")
        }
        return when (val verify = readAbSlotStatus(token, timestampText)) {
            is FbResult.Err -> verify
            is FbResult.Ok -> {
                val readBack = verify.value.currentSlotSuffix.removePrefix("_").lowercase(Locale.US)
                if (readBack == clean) {
                    logger.info("FB", "Read-back verified: current-slot is now _$clean.", code = "SLOT_OK")
                    FbResult.Ok(
                        verify.value.copy(
                            infoMessage = "Verified active slot switched to Slot ${clean.uppercase(Locale.US)} (_$clean)."
                        )
                    )
                } else {
                    FbResult.Err(
                        MtkError.FastbootProtocolError(
                            command = "getvar:current-slot",
                            deviceMessage = "Read-back mismatch: expected '_$clean' but device reported '${verify.value.currentSlotSuffix}'.",
                            atStage = "FASTBOOT_SLOT"
                        )
                    )
                }
            }
        }
    }

    suspend fun runRawCommand(
        command: String,
        token: CancellationToken
    ): FbResult<Pair<FastbootResponse, List<String>>> = executeCommand(
        command = command.trim(),
        expectData = false,
        timeoutMs = 15_000,
        token = token
    )
}
