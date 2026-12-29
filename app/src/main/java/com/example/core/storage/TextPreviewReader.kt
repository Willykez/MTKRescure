package com.example.core.storage

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale

sealed interface TextPreviewSource {
    val displayName: String

    data class LocalFile(val file: File, override val displayName: String = file.name) : TextPreviewSource
    data class ContentUri(
        val uri: Uri,
        override val displayName: String,
        val knownSizeBytes: Long = -1L
    ) : TextPreviewSource
    data class InMemoryText(val text: String, override val displayName: String) : TextPreviewSource
}

sealed interface TextPreviewResult {
    data class TextChunk(
        val displayName: String,
        val text: String,
        val bytesLoaded: Long,
        val totalBytes: Long, // -1 if unknown
        val isTruncated: Boolean
    ) : TextPreviewResult

    data class Binary(
        val displayName: String,
        val totalBytes: Long,
        val reason: String = "Binary file — use Magic/Hash Inspector instead"
    ) : TextPreviewResult

    data class Error(
        val displayName: String,
        val message: String
    ) : TextPreviewResult
}

/**
 * Bounded streaming text preview reader (max 256 KB per chunk) with early binary detection.
 * Never loads giant `.img` or `.zip` files into RAM.
 */
object TextPreviewReader {
    const val CHUNK_SIZE_BYTES = 256 * 1024 // 256 KB
    private const val BINARY_PROBE_BYTES = 4096

    private val TEXT_EXTENSIONS = setOf(
        "txt", "log", "prop", "json", "sh", "bat", "cmd", "xml",
        "cfg", "ini", "conf", "md", "csv", "yaml", "yml", "rc",
        "list", "scatter", "edify", "script"
    )

    fun isLikelyTextFile(fileName: String): Boolean {
        val lower = fileName.lowercase(Locale.US)
        if (lower.contains("scatter") || lower.endsWith("/metadata") || lower == "metadata") {
            return true
        }
        val ext = lower.substringAfterLast('.', "")
        if (ext in TEXT_EXTENSIONS) return true
        val base = lower.substringAfterLast('/')
        return base in setOf("build.prop", "default.prop", "updater-script", "android-info.txt")
    }

    fun isBinarySample(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val probeLen = length.coerceAtMost(BINARY_PROBE_BYTES).coerceAtMost(bytes.size)
        if (probeLen <= 0) return false
        var nonPrintable = 0
        for (i in 0 until probeLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true // NUL byte in first 4 KB => binary
            val isControl = b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D
            if (isControl || b == 0x7F) {
                nonPrintable++
            }
        }
        return (nonPrintable.toFloat() / probeLen.toFloat()) > 0.18f
    }

