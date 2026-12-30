package com.example

import com.example.core.model.DeviceMode
import com.example.core.state.GateResult
import com.example.core.state.OpAction
import com.example.core.state.OpGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpGateTest {

    @Test
    fun `blocks operations when busy except nothing bypasses busy`() {
        val gate = OpGate.evaluate(
            action = OpAction.FLASH_SINGLE_PARTITION,
            deviceMode = DeviceMode.FASTBOOT,
            isBusy = true,
            unlocked = true,
            hasRequiredFile = true
        )
        assertFalse(gate.isAllowed)
        assertTrue((gate as GateResult.Blocked).reasonShort.contains("Busy", ignoreCase = true))
    }

    @Test
    fun `blocks flash on locked bootloader and protected partitions`() {
        val locked = OpGate.evaluate(
            action = OpAction.FLASH_SINGLE_PARTITION,
            deviceMode = DeviceMode.FASTBOOT,
            isBusy = false,
            unlocked = false,
            hasRequiredFile = true
        )
        assertFalse(locked.isAllowed)
        assertTrue(locked.reasonOrNull!!.contains("locked", ignoreCase = true))

        val protectedPart = OpGate.evaluate(
            action = OpAction.FLASH_SINGLE_PARTITION,
            deviceMode = DeviceMode.FASTBOOT,
            isBusy = false,
            unlocked = true,
            hasRequiredFile = true,
            dataSafeMode = true,
            targetIsProtected = true
        )
        assertFalse(protectedPart.isAllowed)
        assertTrue(protectedPart.reasonOrNull!!.contains("protected", ignoreCase = true))
    }

    @Test
    fun `blocks wrong USB modes and honestly blocks Qualcomm EDL actions`() {
        val edl = OpGate.evaluate(
            action = OpAction.FLASH_SINGLE_PARTITION,
            deviceMode = DeviceMode.QUALCOMM_EDL,
            isBusy = false,
            unlocked = true,
            hasRequiredFile = true
        )
        assertFalse(edl.isAllowed)
        assertTrue(edl.reasonOrNull!!.contains("EDL", ignoreCase = true))

        val daInFastboot = OpGate.evaluate(
            action = OpAction.SEND_DA,
            deviceMode = DeviceMode.FASTBOOT,
            isBusy = false,
            hasRequiredFile = true
        )
        assertFalse(daInFastboot.isAllowed)

        val sideloadAllowed = OpGate.evaluate(
            action = OpAction.ADB_SIDELOAD,
            deviceMode = DeviceMode.ADB_SIDELOAD,
            isBusy = false,
            hasRequiredFile = true
        )
        assertTrue(sideloadAllowed.isAllowed)
    }
}
