package com.example

import com.example.core.model.DeviceMode
import com.example.core.usb.DeviceDetector
import com.example.core.usb.UsbInterfaceDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDetectorTest {

    private val fastbootIntf = UsbInterfaceDescriptor(0xFF, 0x42, 0x03)
    private val adbIntf = UsbInterfaceDescriptor(0xFF, 0x42, 0x01)
    private val mtpIntf = UsbInterfaceDescriptor(0x06, 0x01, 0x01)

    @Test
    fun `classifies MediaTek BROM and Preloader`() {
        assertEquals(
            DeviceMode.MTK_BROM,
            DeviceDetector.classifyDescriptors(0x0E8D, 0x0003, emptyList())
        )
        assertEquals(
            DeviceMode.MTK_PRELOADER,
            DeviceDetector.classifyDescriptors(0x0E8D, 0x2000, emptyList())
        )
    }

    @Test
    fun `classifies Qualcomm EDL as detected only`() {
        val mode = DeviceDetector.classifyDescriptors(0x05C6, 0x9008, emptyList())
        assertEquals(DeviceMode.QUALCOMM_EDL, mode)
        assertTrue(mode.isDetectedOnly)
    }

    @Test
    fun `classifies Fastboot and userspace fastbootd across vendors`() {
        assertEquals(
            DeviceMode.FASTBOOT,
            DeviceDetector.classifyDescriptors(0x18D1, 0xD00D, listOf(fastbootIntf), isUserspaceFastboot = false)
        )
        assertEquals(
            DeviceMode.FASTBOOTD,
            DeviceDetector.classifyDescriptors(0x05C6, 0x901D, listOf(fastbootIntf), isUserspaceFastboot = true)
        )
    }

    @Test
    fun `classifies ADB, Recovery, and Sideload`() {
        val adb = DeviceDetector.classifyDescriptors(0x18D1, 0x4EE7, listOf(adbIntf))
        val rec = DeviceDetector.classifyDescriptors(0x18D1, 0xD001, listOf(adbIntf), adbRecoveryReported = true)
        val side = DeviceDetector.classifyDescriptors(0x18D1, 0xD001, listOf(adbIntf), adbSideloadReported = true)
        assertEquals(DeviceMode.ADB, adb)
        assertEquals(DeviceMode.ADB_RECOVERY, rec)
        assertEquals(DeviceMode.ADB_SIDELOAD, side)
        assertFalse(adb.isDetectedOnly)
        assertFalse(rec.isDetectedOnly)
        assertFalse(side.isDetectedOnly)
    }

    @Test
    fun `does not hijack generic MTP devices and prioritizes rescue modes`() {
        assertEquals(
            DeviceMode.UNKNOWN_USB,
            DeviceDetector.classifyDescriptors(0x0E8D, 0x201D, listOf(mtpIntf))
        )
        assertEquals(DeviceMode.DISCONNECTED, DeviceDetector.classify(null))
        assertTrue(DeviceDetector.modePriority(DeviceMode.BROM) < DeviceDetector.modePriority(DeviceMode.PRELOADER))
        assertTrue(DeviceDetector.modePriority(DeviceMode.PRELOADER) < DeviceDetector.modePriority(DeviceMode.FASTBOOT))
        assertTrue(DeviceDetector.modePriority(DeviceMode.FASTBOOT) < DeviceDetector.modePriority(DeviceMode.QUALCOMM_EDL))
        assertTrue(DeviceDetector.modePriority(DeviceMode.QUALCOMM_EDL) < DeviceDetector.modePriority(DeviceMode.ADB))
    }
}
