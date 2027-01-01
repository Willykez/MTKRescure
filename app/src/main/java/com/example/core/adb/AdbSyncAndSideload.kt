package com.example.core.adb

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import com.example.core.model.CancellationToken
import com.example.core.state.JobForegroundRegistry
import com.example.core.transfer.TransferProgressSnapshot
import com.example.core.transfer.TransferProgressTracker
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

private const val SYNC_LIST = "LIST"
private const val SYNC_DENT = "DENT"
private const val SYNC_STAT = "STAT"
private const val SYNC_SEND = "SEND"
private const val SYNC_RECV = "RECV"
private const val SYNC_DATA = "DATA"
private const val SYNC_DONE = "DONE"
private const val SYNC_FAIL = "FAIL"
private const val SYNC_QUIT = "QUIT"
private const val FREE_SPACE_RESERVE_BYTES = 32L * 1024L * 1024L

/**
 * Checks whether the first 4 bytes at offset 0 match a ZIP local header (`PK\x03\x04`)
 * or empty archive EOCD (`PK\x05\x06`). Uses positional reads so the channel cursor is untouched.
 */
fun hasValidZipMagic(channel: FileChannel): Boolean {
    val magic = ByteArray(4)
    val bb = ByteBuffer.wrap(magic)
    var readTotal = 0
    while (readTotal < 4) {
        val r = channel.read(bb, readTotal.toLong())
        if (r <= 0) return false
        readTotal += r
    }
    val b0 = magic[0].toInt() and 0xFF
    val b1 = magic[1].toInt() and 0xFF
    val b2 = magic[2].toInt() and 0xFF
    val b3 = magic[3].toInt() and 0xFF
    return b0 == 0x50 && b1 == 0x4B && ((b2 == 0x03 && b3 == 0x04) || (b2 == 0x05 && b3 == 0x06))
}

/**
 * Pure, testable `sideload-host:<totalSize>:<blockSize>` streaming engine operating directly on
 * [AdbWireTransport] + [FileChannel] with zero full-file RAM buffering, positional short-read
 * looping, non-sequential 8-digit block indexing, `DONEDONE` / `FAILFAIL` / `FAIL...` handling,
 * cancellation between chunks, and clean `A_CLSE` teardown.
 */
