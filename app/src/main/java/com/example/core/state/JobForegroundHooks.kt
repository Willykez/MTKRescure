package com.example.core.state

/**
 * Standardized foreground-job lifecycle hooks emitted by long-running engines
 * (`InstallPlanEngine`, `AdbProtocol`, `FastbootEngine`, `ZipTools`).
 *
 * Inside the pure-Kotlin AI Studio build, [NoOpJobForegroundHooks] is active by default.
 * After exporting to GitHub, register a real Android `TransferForegroundService`
 * implementation via [JobForegroundRegistry.install] to show live progress notifications
 * with a Cancel action wired straight to the active job token.
 */
interface JobForegroundHooks {
    fun onJobStarted(
        jobId: String,
        title: String,
        detail: String = "",
        isUsbJob: Boolean = false,
        onCancel: (() -> Unit)? = null
    )

    fun onJobProgress(
        jobId: String,
        title: String,
        detail: String,
        bytesDone: Long,
        totalBytes: Long,
        speedMBps: Double? = null,
        etaSeconds: Long? = null
    )

    fun onJobFinished(
        jobId: String,
        title: String,
        success: Boolean,
        message: String
    )

    fun onJobCancelled(
        jobId: String,
        title: String,
        message: String = "Cancelled by user."
    )
}

/**
 * Safe no-op default used when no Android Foreground Service is attached.
 */
object NoOpJobForegroundHooks : JobForegroundHooks {
    override fun onJobStarted(
        jobId: String,
        title: String,
        detail: String,
        isUsbJob: Boolean,
        onCancel: (() -> Unit)?
    ) = Unit

    override fun onJobProgress(
        jobId: String,
        title: String,
        detail: String,
        bytesDone: Long,
        totalBytes: Long,
        speedMBps: Double?,
        etaSeconds: Long?
    ) = Unit

    override fun onJobFinished(
        jobId: String,
        title: String,
        success: Boolean,
        message: String
    ) = Unit

    override fun onJobCancelled(
        jobId: String,
        title: String,
        message: String
    ) = Unit
}

/**
 * Global hook registry connecting pure-Kotlin transfer engines to an optional
 * Android Foreground Service implementation post-export.
 */
object JobForegroundRegistry {
    @Volatile
    var current: JobForegroundHooks = NoOpJobForegroundHooks
        private set

    fun install(hooks: JobForegroundHooks) {
        current = hooks
    }

    fun reset() {
        current = NoOpJobForegroundHooks
    }
}
