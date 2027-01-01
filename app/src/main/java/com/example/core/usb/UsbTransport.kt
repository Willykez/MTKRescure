package com.example.core.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.core.log.EventLogger
import com.example.core.model.CancellationToken
import com.example.core.model.DeviceMode
import com.example.core.model.MtkError
import com.example.core.model.toHex16
import com.example.core.model.toHexString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class UsbDetachedException(message: String) : IOException(message)

data class UsbDeviceSnapshot(
    val deviceName: String = "",
    val vendorId: Int = 0,
    val productId: Int = 0,
    val manufacturer: String? = null,
    val productName: String? = null,
    val serialNumber: String? = null,
    val mode: DeviceMode = DeviceMode.DISCONNECTED,
    val hasPermission: Boolean = false,
    val isConnected: Boolean = false,
    val interfaceId: Int? = null,
    val interfaceClass: Int? = null,
    val interfaceSubclass: Int? = null,
    val interfaceProtocol: Int? = null,
    val controlInterfaceId: Int? = null,
    val controlInterfaceClass: Int? = null,
    val endpointInAddress: Int? = null,
    val endpointInMaxPacket: Int? = null,
    val endpointOutAddress: Int? = null,
    val endpointOutMaxPacket: Int? = null,
    val speedLabel: String = "Unknown",
    val fileDescriptor: Int? = null,
    val cdcConfigured: Boolean = false,
    val deviceClass: Int = 0,
    val interfaceCount: Int = 0,
    val matchedDeviceCount: Int = 0
)

