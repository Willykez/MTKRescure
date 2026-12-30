package com.example

import com.example.core.mtk.SafetyTier
import com.example.core.mtk.ScatterParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScatterParserTest {

    @Test
    fun `parses multiple MTK platforms is_download false and 64-bit partition sizes`() {
        val yaml = """
            - general: MTK_PLATFORM_CFG
              info:
                - config_version: V1.1.2
                  platform: MT6877
                  project: sample_device
                  storage: UFS
            - partition_index: SYS0
              partition_name: preloader
              file_name: preloader_sample.bin
              is_download: false
              linear_start_addr: 0x0
              partition_size: 0x400000
              region: UFS_LU0
            - partition_index: SYS1
              partition_name: boot_a
              file_name: boot.img
              is_download: true
              linear_start_addr: 0x10000000
              partition_size: 0x4000000
              region: UFS_LU2
            - partition_index: SYS2
              partition_name: super
              file_name: super.img
              is_download: true
              linear_start_addr: 0x20000000
              partition_size: 0x180000000
              region: UFS_LU2
        """.trimIndent()

        val result = ScatterParser.parseTextInternal(yaml, "MT6877_Android_scatter.txt")
        assertEquals("MT6877", result.identity.platform)
        assertEquals("sample_device", result.identity.project)
        assertEquals("UFS", result.identity.storage)
        assertEquals(3, result.partitions.size)

        val preloader = result.partitions.first { it.name == "preloader" }
        assertFalse(preloader.isDownload)
        assertEquals(SafetyTier.RED, preloader.tier)

        val boot = result.partitions.first { it.name == "boot_a" }
        assertTrue(boot.isDownload)
        assertEquals(SafetyTier.GREEN, boot.tier)

        val superPart = result.partitions.first { it.name == "super" }
        assertEquals(0x180000000L, superPart.partitionSizeBytes) // 6 GiB (>32-bit Int)
        assertEquals(SafetyTier.YELLOW, superPart.tier)
    }
}
