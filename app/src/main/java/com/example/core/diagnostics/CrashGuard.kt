package com.example.core.diagnostics

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Snapshot of the latest unread crash report persisted on disk.
 */
data class CrashReportInfo(
    val fileName: String,
    val filePath: String,
    val timestampMs: Long,
    val summaryLine: String,
    val fullText: String
)

/**
 * Thread-safe global uncaught exception recorder.
 *
 * - Installs once and chains cleanly to the previous default handler.
 * - Stores compact plain-text reports in `filesDir/crash_reports/` (keeps newest 10).
 * - Never throws from inside the uncaught exception handler.
 */
object CrashGuard {
    private const val DIR_NAME = "crash_reports"
    private const val MAX_REPORTS = 10
    private const val PREFS_NAME = "mtkrescue_crash_guard"
    private const val KEY_DISMISSED_FILE = "last_dismissed_report_name"

    private val installed = AtomicBoolean(false)

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Volatile
    private var contextProvider: (() -> Context)? = null

    @Volatile
    private var stageProvider: (() -> String)? = null

    @Volatile
    private var attemptSummaryProvider: (() -> String)? = null

    @Volatile
    private var appVersionLabel: String = "unknown"

    fun install(
        context: Context,
        stageProvider: () -> String = { "IDLE" },
        attemptSummaryProvider: () -> String = { "none" }
    ) {
        val appCtx = context.applicationContext
        this.contextProvider = { appCtx }
        this.stageProvider = stageProvider
        this.attemptSummaryProvider = attemptSummaryProvider
        this.appVersionLabel = readAppVersion(appCtx)

        if (!installed.compareAndSet(false, true)) {
            return
        }

        val existing = Thread.getDefaultUncaughtExceptionHandler()
        previousHandler = existing
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashReportSafe(appCtx, thread, throwable)
            } catch (_: Throwable) {
                // Never crash inside the crash handler itself.
            } finally {
                val prev = previousHandler
                if (prev != null && prev !== Thread.getDefaultUncaughtExceptionHandler()) {
                    prev.uncaughtException(thread, throwable)
                }
            }
        }
    }

    /**
     * Updates dynamic context suppliers after ViewModel initialization without reinstalling the handler.
     */
    fun attachDiagnosticsProviders(
        stageProvider: () -> String,
        attemptSummaryProvider: () -> String
    ) {
        this.stageProvider = stageProvider
        this.attemptSummaryProvider = attemptSummaryProvider
    }

    private fun readAppVersion(context: Context): String = try {
        val pm = context.packageManager
        val pInfo = pm.getPackageInfo(context.packageName, 0)
        val versionName = pInfo.versionName ?: "1.0"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pInfo.versionCode.toLong()
        }
        "$versionName ($versionCode)"
    } catch (_: Throwable) {
        "unknown"
    }

    private fun reportsDir(context: Context): File {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun writeCrashReportSafe(context: Context, thread: Thread, throwable: Throwable) {
        val nowMs = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(nowMs))
        val readableTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(nowMs))

        val dir = reportsDir(context)
        val outFile = File(dir, "crash_$stamp.txt")

        val stackWriter = StringWriter(1024)
        PrintWriter(stackWriter).use { pw -> throwable.printStackTrace(pw) }

        val stage = try { stageProvider?.invoke() ?: "UNKNOWN" } catch (_: Throwable) { "UNKNOWN" }
        val attempt = try { attemptSummaryProvider?.invoke() ?: "unavailable" } catch (_: Throwable) { "unavailable" }
        val exceptionLine = "${throwable::class.java.simpleName}: ${throwable.message ?: "(no message)"}"

        val report = buildString {
            appendLine("MtkRescue Crash Report")
            appendLine("Timestamp: $readableTime")
            appendLine("App Version: $appVersionLabel")
            appendLine("Android API: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE ?: "?"})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            @Suppress("DEPRECATION")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine("Last Active Stage: $stage")
            appendLine("Last Attempt: $attempt")
            appendLine("Exception: $exceptionLine")
            appendLine()
            appendLine("--- STACK TRACE ---")
            append(stackWriter.toString())
        }

        outFile.writeText(report, Charsets.UTF_8)
        pruneOldReports(dir)
    }

    internal fun pruneOldReports(dir: File, keepCount: Int = MAX_REPORTS) {
        try {
            val files = dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".txt") }
                ?: return
            if (files.size <= keepCount) return
            files.sortedByDescending { it.lastModified() }
                .drop(keepCount)
                .forEach { old ->
                    runCatching { old.delete() }
                }
        } catch (_: Throwable) {
            // Best-effort cleanup only.
        }
    }

    fun getLatestUnreadReport(context: Context): CrashReportInfo? {
        return try {
            val dir = File(context.filesDir, DIR_NAME)
            if (!dir.isDirectory) return null
            val latest = dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".txt") }
                ?.maxByOrNull { it.lastModified() }
                ?: return null

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dismissed = prefs.getString(KEY_DISMISSED_FILE, null)
            if (dismissed == latest.name) return null

            val text = latest.readText(Charsets.UTF_8)
            val exLine = text.lineSequence()
                .firstOrNull { it.startsWith("Exception: ") }
                ?.removePrefix("Exception: ")
                ?.take(120)
                ?: "Unexpected error recorded"

            CrashReportInfo(
                fileName = latest.name,
                filePath = latest.absolutePath,
                timestampMs = latest.lastModified(),
                summaryLine = exLine,
                fullText = text
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun markDismissed(context: Context, fileName: String) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_DISMISSED_FILE, fileName).apply()
        }
    }

    fun listReports(context: Context): List<File> {
        return try {
            val dir = File(context.filesDir, DIR_NAME)
            if (!dir.isDirectory) return emptyList()
            dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".txt") }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
