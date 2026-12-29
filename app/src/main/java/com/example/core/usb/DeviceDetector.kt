package com.example.core.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import com.example.core.model.DeviceMode

/**
 * Pure descriptor metadata for testing and centralized USB mode classification.
 */
data class UsbInterfaceDescriptor(
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int
)

/**
 * Single source of truth for classifying USB OTG devices into MtkRescue [DeviceMode].
 *
 * Supported classifications:
 * - MTK BROM:      0x0E8D:0x0003
 * - MTK Preloader: 0x0E8D:0x2000
 * - Qualcomm EDL:  0x05C6:0x9008 (detected-only — requires external EDL/Sahara tool)
 * - Fastboot:      interface 0xFF / 0x42 / 0x03 (is-userspace != yes)
 * - fastbootd:     interface 0xFF / 0x42 / 0x03 (is-userspace == yes)
 * - ADB:           interface 0xFF / 0x42 / 0x01 (detected-only)
 * - ADB Sideload:  reported via ADB/recovery state (detected-only)
 */
object DeviceDetector {
    const val MTK_VID = 0x0E8D
    const val MTK_BROM_PID = 0x0003
    const val MTK_PRELOADER_PID = 0x2000

    const val QUALCOMM_VID = 0x05C6
    const val QUALCOMM_EDL_PID = 0x9008

    const val ANDROID_USB_CLASS = 0xFF
    const val ANDROID_USB_SUBCLASS = 0x42
    const val FASTBOOT_PROTOCOL = 0x03
    const val ADB_PROTOCOL = 0x01

    fun isFastbootInterface(intf: UsbInterface): Boolean =
        isFastbootDescriptor(intf.interfaceClass, intf.interfaceSubclass, intf.interfaceProtocol)

    fun isAdbInterface(intf: UsbInterface): Boolean =
        isAdbDescriptor(intf.interfaceClass, intf.interfaceSubclass, intf.interfaceProtocol)

    fun isFastbootDescriptor(cls: Int, sub: Int, proto: Int): Boolean =
        cls == ANDROID_USB_CLASS && sub == ANDROID_USB_SUBCLASS && proto == FASTBOOT_PROTOCOL

    fun isAdbDescriptor(cls: Int, sub: Int, proto: Int): Boolean =
        cls == ANDROID_USB_CLASS && sub == ANDROID_USB_SUBCLASS && proto == ADB_PROTOCOL

    fun classify(
        device: UsbDevice?,
        isUserspaceFastboot: Boolean = false,
        adbSideloadReported: Boolean = false,
        adbRecoveryReported: Boolean = false
    ): DeviceMode {
        if (device == null) return DeviceMode.DISCONNECTED
        val interfaces = (0 until device.interfaceCount).map { idx ->
            val intf = device.getInterface(idx)
            UsbInterfaceDescriptor(
                interfaceClass = intf.interfaceClass,
                interfaceSubclass = intf.interfaceSubclass,
                interfaceProtocol = intf.interfaceProtocol
            )
        }
        return classifyDescriptors(
            vendorId = device.vendorId,
            productId = device.productId,
            interfaces = interfaces,
            isUserspaceFastboot = isUserspaceFastboot,
            adbSideloadReported = adbSideloadReported,
            adbRecoveryReported = adbRecoveryReported
        )
    }

    fun classifyDescriptors(
        vendorId: Int,
        productId: Int,
        interfaces: List<UsbInterfaceDescriptor>,
        isUserspaceFastboot: Boolean = false,
        adbSideloadReported: Boolean = false,
        adbRecoveryReported: Boolean = false
    ): DeviceMode {
        if (vendorId == MTK_VID && productId == MTK_BROM_PID) {
            return DeviceMode.MTK_BROM
        }
        if (vendorId == MTK_VID && productId == MTK_PRELOADER_PID) {
            return DeviceMode.MTK_PRELOADER
        }
        if (vendorId == QUALCOMM_VID && productId == QUALCOMM_EDL_PID) {
            return DeviceMode.QUALCOMM_EDL
        }
        if (interfaces.any { isFastbootDescriptor(it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol) }) {
            return if (isUserspaceFastboot) DeviceMode.FASTBOOTD else DeviceMode.FASTBOOT
        }
        if (interfaces.any { isAdbDescriptor(it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol) }) {
            return when {
                adbSideloadReported -> DeviceMode.ADB_SIDELOAD
                adbRecoveryReported -> DeviceMode.ADB_RECOVERY
                else -> DeviceMode.ADB
            }
        }
        return DeviceMode.UNKNOWN_USB
    }

    /**
     * Device selection priority when multiple USB devices are connected to an OTG hub.
     */
    fun modePriority(mode: DeviceMode): Int = when (mode) {
        DeviceMode.BROM -> 0
        DeviceMode.PRELOADER -> 1
        DeviceMode.FASTBOOT, DeviceMode.FASTBOOTD -> 2
        DeviceMode.QUALCOMM_EDL -> 3
        DeviceMode.ADB, DeviceMode.ADB_RECOVERY, DeviceMode.ADB_SIDELOAD -> 4
        DeviceMode.UNKNOWN_USB -> 5
        DeviceMode.DISCONNECTED -> 6
    }

    fun honestNote(mode: DeviceMode): String = mode.detailHint
}
