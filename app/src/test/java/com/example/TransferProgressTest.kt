package com.example

import com.example.core.transfer.TransferProgressMath
import com.example.core.transfer.TransferProgressTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferProgressTest {

    @Test
    fun `handles images larger than 4 GB with Long arithmetic`() {
        val sixGb = 6L * 1024L * 1024L * 1024L
        val threeGb = 3L * 1024L * 1024L * 1024L
        val frac = TransferProgressMath.fraction(threeGb, sixGb)
        assertEquals(0.5f, frac, 0.001f)
        assertEquals(1f, TransferProgressMath.fraction(sixGb + 1024L, sixGb), 0.0001f)
        assertTrue(TransferProgressMath.formatBytes(sixGb).contains("GB"))
    }

    @Test
    fun `guards against zero duration and zero totals`() {
        assertEquals(0f, TransferProgressMath.fraction(1024L, 0L), 0.0001f)
        assertEquals(0.0, TransferProgressMath.averageSpeedBps(1024L, 0L), 0.0001)
        assertEquals(1000.0, TransferProgressMath.updateEmaSpeed(1000.0, 5000L, 0L), 0.0001)
        assertNull(TransferProgressMath.estimateEtaSeconds(100L, 1000L, 0.0))
        assertEquals(0L, TransferProgressMath.estimateEtaSeconds(1000L, 1000L, 1024.0))
    }

    @Test
    fun `computes EMA speed and ETA cleanly via tracker`() {
        var fakeTime = 1_000L
        val tracker = TransferProgressTracker(
            totalBytes = 10L * 1024L * 1024L,
            phase = "Uploading",
            nowMs = { fakeTime }
        )
        fakeTime = 2_000L
        val first = tracker.update(2L * 1024L * 1024L)
        assertEquals(2.0, first.speedMBps, 0.05)
        assertNotNull(first.etaSeconds)
        assertEquals(4L, first.etaSeconds)

        fakeTime = 3_000L
        val second = tracker.update(6L * 1024L * 1024L)
        assertTrue(second.speedMBps > 2.0 && second.speedMBps < 4.0)
        assertTrue(second.formatSummary(includeChunk = false).contains("MB/s"))
    }
}
