package com.example.core.model

import java.util.concurrent.atomic.AtomicBoolean

enum class DeviceMode(val label: String) {
    DISCONNECTED("DISCONNECTED"),
    BROM("BROM"),
    PRELOADER("PRELOADER"),
    FASTBOOT("FASTBOOT"),
    FASTBOOTD("FASTBOOTD"),
    UNKNOWN_USB("UNKNOWN USB")
}

enum class LogLevel(val tag: String) {
    TX("TX"),
    RX("RX"),
    INFO("INFO"),
    WARN("WARN"),
    ERR("ERR"),
    CANCEL("CANCEL")
}

data class LogEntry(
    val sequence: Long,
    val attemptId: Long,
    val timestampMs: Long,
    val timeText: String,
    val level: LogLevel,
    val code: String,
    val source: String,
    val message: String
)

/**
 * Lightweight thread-safe cancellation flag passed into blocking USB transfers.
 */
class CancellationToken {
    private val cancelled = AtomicBoolean(false)
    val isCancelled: Boolean get() = cancelled.get()

    fun cancel() {
        cancelled.set(true)
    }

    fun throwIfCancelled(message: String = "Cancelled") {
        if (cancelled.get()) {
            throw kotlinx.coroutines.CancellationException(message)
        }
    }
}

sealed interface OperationState {
    data object Idle : OperationState
    data class Running(
        val stage: String,
        val label: String,
        val progress: Float? = null,
        val detail: String = ""
    ) : OperationState
    data class Success(val stage: String, val message: String) : OperationState
    data class Failed(val error: MtkError) : OperationState
}

fun Int.toHex16(): String = "0x%04X".format(this and 0xFFFF)
fun Int.toHex32(): String = "0x%08X".format(this)
fun Long.toHex32(): String = "0x%08X".format(this and 0xFFFFFFFFL)
fun Byte.toHex8(): String = "%02X".format(this.toInt() and 0xFF)

fun ByteArray.toHexString(maxBytes: Int = size, spaced: Boolean = true): String {
    val limit = minOf(size, maxBytes)
    val sb = StringBuilder(limit * 3)
    for (i in 0 until limit) {
        if (spaced && i > 0) sb.append(' ')
        sb.append("%02X".format(this[i].toInt() and 0xFF))
    }
    if (size > maxBytes) sb.append(" … (+${size - maxBytes} B)")
    return sb.toString()
}

fun formatHexDump(data: ByteArray, baseOffset: Long = 0L, bytesPerLine: Int = 16): String {
    val sb = StringBuilder()
    var offset = 0
    while (offset < data.size) {
        val lineLen = minOf(bytesPerLine, data.size - offset)
        sb.append("%04X: ".format(baseOffset + offset))
        for (i in 0 until bytesPerLine) {
            if (i < lineLen) {
                sb.append("%02X ".format(data[offset + i].toInt() and 0xFF))
            } else {
                sb.append("   ")
            }
            if (i == 7) sb.append(' ')
        }
        sb.append(" |")
        for (i in 0 until lineLen) {
            val b = data[offset + i].toInt() and 0xFF
            sb.append(if (b in 0x20..0x7E) b.toChar() else '.')
        }
        sb.append('|')
        if (offset + bytesPerLine < data.size) sb.append('\n')
        offset += bytesPerLine
    }
    return sb.toString()
}

fun formatByteSize(bytes: Long): String {
    if (bytes < 0L) return "Unknown"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KiB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.2f MiB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GiB".format(gb)
}

fun parseFlexibleLong(input: String): Long? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    return try {
        if (trimmed.startsWith("0x", ignoreCase = true)) {
            java.lang.Long.parseUnsignedLong(trimmed.substring(2), 16)
        } else {
            trimmed.toLong()
        }
    } catch (_: NumberFormatException) {
        null
    }
}
