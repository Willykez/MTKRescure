package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.diagnostics.CrashGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrashGuardTest {

    @Test
    fun `prunes crash reports to newest 10 and tracks dismissed state`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.filesDir, "crash_reports").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            for (i in 1..14) {
                val f = File(dir, "crash_20261230_0000${"%02d".format(i)}.txt")
                f.writeText("MtkRescue Crash Report\nException: TestError #$i\n", Charsets.UTF_8)
                f.setLastModified(1_000_000L + i * 1_000L)
            }

            CrashGuard.pruneOldReports(dir, keepCount = 10)
            val remaining = CrashGuard.listReports(context)
            assertEquals(10, remaining.size)
            assertEquals("crash_20261230_000014.txt", remaining.first().name)

            val unread = CrashGuard.getLatestUnreadReport(context)
            assertNotNull(unread)
            assertEquals("crash_20261230_000014.txt", unread!!.fileName)

            CrashGuard.markDismissed(context, unread.fileName)
            assertNull(CrashGuard.getLatestUnreadReport(context))
        } finally {
            dir.deleteRecursively()
        }
    }
}