    fun decodeUtf8Safe(bytes: ByteArray, length: Int = bytes.size): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, 0, length.coerceIn(0, bytes.size))).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, 0, length.coerceIn(0, bytes.size), StandardCharsets.UTF_8)
        }
    }

    suspend fun readFile(
        file: File,
        maxBytes: Int = CHUNK_SIZE_BYTES,
        displayName: String = file.name
    ): TextPreviewResult = withContext(Dispatchers.IO) {
        try {
            if (!file.exists() || !file.isFile) {
                return@withContext TextPreviewResult.Error(displayName, "File does not exist.")
            }
            val total = file.length()
            val safeCap = maxBytes.coerceAtLeast(1024).coerceAtMost(2 * 1024 * 1024)
            FileInputStream(file).use { input ->
                readStreamBounded(input, displayName, total, safeCap)
            }
        } catch (e: Exception) {
            TextPreviewResult.Error(displayName, e.message ?: "Unable to read file.")
        }
    }

    suspend fun readNextFileChunk(
        file: File,
        offsetBytes: Long,
        chunkSize: Int = CHUNK_SIZE_BYTES,
        displayName: String = file.name
    ): TextPreviewResult = withContext(Dispatchers.IO) {
        try {
            if (!file.exists() || !file.isFile) {
                return@withContext TextPreviewResult.Error(displayName, "File does not exist.")
            }
            val total = file.length()
            val safeOffset = offsetBytes.coerceIn(0L, total)
            val remaining = (total - safeOffset).coerceAtMost(chunkSize.toLong()).toInt()
            if (remaining <= 0) {
                return@withContext TextPreviewResult.TextChunk(
                    displayName = displayName,
                    text = "",
                    bytesLoaded = total,
                    totalBytes = total,
                    isTruncated = false
                )
            }
            val buf = ByteArray(remaining)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(safeOffset)
                var readTotal = 0
                while (readTotal < remaining) {
                    val n = raf.read(buf, readTotal, remaining - readTotal)
                    if (n < 0) break
                    readTotal += n
                }
                if (safeOffset == 0L && isBinarySample(buf, readTotal)) {
                    return@withContext TextPreviewResult.Binary(displayName, total)
                }
                val loadedEnd = safeOffset + readTotal
                TextPreviewResult.TextChunk(
                    displayName = displayName,
                    text = decodeUtf8Safe(buf, readTotal),
                    bytesLoaded = loadedEnd,
                    totalBytes = total,
                    isTruncated = loadedEnd < total
                )
            }
        } catch (e: Exception) {
            TextPreviewResult.Error(displayName, e.message ?: "Unable to read chunk.")
        }
    }

    suspend fun readUri(
        resolver: ContentResolver,
        uri: Uri,
        displayName: String,
        knownSizeBytes: Long = -1L,
        offsetBytes: Long = 0L,
        maxBytes: Int = CHUNK_SIZE_BYTES
    ): TextPreviewResult = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uri)?.use { input ->
                if (offsetBytes > 0L) {
                    var skipped = 0L
                    while (skipped < offsetBytes) {
                        val s = input.skip(offsetBytes - skipped)
                        if (s <= 0L) {
                            if (input.read() < 0) break
                            skipped++
                        } else {
                            skipped += s
                        }
                    }
                }
                readStreamBounded(
                    input = input,
                    displayName = displayName,
                    totalBytes = knownSizeBytes,
                    maxBytes = maxBytes,
                    offsetBytes = offsetBytes
                )
            } ?: TextPreviewResult.Error(displayName, "Unable to open document stream.")
        } catch (e: Exception) {
            TextPreviewResult.Error(displayName, e.message ?: "Unable to read document.")
        }
    }

    /**
     * Reads at most [maxBytes] from [input] without closing it (caller owns stream lifecycle).
     */
    fun readStreamBounded(
        input: InputStream,
        displayName: String,
        totalBytes: Long = -1L,
        maxBytes: Int = CHUNK_SIZE_BYTES,
        offsetBytes: Long = 0L
    ): TextPreviewResult {
        val out = ByteArrayOutputStream(minOf(maxBytes, 65536))
        val buf = ByteArray(16384)
        var readTotal = 0
        var hasMore = false
        var checkedBinary = false

        while (readTotal < maxBytes) {
            val want = minOf(buf.size, maxBytes - readTotal)
            val n = input.read(buf, 0, want)
            if (n < 0) break
            if (n == 0) continue
            if (!checkedBinary && offsetBytes == 0L) {
                out.write(buf, 0, n)
                readTotal += n
                if (out.size() >= BINARY_PROBE_BYTES || n < want) {
                    val sample = out.toByteArray()
                    if (isBinarySample(sample, sample.size)) {
                        return TextPreviewResult.Binary(displayName, totalBytes)
                    }
                    checkedBinary = true
                }
            } else {
                out.write(buf, 0, n)
                readTotal += n
            }
        }

        val raw = out.toByteArray()
        if (!checkedBinary && offsetBytes == 0L && isBinarySample(raw, raw.size)) {
            return TextPreviewResult.Binary(displayName, totalBytes)
        }

        if (readTotal >= maxBytes) {
            hasMore = if (totalBytes >= 0L) {
                offsetBytes + readTotal < totalBytes
            } else {
                // Peek 1 extra byte to know if stream has more data
                input.read() >= 0
            }
        }

        val bytesLoaded = offsetBytes + readTotal
        return TextPreviewResult.TextChunk(
            displayName = displayName,
            text = decodeUtf8Safe(raw, raw.size),
            bytesLoaded = bytesLoaded,
            totalBytes = totalBytes,
            isTruncated = hasMore
        )
    }
}