fun executeSideloadChannel(
    transport: AdbWireTransport,
    localId: Int,
    maxWriteChunk: Int,
    channel: FileChannel,
    totalSize: Long,
    displayName: String,
    blockSize: Int = AdbProtocol.MAX_WRTE_CHUNK,
    token: CancellationToken,
    reportForeground: Boolean = true,
    onProgress: (TransferProgressSnapshot) -> Unit = {},
    onMilestone: (String) -> Unit = {}
): Result<String> {
    if (totalSize <= 0L) {
        return Result.failure(IOException("Sideload package is empty (0 bytes): $displayName"))
    }
    val safeBlock = blockSize.coerceIn(4096, AdbProtocol.MAX_WRTE_CHUNK)
    val service = "sideload-host:$totalSize:$safeBlock\u0000".toByteArray(Charsets.UTF_8)
    transport.writePacket(AdbProtocol.A_OPEN, localId, 0, service)

    val openDeadline = System.currentTimeMillis() + 10_000L
    var remoteId = 0
    while (System.currentTimeMillis() < openDeadline) {
        token.throwIfCancelled("Sideload cancelled")
        val pkt = transport.readPacket(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
        if (pkt.arg1 != localId) continue
        when (pkt.command) {
            AdbProtocol.A_OKAY -> {
                remoteId = pkt.arg0
                break
            }
            AdbProtocol.A_CLSE -> return Result.failure(IOException("Target refused sideload-host stream."))
        }
    }
    if (remoteId == 0) {
        return Result.failure(IOException("Timed out waiting for sideload-host OKAY."))
    }

    val tracker = TransferProgressTracker(totalBytes = totalSize, phase = "Sideload")
    val jobId = "adb_sideload_${displayName}_${System.nanoTime()}"
    val jobTitle = "ADB Sideload: $displayName"
    val hooks = JobForegroundRegistry.current
    if (reportForeground) {
        hooks.onJobStarted(jobId, jobTitle, "Streaming blocks…", isUsbJob = true, onCancel = { token.cancel() })
    }
    onMilestone("Sideload started: $displayName (${totalSize / (1024L * 1024L)} MB, block ${safeBlock / 1024} KiB)")

    var sentBytes = 0L
    var lastMilestoneQuarter = 0
    val cmdBuf = ByteArray(8)
    val readBuf = ByteArray(safeBlock)
    val pending = ByteArrayOutputStream()

    return try {
        while (true) {
            token.throwIfCancelled("Sideload cancelled")
            while (pending.size() < 8) {
                val pkt = transport.readPacket(token, timeoutMs = 2_000, allowTimeout = true) ?: continue
                if (pkt.arg1 != localId && pkt.command != AdbProtocol.A_CLSE) continue
                when (pkt.command) {
                    AdbProtocol.A_WRTE -> {
                        transport.writePacket(AdbProtocol.A_OKAY, localId, remoteId, ByteArray(0))
                        pending.write(pkt.data)
                    }
                    AdbProtocol.A_CLSE -> {
                        val msg = "Target closed sideload stream unexpectedly."
                        if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, msg)
                        onMilestone("FAIL $msg")
                        return Result.failure(IOException(msg))
                    }
                }
            }
            val all = pending.toByteArray()
            System.arraycopy(all, 0, cmdBuf, 0, 8)
            pending.reset()
            if (all.size > 8) pending.write(all, 8, all.size - 8)

            val cmd = String(cmdBuf, Charsets.US_ASCII)
            when {
                cmd == "DONEDONE" -> {
                    onProgress(tracker.update(totalSize))
                    runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
                    val doneMsg = "Sideload completed ($displayName)."
                    if (reportForeground) hooks.onJobFinished(jobId, jobTitle, true, doneMsg)
                    onMilestone("DONEDONE • $doneMsg")
                    return Result.success(doneMsg)
                }
                cmd == "FAILFAIL" || cmd.startsWith("FAIL") -> {
                    val trailing = if (pending.size() > 0) {
                        String(pending.toByteArray(), Charsets.UTF_8).trim().trimEnd('\u0000')
                    } else {
                        ""
                    }
                    runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
                    val detail = when {
                        cmd == "FAILFAIL" && trailing.isNotBlank() -> trailing
                        cmd == "FAILFAIL" -> "Target recovery rejected or aborted sideload (FAILFAIL)."
                        else -> (cmd.removePrefix("FAIL") + trailing).trim().ifBlank { "Sideload failed ($cmd)." }
                    }
                    if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, detail)
                    onMilestone("FAIL $detail")
                    return Result.failure(IOException(detail))
                }
                else -> {
                    val blockIdx = cmd.trim().toLongOrNull() ?: run {
                        runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
                        val msg = "Unknown sideload request: '$cmd'"
                        if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, msg)
                        onMilestone("FAIL $msg")
                        return Result.failure(IOException(msg))
                    }
                    val offset = blockIdx * safeBlock.toLong()
                    if (offset < 0L || offset >= totalSize) {
                        runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
                        val msg = "Out-of-range sideload block index: $blockIdx"
                        if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, msg)
                        onMilestone("FAIL $msg")
                        return Result.failure(IOException(msg))
                    }
                    val want = minOf(safeBlock.toLong(), totalSize - offset).toInt()
                    val bb = ByteBuffer.wrap(readBuf, 0, want)
                    var readTotal = 0
                    while (readTotal < want) {
                        val r = channel.read(bb, offset + readTotal)
                        if (r <= 0) break
                        readTotal += r
                    }
                    if (readTotal <= 0) {
                        runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
                        val msg = "Short/empty read at offset $offset for sideload block $blockIdx."
                        if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, msg)
                        onMilestone("FAIL $msg")
                        return Result.failure(IOException(msg))
                    }
                    writeStreamChunkWithTransport(
                        transport = transport,
                        localId = localId,
                        remoteId = remoteId,
                        data = readBuf,
                        length = readTotal,
                        maxChunk = maxWriteChunk,
                        token = token
                    )
                    sentBytes = (sentBytes + readTotal).coerceAtMost(totalSize)
                    val snap = tracker.update(sentBytes)
                    val quarter = ((snap.fraction * 4f).toInt()).coerceIn(0, 4)
                    if (quarter > lastMilestoneQuarter && quarter < 4) {
                        lastMilestoneQuarter = quarter
                        onMilestone("Sideload ${quarter * 25}%% • %.1f MB/s".format(snap.speedMBps))
                    }
                    if (reportForeground) {
                        hooks.onJobProgress(
                            jobId = jobId,
                            title = jobTitle,
                            detail = snap.phase,
                            bytesDone = snap.bytesDone,
                            totalBytes = snap.totalBytes,
                            speedMBps = snap.speedMBps,
                            etaSeconds = snap.etaSeconds
                        )
                    }
                    onProgress(snap)
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        Result.failure(IOException("Sideload stream ended unexpectedly."))
    } catch (ce: kotlinx.coroutines.CancellationException) {
        runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
        if (reportForeground) hooks.onJobCancelled(jobId, jobTitle, "Sideload cancelled.")
        onMilestone("Sideload cancelled by user.")
        throw ce
    } catch (e: Exception) {
        runCatching { transport.writePacket(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0)) }
        val msg = e.message ?: "Sideload failed."
        if (reportForeground) hooks.onJobFinished(jobId, jobTitle, false, msg)
        onMilestone("FAIL $msg")
        Result.failure(e)
    }
}