class UsbTransport(
    private val context: Context,
    private val logger: EventLogger
) {
    companion object {
        const val MTK_VID = 0x0E8D
        const val MTK_BROM_PID = 0x0003
        const val MTK_PRELOADER_PID = 0x2000

        const val FASTBOOT_CLASS = 0xFF
        const val FASTBOOT_SUBCLASS = 0x42
        const val FASTBOOT_PROTOCOL = 0x03

        const val STAGE_DEVICE_DETACHED = "DEVICE_DETACHED"

        // USB CDC-ACM setup constants
        private const val CDC_REQ_TYPE_CLASS_IF = 0x21
        private const val CDC_SET_LINE_CODING = 0x20
        private const val CDC_SET_CONTROL_LINE_STATE = 0x22
        private const val CDC_CONTROL_DTR_RTS = 0x03
        private const val DEFAULT_CHUNK_SIZE = 65536
    }

    private val permissionAction: String = "${context.packageName}.USB_PERMISSION"

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val ioLock = ReentrantLock()

    val detachedFlag = AtomicBoolean(false)
    private val activeTransferCount = AtomicInteger(0)
    private val lastAttachElapsedMs = AtomicLong(0L)
    private val attachEpoch = AtomicLong(0L)

    @Volatile
    private var lastAttachDeviceName: String? = null

    @Volatile
    private var activeDevice: UsbDevice? = null

    @Volatile
    private var activeConnection: UsbDeviceConnection? = null

    @Volatile
    private var activeInterface: UsbInterface? = null

    @Volatile
    private var controlInterface: UsbInterface? = null

    @Volatile
    private var endpointIn: UsbEndpoint? = null

    @Volatile
    private var endpointOut: UsbEndpoint? = null

    @Volatile
    private var pendingPermissionDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingPermissionDeviceName: String? = null

    @Volatile
    private var receiverRegistered = false

    @Volatile
    var onMtkDeviceAttached: ((device: UsbDevice, mode: DeviceMode, attachElapsedMs: Long, epoch: Long) -> Unit)? = null

    @Volatile
    var onMtkPermissionGranted: ((device: UsbDevice, mode: DeviceMode, attachElapsedMs: Long) -> Unit)? = null

    @Volatile
    var onActiveDeviceDetached: ((device: UsbDevice, stage: String) -> Unit)? = null

    private val _snapshot = MutableStateFlow(UsbDeviceSnapshot())
    val snapshot: StateFlow<UsbDeviceSnapshot> = _snapshot.asStateFlow()

    private val _allDevices = MutableStateFlow<List<UsbDeviceSnapshot>>(emptyList())
    val allDevices: StateFlow<List<UsbDeviceSnapshot>> = _allDevices.asStateFlow()

    val isOpen: Boolean
        get() = !detachedFlag.get() && activeConnection != null && endpointIn != null && endpointOut != null

    val isDetached: Boolean
        get() = detachedFlag.get()

    val currentMode: DeviceMode
        get() = _snapshot.value.mode

    val currentAttachElapsedMs: Long
        get() = lastAttachElapsedMs.get()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null) {
                        notifyDeviceAttached(device, source = "BROADCAST")
                    }
                    scanDevices()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null) {
                        val matchesActive = activeDevice?.deviceName == device.deviceName
                        val matchesPending = pendingPermissionDeviceName == device.deviceName
                        val mode = detectMode(device)
                        logger.warn(
                            "USB",
                            "Detached ${device.vendorId.toHex16()}:${device.productId.toHex16()} (${mode.label}) path=${device.deviceName} stage=$STAGE_DEVICE_DETACHED"
                        )
                        if (matchesPending) {
                            pendingPermissionDeferred?.complete(false)
                            pendingPermissionDeviceName = null
                        }
                        if (matchesActive) {
                            // Set detachedFlag FIRST (lock-free) so in-flight bulkWrite/bulkRead stops cleanly
                            detachedFlag.set(true)
                            // Only close directly if no bulkTransfer is mid-call; otherwise active coroutine
                            // closes safely in its NonCancellable finally block to prevent double-close races.
                            if (activeTransferCount.get() == 0) {
                                disconnect(stage = STAGE_DEVICE_DETACHED)
                            }
                            onActiveDeviceDetached?.invoke(device, STAGE_DEVICE_DETACHED)
                        } else if (matchesPending) {
                            onActiveDeviceDetached?.invoke(device, STAGE_DEVICE_DETACHED)
                        }
                    }
                    scanDevices()
                }
                permissionAction -> {
                    val expectedName = pendingPermissionDeviceName
                    if (expectedName != null && device != null && device.deviceName != expectedName) {
                        logger.warn("USB", "Ignoring stale permission broadcast for ${device.deviceName}")
                        return
                    }
                    val grantedExtra = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val grantedByManager = device?.let { usbManager?.hasPermission(it) } ?: false
                    val granted = grantedExtra || grantedByManager
                    logger.info(
                        "USB",
                        "Permission ${if (granted) "GRANTED" else "DENIED"} (extra=$grantedExtra, mgr=$grantedByManager) " +
                            "for ${device?.vendorId?.toHex16() ?: "????"}:${device?.productId?.toHex16() ?: "????"}"
                    )
                    val deferred = pendingPermissionDeferred
                    if (granted && device != null && deferred == null) {
                        // Armed auto-handshake flow (no coroutine awaiting deferred): launch immediately!
                        val mode = detectMode(device)
                        if (mode == DeviceMode.PRELOADER || mode == DeviceMode.BROM) {
                            pendingPermissionDeviceName = null
                            val attachMs = lastAttachElapsedMs.get().takeIf { it > 0L }
                                ?: SystemClock.elapsedRealtime()
                            onMtkPermissionGranted?.invoke(device, mode, attachMs)
                        }
                    } else {
                        pendingPermissionDeferred?.complete(granted)
                    }
                    scanDevices()
                }
            }
        }
    }

    fun notifyDeviceAttached(device: UsbDevice, source: String = "INTENT") {
        val nowMs = SystemClock.elapsedRealtime()
        val mode = detectMode(device)
        val isMtk = mode == DeviceMode.PRELOADER || mode == DeviceMode.BROM
        val prevMs = lastAttachElapsedMs.get()
        val isDuplicateBurst = lastAttachDeviceName == device.deviceName &&
            prevMs > 0L && (nowMs - prevMs) < 250L

        if (isDuplicateBurst) {
            if (isMtk && source == "INTENT" && hasPermission(device) && activeConnection == null) {
                logger.info(
                    "USB",
                    "Attach INTENT confirmed auto-granted permission for ${device.vendorId.toHex16()}:${device.productId.toHex16()} (${mode.label})"
                )
                onMtkPermissionGranted?.invoke(device, mode, prevMs)
                scanDevices()
            }
            return
        }

        lastAttachElapsedMs.set(nowMs)
        lastAttachDeviceName = device.deviceName
        val epoch = attachEpoch.incrementAndGet()
        if (activeConnection == null) {
            detachedFlag.set(false)
        }
        logger.info(
            "USB",
            "Attached [$source] ${device.vendorId.toHex16()}:${device.productId.toHex16()} (${mode.label}) path=${device.deviceName}"
        )
        if (isMtk) {
            onMtkDeviceAttached?.invoke(device, mode, nowMs, epoch)
        }
        if (source == "INTENT") {
            scanDevices()
        }
    }

    fun registerReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
        logger.info("USB", "Dynamic USB BroadcastReceiver registered action=$permissionAction")
        scanDevices()
    }

    fun unregisterReceivers() {
        if (!receiverRegistered) return
        try {
            context.unregisterReceiver(usbReceiver)
        } catch (e: IllegalArgumentException) {
            logger.warn("USB", "Receiver already unregistered: ${e.message}")
        } finally {
            receiverRegistered = false
        }
    }

    fun detectMode(device: UsbDevice): DeviceMode {
        val current = _snapshot.value
        val isUserspace = current.mode == DeviceMode.FASTBOOTD && current.deviceName == device.deviceName
        return DeviceDetector.classify(
            device = device,
            isUserspaceFastboot = isUserspace
        )
    }

    fun isFastbootInterface(intf: UsbInterface): Boolean = DeviceDetector.isFastbootInterface(intf)

    fun updateFastbootUserspace(isUserspace: Boolean) {
        val current = _snapshot.value
        if (current.mode == DeviceMode.FASTBOOT || current.mode == DeviceMode.FASTBOOTD) {
            _snapshot.value = current.copy(
                mode = if (isUserspace) DeviceMode.FASTBOOTD else DeviceMode.FASTBOOT
            )
        }
    }

    fun scanDevices(): UsbDevice? {
        val manager = usbManager ?: run {
            _snapshot.value = UsbDeviceSnapshot()
            _allDevices.value = emptyList()
            return null
        }
        val list = manager.deviceList.values.toList()
        if (list.isEmpty()) {
            lastAttachDeviceName = null
            _allDevices.value = emptyList()
            if (activeConnection == null || detachedFlag.get()) {
                _snapshot.value = UsbDeviceSnapshot()
            } else {
                _snapshot.value = _snapshot.value.copy(matchedDeviceCount = 0)
            }
            return null
        }

        // Priority: BROM > Preloader > Fastboot > Qualcomm EDL > ADB > Unknown USB
        val selected = list.minByOrNull { DeviceDetector.modePriority(detectMode(it)) } ?: list.first()

        val mode = detectMode(selected)
        if ((mode == DeviceMode.BROM || mode == DeviceMode.PRELOADER) &&
            lastAttachDeviceName != selected.deviceName
        ) {
            val nowMs = SystemClock.elapsedRealtime()
            lastAttachElapsedMs.set(nowMs)
            lastAttachDeviceName = selected.deviceName
            val epoch = attachEpoch.incrementAndGet()
            if (activeConnection == null) {
                detachedFlag.set(false)
            }
            onMtkDeviceAttached?.invoke(selected, mode, nowMs, epoch)
        }
        val hasPerm = manager.hasPermission(selected)
        val isSameActive = !detachedFlag.get() && activeConnection != null && activeDevice?.deviceName == selected.deviceName
        val chosenInterface = selectDataInterface(selected, mode)
        val ctrlIntf = if (mode == DeviceMode.BROM || mode == DeviceMode.PRELOADER) {
            selectCdcControlInterface(selected)?.takeIf { it.id != chosenInterface?.id }
        } else {
            null
        }
        val endpoints = chosenInterface?.let { findBulkEndpoints(it) }
        val inEp = endpoints?.first
        val outEp = endpoints?.second
        val prev = _snapshot.value

        _allDevices.value = list
            .sortedBy { DeviceDetector.modePriority(detectMode(it)) }
            .map { dev -> buildDeviceSnapshot(dev, manager, list.size) }

        val activeSnap = _allDevices.value.firstOrNull { it.deviceName == selected.deviceName }
            ?: buildDeviceSnapshot(selected, manager, list.size)
        _snapshot.value = activeSnap
        return selected
    }

    private fun buildDeviceSnapshot(
        dev: UsbDevice,
        manager: UsbManager,
        totalCount: Int
    ): UsbDeviceSnapshot {
        val devMode = detectMode(dev)
        val devHasPerm = manager.hasPermission(dev)
        val isSameActive = !detachedFlag.get() && activeConnection != null && activeDevice?.deviceName == dev.deviceName
        val chosenInterface = selectDataInterface(dev, devMode)
        val ctrlIntf = if (devMode == DeviceMode.BROM || devMode == DeviceMode.PRELOADER) {
            selectCdcControlInterface(dev)?.takeIf { it.id != chosenInterface?.id }
        } else {
            null
        }
        val endpoints = chosenInterface?.let { findBulkEndpoints(it) }
        val inEp = endpoints?.first
        val outEp = endpoints?.second
        val prev = _snapshot.value
        return UsbDeviceSnapshot(
            deviceName = dev.deviceName,
            vendorId = dev.vendorId,
            productId = dev.productId,
            manufacturer = safeGet { dev.manufacturerName },
            productName = safeGet { dev.productName },
            serialNumber = if (devHasPerm) safeGet { dev.serialNumber } else null,
            mode = devMode,
            hasPermission = devHasPerm,
            isConnected = isSameActive,
            interfaceId = chosenInterface?.id,
            interfaceClass = chosenInterface?.interfaceClass,
            interfaceSubclass = chosenInterface?.interfaceSubclass,
            interfaceProtocol = chosenInterface?.interfaceProtocol,
            controlInterfaceId = ctrlIntf?.id,
            controlInterfaceClass = ctrlIntf?.interfaceClass,
            endpointInAddress = inEp?.address,
            endpointInMaxPacket = inEp?.maxPacketSize,
            endpointOutAddress = outEp?.address,
            endpointOutMaxPacket = outEp?.maxPacketSize,
            speedLabel = deriveSpeedLabel(
                when {
                    inEp != null && outEp != null -> maxOf(inEp.maxPacketSize, outEp.maxPacketSize)
                    else -> inEp?.maxPacketSize ?: outEp?.maxPacketSize
                }
            ),
            fileDescriptor = if (isSameActive) activeConnection?.fileDescriptor else null,
            cdcConfigured = if (isSameActive) prev.cdcConfigured else false,
            deviceClass = dev.deviceClass,
            interfaceCount = dev.interfaceCount,
            matchedDeviceCount = totalCount
        )
    }

    fun findDeviceByName(deviceName: String): UsbDevice? =
        usbManager?.deviceList?.values?.firstOrNull { it.deviceName == deviceName }

    fun requestPermissionForDevice(deviceName: String): Boolean {
        val dev = findDeviceByName(deviceName) ?: return false
        return requestPermissionImmediate(dev)
    }

    suspend fun selectAndOpenDevice(
        deviceName: String,
        timeoutMs: Long = 20_000L,
        stage: String = "DEVICE_SWITCH",
        cancellationToken: CancellationToken? = null
    ): UsbOpenResult = withContext(Dispatchers.IO) {
        val manager = usbManager
            ?: return@withContext UsbOpenResult.Failed(MtkError.UsbIoError(stage, "UsbManager unavailable."))
        val device = findDeviceByName(deviceName)
            ?: return@withContext UsbOpenResult.Failed(
                MtkError.UsbDisconnected(stage, "Device is no longer attached.")
            )
        cancellationToken?.throwIfCancelled("Cancelled before switching device")
        if (!manager.hasPermission(device)) {
            val deferred = CompletableDeferred<Boolean>()
            pendingPermissionDeviceName = device.deviceName
            pendingPermissionDeferred = deferred
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(permissionAction).apply { setPackage(context.packageName) }
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            val granted = try {
                manager.requestPermission(device, pi)
                withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
            } finally {
                if (pendingPermissionDeferred === deferred) {
                    pendingPermissionDeferred = null
                    pendingPermissionDeviceName = null
                }
            }
            if (!granted) {
                return@withContext UsbOpenResult.Failed(
                    MtkError.UsbPermissionDenied(
                        atStage = stage,
                        reason = "USB permission denied for ${device.vendorId.toHex16()}:${device.productId.toHex16()}."
                    )
                )
            }
        }
        val opened = openDevice(device, stage)
        scanDevices()
        opened
    }

    /**
     * Selects the bulk data interface:
     * - Fastboot/fastbootd: interfaceClass 0xFF, subclass 0x42, protocol 0x03 with bulk IN/OUT.
     * - MediaTek Preloader (0E8D:2000) / BROM (0E8D:0003): strictly prefers CDC Data class (0x0A)
     *   with bulk IN/OUT endpoints, falling back to any bulk IN/OUT interface if needed.
     */
    private fun selectDataInterface(device: UsbDevice, mode: DeviceMode): UsbInterface? {
        if (mode == DeviceMode.FASTBOOT || mode == DeviceMode.FASTBOOTD) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (isFastbootInterface(intf) && hasBothBulkEndpoints(intf)) {
                    return intf
                }
            }
        }
        if (mode.isAdbFamily) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (DeviceDetector.isAdbInterface(intf) && hasBothBulkEndpoints(intf)) {
                    return intf
                }
            }
        }
        // Strictly prefer CDC Data interface (class 0x0A) with both bulk IN and OUT endpoints
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA && hasBothBulkEndpoints(intf)) {
                return intf
            }
        }
        // Fallback: any non-COMM interface with both bulk IN and OUT
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass != UsbConstants.USB_CLASS_COMM && hasBothBulkEndpoints(intf)) {
                return intf
            }
        }
        // Final fallback: any interface with both bulk IN and OUT
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (hasBothBulkEndpoints(intf)) {
                return intf
            }
        }
        return if (device.interfaceCount > 0) device.getInterface(0) else null
    }

    /**
     * Finds the CDC Communications/Control interface (class 0x02) for ACM controlTransfers.
     */
    private fun selectCdcControlInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_COMM) {
                return intf
            }
        }
        return null
    }

    private fun hasBothBulkEndpoints(intf: UsbInterface): Boolean {
        val (inEp, outEp) = findBulkEndpoints(intf)
        return inEp != null && outEp != null
    }

    private fun findBulkEndpoints(intf: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) {
                    inEp = ep
                } else if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) {
                    outEp = ep
                }
            }
        }
        return inEp to outEp
    }

    private fun deriveSpeedLabel(maxPacketSize: Int?): String = when (maxPacketSize) {
        64 -> "Full-Speed (12 Mbps, 64B)"
        512 -> "High-Speed (480 Mbps, 512B)"
        1024 -> "SuperSpeed (5+ Gbps, 1024B)"
        null -> "Unknown"
        else -> "Bulk (${maxPacketSize}B MPS)"
    }

    sealed interface UsbOpenResult {
        data class Opened(val snapshot: UsbDeviceSnapshot) : UsbOpenResult
        data class Failed(val error: MtkError) : UsbOpenResult
    }

    fun findAttachedMtkDevice(): UsbDevice? {
        val manager = usbManager ?: return null
        val list = manager.deviceList.values.toList()
        return list.firstOrNull { detectMode(it) == DeviceMode.BROM }
            ?: list.firstOrNull { detectMode(it) == DeviceMode.PRELOADER }
    }

    fun getUsbManager(): UsbManager? = usbManager

    fun findAttachedAdbDevice(): UsbDevice? {
        val manager = usbManager ?: return null
        return manager.deviceList.values.firstOrNull { detectMode(it).isAdbFamily }
    }

    fun updateAdbModeHint(mode: DeviceMode, connected: Boolean) {
        val cur = _snapshot.value
        if (cur.mode.isAdbFamily || mode.isAdbFamily) {
            _snapshot.value = cur.copy(
                mode = if (connected) mode else if (cur.mode.isAdbFamily) DeviceMode.ADB else cur.mode,
                isConnected = connected
            )
        }
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager?.hasPermission(device) == true

    fun requestPermissionImmediate(device: UsbDevice): Boolean {
        val manager = usbManager ?: return false
        if (manager.hasPermission(device)) return true
        return try {
            pendingPermissionDeviceName = device.deviceName
            pendingPermissionDeferred = null
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(permissionAction).apply {
                setPackage(context.packageName)
            }
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            logger.info(
                "USB",
                "Immediate USB permission request for ${device.vendorId.toHex16()}:${device.productId.toHex16()} " +
                    "(FLAG_MUTABLE=${Build.VERSION.SDK_INT >= Build.VERSION_CODES.S})"
            )
            manager.requestPermission(device, pi)
            true
        } catch (e: RuntimeException) {
            logger.warn("USB", "requestPermissionImmediate failed: ${e.message}")
            pendingPermissionDeviceName = null
            false
        }
    }

    suspend fun openDeviceDirect(
        device: UsbDevice,
        stage: String = "PRELOADER_HANDSHAKE"
    ): UsbOpenResult = withContext(Dispatchers.IO) {
        openDevice(device, stage)
    }

    suspend fun requestPermissionAndOpen(
        timeoutMs: Long = 20_000L,
        stage: String = "USB_PERMISSION",
        cancellationToken: CancellationToken? = null
    ): UsbOpenResult = withContext(Dispatchers.IO) {
        val manager = usbManager
            ?: return@withContext UsbOpenResult.Failed(
                MtkError.UsbIoError(stage, "UsbManager service unavailable on this device.")
            )

        val device = scanDevices()
            ?: return@withContext UsbOpenResult.Failed(
                MtkError.UsbDisconnected(stage, "No USB device detected. Attach target via USB OTG.")
            )

        cancellationToken?.throwIfCancelled("Cancelled before USB permission request")

        if (!manager.hasPermission(device)) {
            val deferred = CompletableDeferred<Boolean>()
            pendingPermissionDeviceName = device.deviceName
            pendingPermissionDeferred = deferred
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(permissionAction).apply {
                setPackage(context.packageName)
            }
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            logger.info(
                "USB",
                "Requesting USB permission (FLAG_MUTABLE=${Build.VERSION.SDK_INT >= Build.VERSION_CODES.S}, pkg=${context.packageName})…"
            )
            val granted = try {
                manager.requestPermission(device, pi)
                withTimeoutOrNull(timeoutMs) {
                    deferred.await()
                } ?: false
            } catch (ce: CancellationException) {
                logger.cancel("USB", "Stage=$stage aborted while awaiting permission.")
                throw ce
            } finally {
                if (pendingPermissionDeferred === deferred) {
                    pendingPermissionDeferred = null
                    pendingPermissionDeviceName = null
                }
            }
            cancellationToken?.throwIfCancelled("Cancelled after USB permission prompt")
            if (!granted) {
                return@withContext UsbOpenResult.Failed(
                    MtkError.UsbPermissionDenied(
                        atStage = stage,
                        reason = "Android USB permission was denied or timed out for ${device.vendorId.toHex16()}:${device.productId.toHex16()}."
                    )
                )
            }
        }

        openDevice(device, stage)
    }

    private fun openDevice(device: UsbDevice, stage: String): UsbOpenResult = ioLock.withLock {
        val manager = usbManager
            ?: return UsbOpenResult.Failed(MtkError.UsbIoError(stage, "UsbManager unavailable."))

        closeLocked(stage)

        val conn = manager.openDevice(device)
            ?: return UsbOpenResult.Failed(
                MtkError.UsbIoError(stage, "openDevice() returned null for ${device.vendorId.toHex16()}:${device.productId.toHex16()}.")
            )

        val mode = detectMode(device)
        val dataIntf = selectDataInterface(device, mode)
            ?: run {
                safeCloseConnection(conn, null, null, stage)
                return UsbOpenResult.Failed(
                    MtkError.UsbIoError(stage, "No usable USB interface found on device.")
                )
            }

        val ctrlIntf = if (mode == DeviceMode.BROM || mode == DeviceMode.PRELOADER) {
            selectCdcControlInterface(device)?.takeIf { it.id != dataIntf.id }
        } else {
            null
        }

        // Claim CDC Comm interface non-fatally (may be absent or rejected in BROM 0E8D:0003)
        var claimedCtrl: UsbInterface? = null
        if (ctrlIntf != null) {
            val ctrlClaimed = try {
                conn.claimInterface(ctrlIntf, true)
            } catch (e: RuntimeException) {
                logger.warn(
                    "USB",
                    "CDC Comm IF#${ctrlIntf.id} (class=0x%02X) claim threw: ${e.message}"
                        .format(ctrlIntf.interfaceClass)
                )
                false
            }
            logger.info(
                "USB",
                "CDC Comm IF#${ctrlIntf.id} (class=0x%02X) claim(force=true) -> $ctrlClaimed"
                    .format(ctrlIntf.interfaceClass)
            )
            if (ctrlClaimed) claimedCtrl = ctrlIntf
        }

        // Explicitly claim CDC Data / bulk interface and log the exact boolean return value
        val claimed = try {
            conn.claimInterface(dataIntf, true)
        } catch (e: RuntimeException) {
            logger.error(
                "USB",
                "CDC Data IF#${dataIntf.id} (class=0x%02X) claim(force=true) threw: ${e.message}"
                    .format(dataIntf.interfaceClass)
            )
            false
        }
        logger.info(
            "USB",
            "CDC Data IF#${dataIntf.id} (class=0x%02X) claim(force=true) -> $claimed"
                .format(dataIntf.interfaceClass)
        )
        if (!claimed) {
            safeCloseConnection(conn, null, claimedCtrl, stage)
            return UsbOpenResult.Failed(
                MtkError.UsbIoError(
                    stage,
                    "CDC Data IF#${dataIntf.id} (class=0x%02X) claim(force=true) -> false"
                        .format(dataIntf.interfaceClass)
                )
            )
        }

        val (inEp, outEp) = findBulkEndpoints(dataIntf)
        if (inEp == null || outEp == null) {
            safeCloseConnection(conn, dataIntf, claimedCtrl, stage)
            return UsbOpenResult.Failed(
                MtkError.UsbIoError(stage, "Bulk IN/OUT endpoints missing on IF#${dataIntf.id}.")
            )
        }

        var cdcConfigured = false
        if (mode == DeviceMode.BROM || mode == DeviceMode.PRELOADER) {
            // Non-fatal in BROM (0E8D:0003); target CDC Comm interface (0x02) when present
            val targetIfIndex = ctrlIntf?.id ?: dataIntf.id
            val targetIfClass = ctrlIntf?.interfaceClass ?: dataIntf.interfaceClass
            cdcConfigured = configureCdcAcm(conn, targetIfIndex, targetIfClass)
        }

        detachedFlag.set(false)
        activeDevice = device
        activeConnection = conn
        activeInterface = dataIntf
        controlInterface = claimedCtrl
        endpointIn = inEp
        endpointOut = outEp

        val snap = UsbDeviceSnapshot(
            deviceName = device.deviceName,
            vendorId = device.vendorId,
            productId = device.productId,
            manufacturer = safeGet { device.manufacturerName },
            productName = safeGet { device.productName },
            serialNumber = safeGet { device.serialNumber },
            mode = mode,
            hasPermission = true,
            isConnected = true,
            interfaceId = dataIntf.id,
            interfaceClass = dataIntf.interfaceClass,
            interfaceSubclass = dataIntf.interfaceSubclass,
            interfaceProtocol = dataIntf.interfaceProtocol,
            controlInterfaceId = ctrlIntf?.id,
            controlInterfaceClass = ctrlIntf?.interfaceClass,
            endpointInAddress = inEp.address,
            endpointInMaxPacket = inEp.maxPacketSize,
            endpointOutAddress = outEp.address,
            endpointOutMaxPacket = outEp.maxPacketSize,
            speedLabel = deriveSpeedLabel(maxOf(inEp.maxPacketSize, outEp.maxPacketSize)),
            fileDescriptor = conn.fileDescriptor,
            cdcConfigured = cdcConfigured,
            deviceClass = device.deviceClass,
            interfaceCount = device.interfaceCount,
            matchedDeviceCount = manager.deviceList.size
        )
        _snapshot.value = snap
        logger.info(
            "USB",
            "Opened ${mode.label} ${device.vendorId.toHex16()}:${device.productId.toHex16()} " +
                "DataIF#${dataIntf.id}(0x%02X) CtrlIF#%s IN=0x%02X(${inEp.maxPacketSize}B) OUT=0x%02X(${outEp.maxPacketSize}B) fd=${conn.fileDescriptor} cdc=$cdcConfigured"
                    .format(
                        dataIntf.interfaceClass,
                        ctrlIntf?.id?.toString() ?: "none",
                        inEp.address,
                        outEp.address
                    )
        )
        return UsbOpenResult.Opened(snap)
    }

    /**
     * Sends CDC-ACM SET_LINE_CODING (0x20, 115200 8N1) and SET_CONTROL_LINE_STATE (0x22, DTR|RTS = 0x03)
     * with bmRequestType = 0x21 (Class, Interface, Host-to-Device) targeting the CDC Comm interface when present.
     * Non-fatal so BROM mode (0E8D:0003) proceeds straight to 0xA0 TX.
     */
    private fun configureCdcAcm(
        conn: UsbDeviceConnection,
        interfaceIndex: Int,
        interfaceClass: Int
    ): Boolean {
        // 115200 = 0x0001C200 LE, 1 stop bit (0), no parity (0), 8 data bits (8)
        val lineCoding = byteArrayOf(
            0x00, 0xC2.toByte(), 0x01, 0x00,
            0x00, // 1 stop bit
            0x00, // no parity
            0x08  // 8 data bits
        )
        val lcResult = try {
            conn.controlTransfer(
                CDC_REQ_TYPE_CLASS_IF,
                CDC_SET_LINE_CODING,
                0,
                interfaceIndex,
                lineCoding,
                lineCoding.size,
                150
            )
        } catch (_: RuntimeException) {
            -1
        }
        val ctrlResult = try {
            conn.controlTransfer(
                CDC_REQ_TYPE_CLASS_IF,
                CDC_SET_CONTROL_LINE_STATE,
                CDC_CONTROL_DTR_RTS,
                interfaceIndex,
                null,
                0,
                150
            )
        } catch (_: RuntimeException) {
            -1
        }
        logger.tx(
            "CDC",
            "IF#$interfaceIndex(class=0x%02X) SET_LINE_CODING(0x20,115200 8N1)->$lcResult | SET_CONTROL_LINE_STATE(0x22,DTR|RTS=0x03)->$ctrlResult"
                .format(interfaceClass)
        )
        return lcResult >= 0 && ctrlResult >= 0
    }

    /**
     * Guaranteed NonCancellable session teardown for coroutine finally blocks.
     * Always tags teardown as DEVICE_DETACHED when detachedFlag is raised.
     */
    suspend fun closeSessionSafely(stage: String) {
        val effectiveStage = if (detachedFlag.get()) STAGE_DEVICE_DETACHED else stage
        withContext(NonCancellable + Dispatchers.IO) {
            ioLock.withLock {
                val hadConnection = activeConnection != null
                closeLocked(effectiveStage)
                if (hadConnection) {
                    logger.info("USB", "Session teardown complete (stage=$effectiveStage): interfaces released & FD closed.")
                }
            }
            scanDevices()
        }
    }

    fun disconnect(stage: String = "MANUAL_DISCONNECT") {
        val effectiveStage = if (detachedFlag.get() && stage == "MANUAL_DISCONNECT") STAGE_DEVICE_DETACHED else stage
        ioLock.withLock {
            val hadConnection = activeConnection != null
            closeLocked(effectiveStage)
            if (hadConnection) {
                logger.info("USB", "USB connection closed and interface released (stage=$effectiveStage).")
            }
        }
        scanDevices()
    }

    private fun closeLocked(stage: String) {
        val conn = activeConnection
        val dataIntf = activeInterface
        val ctrlIntf = controlInterface
        activeConnection = null
        activeInterface = null
        controlInterface = null
        endpointIn = null
        endpointOut = null
        activeDevice = null
        if (conn != null) {
            safeCloseConnection(conn, dataIntf, ctrlIntf, stage)
        }
        val current = _snapshot.value
        if (current.isConnected || current.fileDescriptor != null) {
            _snapshot.value = current.copy(
                isConnected = false,
                fileDescriptor = null,
                cdcConfigured = false
            )
        }
    }

    private fun safeCloseConnection(
        conn: UsbDeviceConnection,
        dataIntf: UsbInterface?,
        ctrlIntf: UsbInterface?,
        stage: String
    ) {
        if (dataIntf != null) {
            try {
                conn.releaseInterface(dataIntf)
            } catch (e: RuntimeException) {
                logger.warn("USB", "releaseInterface(data IF#${dataIntf.id}) failed at $stage: ${e.message}")
            }
        }
        if (ctrlIntf != null) {
            try {
                conn.releaseInterface(ctrlIntf)
            } catch (e: RuntimeException) {
                logger.warn("USB", "releaseInterface(ctrl IF#${ctrlIntf.id}) failed at $stage: ${e.message}")
            }
        }
        try {
            conn.close()
        } catch (e: RuntimeException) {
            logger.warn("USB", "UsbDeviceConnection.close() failed at $stage: ${e.message}")
        }
    }

    fun writeByte(
        value: Int,
        timeoutMs: Int = 500,
        token: CancellationToken? = null
    ) {
        bulkWriteChunked(byteArrayOf((value and 0xFF).toByte()), timeoutMs = timeoutMs, token = token)
    }

    fun readByte(
        timeoutMs: Int = 500,
        token: CancellationToken? = null
    ): Int {
        val buf = bulkReadExact(1, timeoutMs = timeoutMs, token = token)
        return buf[0].toInt() and 0xFF
    }

    fun bulkWriteChunked(
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size - offset,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        timeoutMs: Int = 5_000,
        token: CancellationToken? = null,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ) {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) {
            "Invalid bulkWrite bounds: offset=$offset length=$length size=${data.size}"
        }
        if (length == 0) return
        if (detachedFlag.get()) {
            throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) before write.")
        }
        val conn = activeConnection ?: throw UsbDetachedException("USB not connected.")
        val outEp = endpointOut ?: throw UsbDetachedException("Bulk OUT endpoint unavailable.")
        var sent = 0
        val totalLong = length.toLong()
        while (sent < length) {
            token?.throwIfCancelled()
            if (detachedFlag.get() || activeConnection == null) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) after $sent/$length bytes.")
            }
            val toSend = minOf(chunkSize, length - sent)
            activeTransferCount.incrementAndGet()
            val written = try {
                ioLock.withLock {
                    if (detachedFlag.get() || activeConnection == null) {
                        -2
                    } else {
                        conn.bulkTransfer(outEp, data, offset + sent, toSend, timeoutMs)
                    }
                }
            } finally {
                activeTransferCount.decrementAndGet()
            }
            if (written == -2 || (written <= 0 && (detachedFlag.get() || activeConnection == null))) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) after $sent/$length bytes.")
            }
            if (written <= 0) {
                throw IOException("bulkWrite failed (ret=$written) after $sent/$length bytes.")
            }
            sent += written
            onProgress?.invoke(sent.toLong(), totalLong)
        }
    }

    fun bulkReadExact(
        length: Int,
        timeoutMs: Int = 1_500,
        token: CancellationToken? = null
    ): ByteArray {
        require(length >= 0) { "length must be >= 0" }
        if (length == 0) return ByteArray(0)
        if (detachedFlag.get()) {
            throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) before read.")
        }
        val conn = activeConnection ?: throw UsbDetachedException("USB not connected.")
        val inEp = endpointIn ?: throw UsbDetachedException("Bulk IN endpoint unavailable.")
        val result = ByteArray(length)
        val scratch = ByteArray(maxOf(inEp.maxPacketSize, minOf(length, 4096)))
        var readTotal = 0
        val deadline = System.currentTimeMillis() + timeoutMs
        while (readTotal < length) {
            token?.throwIfCancelled()
            if (detachedFlag.get() || activeConnection == null) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) during read ($readTotal/$length bytes).")
            }
            val remainingMs = (deadline - System.currentTimeMillis()).toInt()
            if (remainingMs <= 0) {
                throw IOException("bulkReadExact timeout ($readTotal/$length bytes received).")
            }
            val want = minOf(scratch.size, length - readTotal)
            val sliceTimeout = minOf(remainingMs, 250)
            activeTransferCount.incrementAndGet()
            val got = try {
                ioLock.withLock {
                    if (detachedFlag.get() || activeConnection == null) {
                        -2
                    } else {
                        conn.bulkTransfer(inEp, scratch, want, sliceTimeout)
                    }
                }
            } finally {
                activeTransferCount.decrementAndGet()
            }
            if (got > 0) {
                System.arraycopy(scratch, 0, result, readTotal, got)
                readTotal += got
            } else if (got == -2 || detachedFlag.get() || activeConnection == null) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) during read.")
            }
        }
        return result
    }

    /**
     * Reads a variable-length response packet (used by Fastboot and probes).
     */
    fun bulkReadPacket(
        maxBytes: Int = 4096,
        timeoutMs: Int = 5_000,
        token: CancellationToken? = null
    ): ByteArray {
        if (detachedFlag.get()) {
            throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) before packet read.")
        }
        val conn = activeConnection ?: throw UsbDetachedException("USB not connected.")
        val inEp = endpointIn ?: throw UsbDetachedException("Bulk IN endpoint unavailable.")
        val buf = ByteArray(maxBytes)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            token?.throwIfCancelled()
            if (detachedFlag.get() || activeConnection == null) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) during packet read.")
            }
            val remainingMs = (deadline - System.currentTimeMillis()).toInt()
            if (remainingMs <= 0) {
                throw IOException("USB read packet timed out after ${timeoutMs}ms.")
            }
            val sliceTimeout = minOf(remainingMs, 250)
            activeTransferCount.incrementAndGet()
            val got = try {
                ioLock.withLock {
                    if (detachedFlag.get() || activeConnection == null) {
                        -2
                    } else {
                        conn.bulkTransfer(inEp, buf, buf.size, sliceTimeout)
                    }
                }
            } finally {
                activeTransferCount.decrementAndGet()
            }
            if (got > 0) {
                return buf.copyOf(got)
            }
            if (got == -2 || detachedFlag.get() || activeConnection == null) {
                throw UsbDetachedException("USB device detached ($STAGE_DEVICE_DETACHED) during packet read.")
            }
        }
    }

    fun drainRx(
        timeoutMs: Int = 20,
        maxPackets: Int = 8,
        token: CancellationToken? = null
    ): Int {
        if (detachedFlag.get()) return 0
        val conn = activeConnection ?: return 0
        val inEp = endpointIn ?: return 0
        val buf = ByteArray(maxOf(inEp.maxPacketSize, 512))
        var drained = 0
        repeat(maxPackets) {
            token?.throwIfCancelled()
            if (detachedFlag.get() || activeConnection == null) return drained
            activeTransferCount.incrementAndGet()
            val got = try {
                ioLock.withLock {
                    if (detachedFlag.get() || activeConnection == null) -1
                    else conn.bulkTransfer(inEp, buf, buf.size, timeoutMs)
                }
            } finally {
                activeTransferCount.decrementAndGet()
            }
            if (got <= 0) return drained
            drained += got
        }
        if (drained > 0) {
            logger.rx("USB", "Drained $drained stale RX byte(s)")
        }
        return drained
    }

    fun logHexTx(source: String, data: ByteArray, label: String = "") {
        val prefix = if (label.isNotEmpty()) "$label: " else ""
        logger.tx(source, "$prefix${data.toHexString(maxBytes = 48)} (${data.size}B)")
    }

    fun logHexRx(source: String, data: ByteArray, label: String = "") {
        val prefix = if (label.isNotEmpty()) "$label: " else ""
        logger.rx(source, "$prefix${data.toHexString(maxBytes = 48)} (${data.size}B)")
    }

    private inline fun <T> safeGet(block: () -> T): T? = try {
        block()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
}
