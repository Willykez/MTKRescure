package com.example.core.usb

import com.example.core.model.DeviceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Debounces rapid USB attach/detach churn to prevent UI flicker and triggers an automatic
 * Fastboot `getvar` refresh whenever a device re-enumerates into Fastboot/fastbootd after a reboot.
 */
class ModeRefresh(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 350L,
    private val postRebootQueryDelayMs: Long = 650L,
    private val onStableModeChanged: (previous: DeviceMode, current: DeviceMode, snapshot: UsbDeviceSnapshot) -> Unit,
    private val onAutoQueryFastbootVars: () -> Unit
) {
    private var debounceJob: Job? = null
    private var pendingAutoQueryJob: Job? = null

    @Volatile
    private var stableMode: DeviceMode = DeviceMode.DISCONNECTED

    @Volatile
    private var lastEnumeratedDeviceName: String = ""

    @Volatile
    private var expectingFastbootReenumeration: Boolean = false

    /**
     * Call immediately before issuing `reboot bootloader` / `reboot fastboot` so the next
     * Fastboot/fastbootd enumeration automatically re-reads `getvar` metadata.
     */
    fun notifyFastbootRebootIssued() {
        expectingFastbootReenumeration = true
    }

    fun onSnapshot(snapshot: UsbDeviceSnapshot) {
        val incomingMode = snapshot.mode
        val incomingPath = snapshot.deviceName

        // Fast-path: never delay surfacing MTK BROM/Preloader attaches so tight handshake windows stay zero-latency.
        if (incomingMode.isMtkMode) {
            debounceJob?.cancel()
            val prev = stableMode
            stableMode = incomingMode
            lastEnumeratedDeviceName = incomingPath
            if (prev != incomingMode) {
                onStableModeChanged(prev, incomingMode, snapshot)
            }
            return
        }

        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            val prev = stableMode
            val deviceChanged = incomingPath.isNotBlank() && incomingPath != lastEnumeratedDeviceName
            stableMode = incomingMode
            lastEnumeratedDeviceName = incomingPath

            if (prev != incomingMode) {
                onStableModeChanged(prev, incomingMode, snapshot)
            }

            val shouldQueryFastboot = incomingMode.isFastbootFamily && (
                expectingFastbootReenumeration ||
                    (!prev.isFastbootFamily) ||
                    deviceChanged
                )
            if (shouldQueryFastboot) {
                expectingFastbootReenumeration = false
                pendingAutoQueryJob?.cancel()
                pendingAutoQueryJob = scope.launch {
                    delay(postRebootQueryDelayMs)
                    if (stableMode.isFastbootFamily) {
                        onAutoQueryFastbootVars()
                    }
                }
            }
        }
    }

    fun cancel() {
        debounceJob?.cancel()
        pendingAutoQueryJob?.cancel()
    }
}