/**
 * ADB `sync:` (LIST / STAT / SEND / RECV / QUIT) and `sideload-host` extensions on [AdbProtocol].
 */
fun AdbProtocol.syncList(remotePath: String, token: CancellationToken): List<AdbRemoteEntry> {
    return withSyncStream(token) { stream ->
        val pathBytes = remotePath.toByteArray(Charsets.UTF_8)
        stream.sendSyncHeader(SYNC_LIST, pathBytes.size)
        stream.writeAll(pathBytes)

        val entries = mutableListOf<AdbRemoteEntry>()
        val hdr = ByteArray(20)
        while (true) {
            token.throwIfCancelled("ADB LIST cancelled")
            stream.readFully(hdr, 0, 4)
            val id = String(hdr, 0, 4, Charsets.US_ASCII)
            when (id) {
                SYNC_DENT -> {
                    stream.readFully(hdr, 0, 16)
                    val bb = ByteBuffer.wrap(hdr, 0, 16).order(ByteOrder.LITTLE_ENDIAN)
                    val mode = bb.int
                    val size = bb.int.toLong() and 0xFFFFFFFFL
                    val mtime = bb.int.toLong() and 0xFFFFFFFFL
                    val nameLen = bb.int.coerceIn(0, 4096)
                    val nameBytes = ByteArray(nameLen)
                    stream.readFully(nameBytes, 0, nameLen)
                    val name = String(nameBytes, Charsets.UTF_8)
                    if (name != "." && name != "..") {
                        val fullPath = if (remotePath.endsWith("/")) "$remotePath$name" else "$remotePath/$name"
                        entries.add(AdbRemoteEntry(name, fullPath, mode, size, mtime))
                    }
                }
                SYNC_DONE -> {
                    stream.readFully(hdr, 0, 16)
                    break
                }
                SYNC_FAIL -> {
                    stream.readFully(hdr, 0, 4)
                    val len = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(0, 4096)
                    val msgBytes = ByteArray(len)
                    stream.readFully(msgBytes, 0, len)
                    throw IOException("ADB LIST failed: ${String(msgBytes, Charsets.UTF_8)}")
                }
                else -> throw IOException("Unexpected sync LIST response: $id")
            }
        }
        entries.sortedWith(compareBy<AdbRemoteEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }
}

fun AdbProtocol.syncStat(remotePath: String, token: CancellationToken): AdbRemoteEntry? {
    return withSyncStream(token) { stream ->
        val pathBytes = remotePath.toByteArray(Charsets.UTF_8)
        stream.sendSyncHeader(SYNC_STAT, pathBytes.size)
        stream.writeAll(pathBytes)
        val hdr = ByteArray(16)
        stream.readFully(hdr, 0, 16)
        val id = String(hdr, 0, 4, Charsets.US_ASCII)
        if (id != SYNC_STAT) return@withSyncStream null
        val bb = ByteBuffer.wrap(hdr, 4, 12).order(ByteOrder.LITTLE_ENDIAN)
        val mode = bb.int
        val size = bb.int.toLong() and 0xFFFFFFFFL
        val mtime = bb.int.toLong() and 0xFFFFFFFFL
        if (mode == 0 && size == 0L && mtime == 0L) null
        else AdbRemoteEntry(remotePath.substringAfterLast('/'), remotePath, mode, size, mtime)
    }
}

fun AdbProtocol.syncPush(
    localFile: File,
    remotePath: String,
    token: CancellationToken,
    onProgress: (TransferProgressSnapshot) -> Unit = {}
) {
    val total = localFile.length()
    val tracker = TransferProgressTracker(totalBytes = total, phase = "ADB Push")
    withSyncStream(token) { stream ->
        val spec = "$remotePath,0644".toByteArray(Charsets.UTF_8)
        stream.sendSyncHeader(SYNC_SEND, spec.size)
        stream.writeAll(spec)

        val buf = ByteArray(AdbProtocol.MAX_WRTE_CHUNK)
        var sent = 0L
        FileInputStream(localFile).use { input ->
            while (true) {
                token.throwIfCancelled("ADB Push cancelled")
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                stream.sendSyncHeader(SYNC_DATA, n)
                stream.writeAll(buf, 0, n)
                sent += n
                onProgress(tracker.update(sent))
            }
        }
        val mtimeSec = (localFile.lastModified() / 1000L).toInt()
        stream.sendSyncHeader(SYNC_DONE, mtimeSec)
        stream.flushOut()

        val resp = ByteArray(8)
        stream.readFully(resp, 0, 8)
        val id = String(resp, 0, 4, Charsets.US_ASCII)
        if (id == SYNC_FAIL) {
            val len = ByteBuffer.wrap(resp, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(0, 4096)
            val msg = ByteArray(len)
            stream.readFully(msg, 0, len)
            throw IOException("ADB Push failed: ${String(msg, Charsets.UTF_8)}")
        }
    }
}

fun AdbProtocol.syncPullToStream(
    remotePath: String,
    outputStream: OutputStream,
    expectedSize: Long = 0L,
    maxBytes: Long = Long.MAX_VALUE,
    freeSpaceDir: File? = null,
    token: CancellationToken,
    onProgress: (TransferProgressSnapshot) -> Unit = {}
): Long {
    if (freeSpaceDir != null && expectedSize > 0L) {
        val probe = if (freeSpaceDir.exists()) freeSpaceDir else freeSpaceDir.parentFile
        if (probe != null) {
            val avail = runCatching { StatFs(probe.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
            if (avail < expectedSize + FREE_SPACE_RESERVE_BYTES) {
                throw IOException("Not enough free storage on phone for pull.")
            }
        }
    }
    val tracker = TransferProgressTracker(totalBytes = expectedSize, phase = "ADB Pull")
    return withSyncStream(token) { stream ->
        val pathBytes = remotePath.toByteArray(Charsets.UTF_8)
        stream.sendSyncHeader(SYNC_RECV, pathBytes.size)
        stream.writeAll(pathBytes)

        val hdr = ByteArray(8)
        val chunk = ByteArray(AdbProtocol.MAX_WRTE_CHUNK)
        var total = 0L
        while (true) {
            token.throwIfCancelled("ADB Pull cancelled")
            stream.readFully(hdr, 0, 8)
            val id = String(hdr, 0, 4, Charsets.US_ASCII)
            val len = ByteBuffer.wrap(hdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            when (id) {
                SYNC_DATA -> {
                    var rem = len.coerceAtLeast(0)
                    while (rem > 0) {
                        val want = minOf(rem, chunk.size)
                        stream.readFully(chunk, 0, want)
                        val writable = minOf(want.toLong(), (maxBytes - total).coerceAtLeast(0L)).toInt()
                        if (writable > 0) outputStream.write(chunk, 0, writable)
                        total += want
                        rem -= want
                        if (total >= maxBytes) return@withSyncStream maxBytes
                    }
                    onProgress(tracker.update(total))
                }
                SYNC_DONE -> break
                SYNC_FAIL -> {
                    val msgBytes = ByteArray(len.coerceIn(0, 4096))
                    stream.readFully(msgBytes, 0, msgBytes.size)
                    throw IOException("ADB Pull failed: ${String(msgBytes, Charsets.UTF_8)}")
                }
                else -> throw IOException("Unexpected sync RECV response: $id")
            }
        }
        outputStream.flush()
        total
    }
}

/**
 * Streams a SAF `content://` or `file://` `.zip` URI via `ContentResolver.openFileDescriptor`
 * and [FileChannel] with zero full-file RAM buffering and `.zip` magic verification.
 */
fun AdbProtocol.sideloadUri(
    contentResolver: ContentResolver,
    uri: Uri,
    displayName: String,
    expectedSize: Long = -1L,
    blockSize: Int = AdbProtocol.MAX_WRTE_CHUNK,
    token: CancellationToken,
    onProgress: (TransferProgressSnapshot) -> Unit = {},
    onMilestone: (String) -> Unit = {}
): Result<String> {
    val transport = currentTransport()
        ?: return Result.failure(IOException("ADB USB connection closed."))
    val pfd = runCatching { contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        ?: return Result.failure(IOException("Unable to open selected package: $displayName"))

    return pfd.use { descriptor ->
        FileInputStream(descriptor.fileDescriptor).use { fis ->
            val channel = fis.channel
            val statSize = descriptor.statSize
            val totalSize = when {
                statSize > 0L -> statSize
                expectedSize > 0L -> expectedSize
                else -> runCatching { channel.size() }.getOrDefault(0L)
            }
            if (totalSize <= 0L) {
                return@use Result.failure(IOException("Sideload package is empty or size unknown: $displayName"))
            }
            if (!hasValidZipMagic(channel)) {
                return@use Result.failure(IOException("Selected file is not a valid .zip archive (bad PK magic): $displayName"))
            }
            executeSideloadChannel(
                transport = transport,
                localId = allocateLocalId(),
                maxWriteChunk = currentWriteLimit(),
                channel = channel,
                totalSize = totalSize,
                displayName = displayName,
                blockSize = blockSize,
                token = token,
                onProgress = onProgress,
                onMilestone = onMilestone
            )
        }
    }
}

/**
 * Executes `sideload-host:<totalSize>:<blockSize>` streaming requested 8-digit blocks
 * from a local [File] via [FileChannel] until `"DONEDONE"` or `"FAIL"`.
 */
fun AdbProtocol.sideload(
    file: File,
    blockSize: Int = AdbProtocol.MAX_WRTE_CHUNK,
    token: CancellationToken,
    onProgress: (TransferProgressSnapshot) -> Unit = {},
    onMilestone: (String) -> Unit = {}
): Result<String> {
    if (!file.exists() || !file.canRead()) {
        return Result.failure(IOException("Sideload package is unreadable: ${file.name}"))
    }
    val transport = currentTransport()
        ?: return Result.failure(IOException("ADB USB connection closed."))
    val totalSize = file.length()
    if (totalSize <= 0L) {
        return Result.failure(IOException("Sideload package is empty (0 bytes): ${file.name}"))
    }
    return FileInputStream(file).channel.use { channel ->
        if (!hasValidZipMagic(channel)) {
            return@use Result.failure(IOException("Selected file is not a valid .zip archive (bad PK magic): ${file.name}"))
        }
        executeSideloadChannel(
            transport = transport,
            localId = allocateLocalId(),
            maxWriteChunk = currentWriteLimit(),
            channel = channel,
            totalSize = totalSize,
            displayName = file.name,
            blockSize = blockSize,
            token = token,
            onProgress = onProgress,
            onMilestone = onMilestone
        )
    }
}

private fun <T> AdbProtocol.withSyncStream(token: CancellationToken, block: (AdbSyncStream) -> T): T {
    val localId = allocateLocalId()
    sendPacketInternal(AdbProtocol.A_OPEN, localId, 0, "sync:\u0000".toByteArray(Charsets.US_ASCII))
    val remoteId = awaitOpenOkayInternal(localId, token)
    val stream = AdbSyncStream(this, localId, remoteId, token)
    return try {
        block(stream)
    } finally {
        runCatching {
            stream.sendSyncHeader(SYNC_QUIT, 0)
            stream.flushOut()
            sendPacketInternal(AdbProtocol.A_CLSE, localId, remoteId, ByteArray(0))
        }
    }
}

private class AdbSyncStream(
    private val protocol: AdbProtocol,
    private val localId: Int,
    private val remoteId: Int,
    private val token: CancellationToken
) {
    private var inPos = 0
    private var inArr = ByteArray(0)
    private val outBuf = ByteArrayOutputStream(protocol.currentWriteLimit())

    fun sendSyncHeader(id: String, arg: Int) {
        val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        b.put(id.toByteArray(Charsets.US_ASCII), 0, 4)
        b.putInt(arg)
        writeAll(b.array())
    }

    fun writeAll(data: ByteArray, offset: Int = 0, len: Int = data.size) {
        var pos = offset
        val end = offset + len
        val limit = protocol.currentWriteLimit()
        while (pos < end) {
            val space = limit - outBuf.size()
            val take = minOf(space, end - pos)
            outBuf.write(data, pos, take)
            pos += take
            if (outBuf.size() >= limit) flushOut()
        }
    }

    fun flushOut() {
        if (outBuf.size() == 0) return
        val bytes = outBuf.toByteArray()
        outBuf.reset()
        protocol.writeStreamChunkInternal(localId, remoteId, bytes, bytes.size, token)
    }

    fun readFully(dst: ByteArray, offset: Int, len: Int) {
        flushOut()
        var copied = 0
        while (copied < len) {
            token.throwIfCancelled("ADB Sync read cancelled")
            val avail = inArr.size - inPos
            if (avail > 0) {
                val take = minOf(avail, len - copied)
                System.arraycopy(inArr, inPos, dst, offset + copied, take)
                inPos += take
                copied += take
            } else {
                val pkt = protocol.readPacketInternal(token, timeoutMs = 5_000, allowTimeout = false)
                    ?: throw IOException("ADB Sync read timed out.")
                when (pkt.command) {
                    AdbProtocol.A_WRTE -> if (pkt.arg1 == localId) {
                        protocol.sendPacketInternal(AdbProtocol.A_OKAY, localId, remoteId, ByteArray(0))
                        inArr = pkt.data
                        inPos = 0
                    }
                    AdbProtocol.A_CLSE -> throw IOException("ADB Sync stream closed by target.")
                }
            }
        }
    }
}
