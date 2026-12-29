package com.example.core.log

import com.example.core.model.AttemptSummary
import com.example.core.model.LogEntry
import com.example.core.model.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class EventLogger(
    private val maxEntries: Int = 2500
) {
    private val seq = AtomicLong(1L)
    private val attemptCounter = AtomicLong(0L)
    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    private val _currentAttemptId = MutableStateFlow(0L)
    val currentAttemptId: StateFlow<Long> = _currentAttemptId.asStateFlow()

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _attemptEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val attemptEntries: StateFlow<List<LogEntry>> = _attemptEntries.asStateFlow()

    private val _attemptHistory = MutableStateFlow<List<AttemptSummary>>(emptyList())
    val attemptHistory: StateFlow<List<AttemptSummary>> = _attemptHistory.asStateFlow()

    @Volatile
    private var currentAttemptStartMs: Long = 0L

    @Volatile
    private var currentAttemptFirstTxLatencyMs: Long? = null

    fun nowTimeText(): String = timeFormat.get()?.format(Date(System.currentTimeMillis())) ?: ""

    fun startAttempt(label: String): Long {
        val id = attemptCounter.incrementAndGet()
        currentAttemptStartMs = System.currentTimeMillis()
        currentAttemptFirstTxLatencyMs = null
        _currentAttemptId.value = id
        _attemptEntries.value = emptyList()
        log(LogLevel.INFO, "ATTEMPT", "=== Attempt #$id started: $label ===", code = "START", attemptIdOverride = id)
        return id
    }

    fun recordFirstTxLatencyIfUnset(latencyMs: Long) {
        if (currentAttemptFirstTxLatencyMs == null && latencyMs >= 0L) {
            currentAttemptFirstTxLatencyMs = latencyMs
        }
    }

    fun currentAttemptDurationMs(): Long? {
        val start = currentAttemptStartMs
        return if (start > 0L) (System.currentTimeMillis() - start).coerceAtLeast(0L) else null
    }

    fun enrichAndStoreSummary(summary: AttemptSummary): AttemptSummary {
        val enriched = summary.copy(
            durationMs = summary.durationMs ?: currentAttemptDurationMs(),
            firstTxLatencyMs = summary.firstTxLatencyMs ?: currentAttemptFirstTxLatencyMs
        )
        _attemptHistory.update { list ->
            val withoutSame = list.filterNot { it.attemptId == enriched.attemptId }
            (listOf(enriched) + withoutSame).take(20)
        }
        return enriched
    }

    fun log(
        level: LogLevel,
        source: String,
        message: String,
        code: String = level.tag,
        attemptIdOverride: Long? = null
    ) {
        val now = System.currentTimeMillis()
        val timeText = timeFormat.get()?.format(Date(now)) ?: ""
        val activeAttempt = attemptIdOverride ?: _currentAttemptId.value
        val entry = LogEntry(
            sequence = seq.getAndIncrement(),
            attemptId = activeAttempt,
            timestampMs = now,
            timeText = timeText,
            level = level,
            code = code,
            source = source,
            message = message
        )
        _entries.update { current ->
            if (current.size >= maxEntries) {
                current.subList(current.size - maxEntries + 1, current.size) + entry
            } else {
                current + entry
            }
        }
        if (activeAttempt > 0L && activeAttempt == _currentAttemptId.value) {
            _attemptEntries.update { current ->
                if (current.size >= 500) {
                    current.subList(current.size - 499, current.size) + entry
                } else {
                    current + entry
                }
            }
        }
    }

    fun info(source: String, message: String, code: String = "INFO") =
        log(LogLevel.INFO, source, message, code = code)

    fun warn(source: String, message: String, code: String = "WARN") =
        log(LogLevel.WARN, source, message, code = code)

    fun error(source: String, message: String, code: String = "ERR") =
        log(LogLevel.ERR, source, message, code = code)

    fun tx(source: String, message: String, code: String = "TX") =
        log(LogLevel.TX, source, message, code = code)

    fun rx(source: String, message: String, code: String = "RX") =
        log(LogLevel.RX, source, message, code = code)

    fun cancel(source: String, message: String, code: String = "USER_CANCELLED") =
        log(LogLevel.CANCEL, source, message, code = code)

    fun clear() {
        _entries.value = emptyList()
        _attemptEntries.value = emptyList()
        _attemptHistory.value = emptyList()
    }

    fun formatLine(entry: LogEntry): String =
        "${entry.timeText}  @LOG  ${entry.code}  ${entry.source}  ${entry.message}"

    fun exportAttemptReport(summary: AttemptSummary?, attemptIdFilter: Long? = null): String {
        val sb = StringBuilder()
        sb.appendLine("# MtkRescue Attempt Report")
        if (summary != null) {
            sb.appendLine("STATUS: ${summary.status.label}")
            sb.appendLine("CODE: ${summary.code}")
            sb.appendLine("STAGE: ${summary.stage}")
            sb.appendLine("TITLE: ${summary.title}")
            sb.appendLine("DETAIL: ${summary.detail}")
            sb.appendLine("NEXT_STEP: ${summary.nextStep}")
            summary.durationMs?.let { sb.appendLine("DURATION_MS: $it") }
            summary.firstTxLatencyMs?.let { sb.appendLine("FIRST_TX_LATENCY_MS: $it") }
            sb.appendLine("TIME: ${summary.timestampText}")
        } else {
            sb.appendLine("STATUS: NO_ATTEMPT_RECORDED")
        }
        sb.appendLine()
        sb.appendLine("# RECENT EVENTS (THIS ATTEMPT)")
        val list = if (attemptIdFilter != null && attemptIdFilter > 0L) {
            _entries.value.filter { it.attemptId == attemptIdFilter }
        } else if (attemptIdFilter == -1L) {
            _entries.value
        } else {
            _attemptEntries.value
        }
        for (entry in list) {
            sb.appendLine(formatLine(entry))
        }
        return sb.toString()
    }

    fun exportText(summary: AttemptSummary? = null): String {
        val snapshot = _entries.value
        val sb = StringBuilder(snapshot.size * 96 + 256)
        sb.appendLine("# MtkRescue Structured Diagnostic Log")
        sb.appendLine("# Entries: ${snapshot.size}")
        if (summary != null) {
            sb.appendLine("# Final Attempt #${summary.attemptId}: ${summary.status.label} | ${summary.code} | stage=${summary.stage}")
            summary.durationMs?.let { sb.appendLine("# Duration: ${it}ms") }
            summary.firstTxLatencyMs?.let { sb.appendLine("# First TX Latency: ${it}ms") }
            sb.appendLine("# Detail: ${summary.detail}")
        }
        sb.appendLine()
        for (entry in snapshot) {
            sb.appendLine(formatLine(entry))
        }
        return sb.toString()
    }
}
